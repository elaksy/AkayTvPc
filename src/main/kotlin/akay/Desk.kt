package com.akay.tv.desktop

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.media.AudioManager
import androidx.compose.runtime.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.akay.tv.Diag
import com.akay.tv.PipState
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.Timer
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.schedule

/** Windows tarafının tek noktası: klasörler, pencere, bildirim, dış uygulamalar. */
object Desk {
    private val home = System.getenv("AKAY_HOME")?.takeIf { it.isNotBlank() }
    val filesDir: File by lazy { File(home ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "AkayTV").path, "files").apply { mkdirs() } }
    val cacheDir: File by lazy { File(home ?: File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "AkayTV").path, "cache").apply { mkdirs() } }
    val appDir: File by lazy {
        System.getProperty("jpackage.app-path")?.let { File(it).parentFile }
            ?: File(System.getenv("AKAY_APPDIR") ?: ".")
    }

    private val prefMap = ConcurrentHashMap<String, SharedPreferences>()
    fun prefs(name: String): SharedPreferences = prefMap.getOrPut(name) { SharedPreferences(File(filesDir, "$name.json")) }

    fun service(name: String): Any? = when (name) {
        Context.AUDIO_SERVICE -> AudioManager()
        Context.NOTIFICATION_SERVICE -> NotificationManager()
        Context.ALARM_SERVICE -> AlarmManager()
        Context.UI_MODE_SERVICE -> UiModeManager()
        else -> null
    }

    // ---------- hata analizi ----------
    var showDiag by mutableStateOf(false)
    private val logFile by lazy { File(filesDir, "akay.log") }
    private val logExec = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "akay-kayit").apply { isDaemon = true } }

    /** Olaylar diske de yazılır: uygulama donsa ya da kapatılsa bile iz kalır. */
    fun appendLog(line: String) {
        logExec.execute {
            try {
                if (logFile.length() > 512 * 1024) { val old = File(filesDir, "akay.eski.log"); old.delete(); logFile.renameTo(old) }
                File(filesDir, "akay.log").appendText("${java.time.LocalDate.now()} $line\n")
            } catch (e: Exception) { }
        }
    }

    /** Arayüz 5 saniyeden uzun yanıt vermezse nerede takıldığını kaydeder. */
    fun watchFreezes() {
        Thread({
            var reported = false
            while (true) {
                val pong = java.util.concurrent.CountDownLatch(1)
                javax.swing.SwingUtilities.invokeLater { pong.countDown() }
                if (!pong.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    if (!reported) {
                        val ui = Thread.getAllStackTraces().entries.firstOrNull { it.key.name.startsWith("AWT-EventQueue") }
                        Diag.log("donma", "arayüz yanıt vermiyor: " + (ui?.value?.take(6)?.joinToString(" < ") ?: "?"))
                        reported = true
                    }
                } else reported = false
                Thread.sleep(2000)
            }
        }, "akay-donma").apply { isDaemon = true }.start()
    }

    // ---------- ses / parlaklık ----------
    var volume: Int = 100
        set(v) { field = v.coerceIn(0, 100); prefs("akay_desktop").edit().putString("volume", field.toString()).apply() }
    @Volatile var boostMb = 0
    var brightness by mutableFloatStateOf(1f)
    var appIcon by mutableIntStateOf(0)
    var configuration = Configuration()

    // ---------- pencere ----------
    var window: WindowState? = null
    var frame: java.awt.Window? = null
    var isFullscreen by mutableStateOf(false)
        private set

    private var savedStyle = 0
    private var savedPlace: WinUser.WINDOWPLACEMENT? = null
    private var wasMax = false
    private var wantFull = false
    private var step = 0 // hızlı art arda basışta eski gecikmeli adımlar iptal olur

    /**
     * Gerçek tam ekran. Compose'un WindowPlacement.Fullscreen'i ekranı kaplamış pencerede
     * başlık çubuğunu bırakıyordu; bu yüzden çerçeve doğrudan Windows'a kaldırtılır.
     * Ekranı kaplama / geri alma Java'ya yaptırılır ki çizim alanının boyutu doğru kalsın.
     */
    fun fullscreen(on: Boolean) {
        wantFull = on
        if (on == isFullscreen) return
        val f = frame as? java.awt.Frame ?: return
        // Pencere henüz ekranda değilse (açılışta doğrudan oynatma) biraz sonra uygula
        if (!f.isShowing) { later(250) { fullscreen(wantFull) }; return }
        if (on) exitPip()
        val mine = ++step
        isFullscreen = on
        Diag.log("pencere", if (on) "tam ekran" else "pencere kipi")
        if (on) {
            if (savedPlace == null) wasMax = f.extendedState and java.awt.Frame.MAXIMIZED_BOTH == java.awt.Frame.MAXIMIZED_BOTH
            if (wasMax) f.extendedState = java.awt.Frame.NORMAL
            later(120) { if (mine == step) native(f) { u, hwnd -> cover(u, hwnd) } }
        } else {
            native(f) { u, hwnd -> uncover(u, hwnd) }
            later(120) {
                if (mine != step) return@later
                if (wasMax && !PipState.inPip) f.extendedState = java.awt.Frame.MAXIMIZED_BOTH
                later(500) { Diag.log("pencere", "boyut ${f.width}x${f.height}, içerik ${configuration.screenWidthDp}x${configuration.screenHeightDp}") }
            }
        }
    }

    private fun later(ms: Int, block: () -> Unit) = javax.swing.Timer(ms) { block() }.apply { isRepeats = false }.start()

    private fun native(f: java.awt.Window, block: (User32, WinDef.HWND) -> Unit) {
        try { block(User32.INSTANCE, WinDef.HWND(Native.getWindowPointer(f))) }
        catch (e: Throwable) { Diag.log("pencere", "tam ekran yapılamadı: ${e.message}") }
    }

    private const val FRAME_FLAGS = 0x0020 or 0x0200 // SWP_FRAMECHANGED | SWP_NOOWNERZORDER

    private fun cover(u: User32, hwnd: WinDef.HWND) {
        val mon = WinUser.MONITORINFO()
        u.GetMonitorInfo(u.MonitorFromWindow(hwnd, WinUser.MONITOR_DEFAULTTONEAREST), mon)
        if (savedPlace == null) {
            savedPlace = WinUser.WINDOWPLACEMENT().also { u.GetWindowPlacement(hwnd, it) }
            savedStyle = u.GetWindowLong(hwnd, WinUser.GWL_STYLE)
        }
        // WS_CAPTION | WS_THICKFRAME kaldırılır
        u.SetWindowLong(hwnd, WinUser.GWL_STYLE, savedStyle and (0x00C00000 or 0x00040000).inv())
        val r = mon.rcMonitor
        u.SetWindowPos(hwnd, null, r.left, r.top, r.right - r.left, r.bottom - r.top, FRAME_FLAGS)
    }

    private fun uncover(u: User32, hwnd: WinDef.HWND) {
        val place = savedPlace ?: return // çerçeve henüz kaldırılmadıysa yapılacak bir şey yok
        u.SetWindowLong(hwnd, WinUser.GWL_STYLE, savedStyle)
        u.SetWindowPos(hwnd, null, 0, 0, 0, 0, FRAME_FLAGS or 0x0001 or 0x0002 or 0x0004) // NOSIZE | NOMOVE | NOZORDER
        u.SetWindowPlacement(hwnd, place)
        savedPlace = null
    }

    fun orientation(value: Int) = fullscreen(value == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)

    private var pipRestore: Pair<DpSize, WindowPosition>? = null
    var alwaysOnTop by mutableStateOf(false)

    /** Küçük, hep üstte duran pencere (Android'deki resim içinde resim). */
    fun enterPip() {
        val w = window ?: return
        fullscreen(false)
        w.placement = WindowPlacement.Floating
        pipRestore = w.size to w.position
        val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        w.size = DpSize(480.dp, 302.dp)
        w.position = WindowPosition((screen.x + screen.width - 496).dp, (screen.y + screen.height - 318).dp)
        alwaysOnTop = true
        PipState.inPip = true
    }

    fun exitPip() {
        val (size, pos) = pipRestore ?: return
        pipRestore = null
        alwaysOnTop = false
        PipState.inPip = false
        window?.let { it.placement = WindowPlacement.Floating; it.size = size; it.position = pos }
    }

    /** Büyüt düğmesiyle ya da elle büyütülürse küçük pencere kipinden çık. */
    fun windowChanged() {
        val w = window ?: return
        if (pipRestore != null && (w.placement != WindowPlacement.Floating || w.size.width > 760.dp)) {
            alwaysOnTop = false; PipState.inPip = false; pipRestore = null
        }
    }

    // ---------- ekranı açık tut ----------
    private interface Kernel32 : StdCallLibrary { fun SetThreadExecutionState(flags: Int): Int }
    private val kernel: Kernel32? by lazy { try { Native.load("kernel32", Kernel32::class.java) } catch (e: Throwable) { null } }
    fun keepAwake(on: Boolean) {
        // ES_CONTINUOUS | ES_DISPLAY_REQUIRED | ES_SYSTEM_REQUIRED
        javax.swing.SwingUtilities.invokeLater { try { kernel?.SetThreadExecutionState(if (on) 0x80000003.toInt() else 0x80000000.toInt()) } catch (e: Throwable) { } }
    }

    // ---------- bildirimler ----------
    var toastText by mutableStateOf("")
    var toastId by mutableIntStateOf(0)
    var toastLong = false
    fun toast(text: String, long: Boolean) = javax.swing.SwingUtilities.invokeLater { toastText = text; toastLong = long; toastId++ }

    private var tray: TrayIcon? = null
    fun notify(title: String, text: String) {
        try {
            if (tray == null && SystemTray.isSupported()) {
                val img = javax.imageio.ImageIO.read(javaClass.getResource("/icons/ic_launcher.png"))
                tray = TrayIcon(img, "AkayTV").apply { isImageAutoSize = true }.also { SystemTray.getSystemTray().add(it) }
            }
            tray?.displayMessage(title, text, TrayIcon.MessageType.INFO)
        } catch (e: Exception) { toast("$title — $text", true) }
    }

    private val timer by lazy { Timer("akay-hatirlatici", true) }
    fun schedule(pi: PendingIntent, at: Long) {
        timer.schedule((at - System.currentTimeMillis()).coerceAtLeast(0)) {
            val r = pi.intent.target?.getDeclaredConstructor()?.newInstance() as? BroadcastReceiver
            r?.onReceive(pi.context, pi.intent)
        }
        toast("Hatırlatıcı kuruldu (uygulama açıkken bildirir)", false)
    }

    // ---------- dış uygulamalar ----------
    fun startActivity(i: Intent) {
        val action = i.action.orEmpty()
        when {
            action.startsWith("ms-settings") -> ProcessBuilder("cmd", "/c", "start", "", action).start()
            action == Intent.ACTION_SEND -> {
                val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
                val dir = File(System.getProperty("user.home"), "Downloads").takeIf { it.isDirectory } ?: filesDir
                val f = File(dir, "AkayTV-tanilama.txt").apply { writeText(text) }
                toast("Rapor panoya kopyalandı ve kaydedildi: ${f.path}", true)
            }
            action == Intent.ACTION_VIEW -> {
                // Harici oynatıcı: adresi .m3u olarak varsayılan uygulamaya ver
                val url = i.data.toString()
                if (!Regex("^(https?|rtsp|rtmp|udp|file):", RegexOption.IGNORE_CASE).containsMatchIn(url) || url.any { it == '\r' || it == '\n' }) throw IllegalArgumentException("Adres açılamadı")
                val f = File(cacheDir, "harici.m3u").apply { writeText("#EXTM3U\n${url.substringBefore('|')}\n") }
                java.awt.Desktop.getDesktop().open(f)
            }
            else -> Diag.log("sistem", "desteklenmeyen istek: $action")
        }
    }

    init { volume = prefs("akay_desktop").getString("volume", "100")?.toIntOrNull() ?: 100 }
}

/** Geri (Esc) yığını: en son eklenen etkin işleyici çalışır. */
object Back {
    class Entry(val action: () -> Unit) { var enabled = true }
    private val list = ArrayList<Entry>()
    fun add(e: Entry) { list.add(e) }
    fun remove(e: Entry) { list.remove(e) }
    fun dispatch(): Boolean { val e = list.lastOrNull { it.enabled } ?: return false; e.action(); return true }
}
