package com.akay.tv.desktop

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.view.RootView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.akay.tv.*
import kotlinx.coroutines.delay
import okio.Path.Companion.toOkioPath

private fun scheme(primary: Color) = darkColorScheme(
    primary = primary, onPrimary = Color(0xFF0E0F1A),
    secondary = Color(0xFFFFC857),
    background = Color(0xFF0E0F1A), surface = Color(0xFF161728),
    surfaceVariant = Color(0xFF23253B), onSurface = Color(0xFFECECF6), onBackground = Color(0xFFECECF6)
)

fun main() {
    val app = Context()
    val activity = Activity(app)
    Diag.init(app)
    Desk.watchFreezes()
    Diag.log("uygulama", "açıldı · sürüm ${BuildConfig.VERSION_NAME}")
    ListCache.init(app)
    val st = AppState(app)
    Theme.idx = st.prefs.int("accent", 2)
    val mb = listOf(100, 250, 500, 1000)[st.prefs.int("cacheIdx", 1).coerceIn(0, 3)]
    SingletonImageLoader.setSafe { pc: PlatformContext ->
        ImageLoader.Builder(pc)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .diskCache { DiskCache.Builder().directory(Desk.cacheDir.resolve("img").toOkioPath()).maxSizeBytes(mb * 1024L * 1024L).build() }
            .crossfade(true).build()
    }
    st.autoBackup(app)
    Power.refresh(app, st.prefs)
    val view = RootView()

    application {
        val saved = Desk.prefs("akay_desktop")
        val width = saved.getString("w", null)?.toFloatOrNull()?.coerceIn(800f, 4000f) ?: 1280f
        val height = saved.getString("h", null)?.toFloatOrNull()?.coerceIn(560f, 2400f) ?: 800f
        // Pencere ekrandan büyük açılmasın (yoksa başlık çubuğu ekran dışında kalıyor)
        val area = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val ws = rememberWindowState(
            size = DpSize(minOf(width, area.width.toFloat()).dp, minOf(height, area.height.toFloat()).dp), position = WindowPosition(Alignment.Center),
            placement = if (saved.getString("max", null) == "1") WindowPlacement.Maximized else WindowPlacement.Floating
        )
        Desk.window = ws
        LaunchedEffect(ws.size, ws.placement, Desk.isFullscreen) {
            delay(400)
            Desk.windowChanged()
            if (!PipState.inPip && !Desk.isFullscreen) {
                saved.edit().putString("max", if (ws.placement == WindowPlacement.Maximized) "1" else "0").apply()
                if (ws.placement == WindowPlacement.Floating) saved.edit().putString("w", ws.size.width.value.toString()).putString("h", ws.size.height.value.toString()).apply()
            }
        }
        val icon = remember(Desk.appIcon) { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(R.bytes(Desk.appIcon)).toComposeImageBitmap()) }
        LaunchedEffect(Unit) { Desk.appIcon = st.prefs.int("appIcon", 0).coerceIn(0, 6) }

        // Arayüzde yakalanmayan hata: kaydet (sonraki açılışta rapor penceresi çıkar), sonra olağan akış
        CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides WindowExceptionHandlerFactory { w ->
            WindowExceptionHandler { e ->
                try {
                    java.io.File(Desk.filesDir, "crash.txt").writeText("Zaman: ${java.util.Date()}\n${e.stackTraceToString().take(6000)}\n\n" + Diag.report(activity))
                } catch (x: Throwable) { }
                DefaultWindowExceptionHandlerFactory.exceptionHandler(w).onException(e)
            }
        }) {
        Window(
            onCloseRequest = ::exitApplication,
            state = ws,
            title = if (PipState.inPip) "AkayTV — küçük pencere (Esc: büyüt)" else "AkayTV",
            icon = icon,
            alwaysOnTop = Desk.alwaysOnTop,
            onKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) false
                else when {
                    e.key == Key.Escape -> {
                        if (PipState.inPip) { Desk.exitPip(); true }
                        else if (Back.dispatch()) true
                        else if (Desk.isFullscreen) { Desk.fullscreen(false); true } else false
                    }
                    e.key == Key.F12 -> { Desk.showDiag = !Desk.showDiag; true }
                    e.key == Key.F11 -> { Desk.fullscreen(!Desk.isFullscreen); true }
                    e.key == Key.F && e.isCtrlPressed && !PipState.active -> { SearchBus.request(); true }
                    else -> false
                }
            }
        ) {
            Desk.frame = window
            BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0E0F1A))) {
                val cfg = Configuration(maxWidth.value.toInt(), maxHeight.value.toInt())
                Desk.configuration = cfg
                val base = LocalDensity.current
                val fontScale = st.prefs.int("fontScale", 100) / 100f
                CompositionLocalProvider(
                    LocalContext provides activity,
                    LocalView provides view,
                    LocalConfiguration provides cfg,
                    LocalPrefs provides st.prefs,
                    LocalDensity provides Density(base.density, base.fontScale * fontScale)
                ) {
                    MaterialTheme(colorScheme = scheme(Violet)) {
                        var splash by remember { mutableStateOf(st.prefs.bool("splashAnim", true)) }
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Crossfade(splash, animationSpec = tween(400), label = "splash") { s ->
                                val test = System.getenv("AKAY_PLAY")
                                if (test != null) TestPlayer(st, test) else if (s) AkaiSplash { splash = false } else AppRoot(st)
                            }
                        }
                        ToastHost()
                        if (Desk.showDiag) DiagPanel()
                    }
                }
            }
        }
        }
    }
}

/** Hata analizi: son çökme ve son olaylar, kendiliğinden yenilenir. Hiçbir yere gönderilmez. */
@Composable
private fun DiagPanel() {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(Diag.report(ctx)) }
    LaunchedEffect(Unit) { while (true) { delay(1000); text = Diag.report(ctx) } }
    EscCloses { Desk.showDiag = false }
    Column(Modifier.fillMaxSize().background(Color(0xF20E0F1A)).pointerInput(Unit) { detectTapGestures { } }.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hata analizi", Modifier.weight(1f), color = Color.White, fontSize = 20.sp)
            TextButton(onClick = { Diag.share(ctx) }) { Text("Kopyala ve kaydet") }
            TextButton(onClick = { Diag.clearCrash(); text = Diag.report(ctx) }) { Text("Çökme kaydını sil") }
            TextButton(onClick = { Desk.showDiag = false }) { Text("Kapat (Esc)") }
        }
        SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(text, color = Color(0xFFCFD2EA), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
fun EscCloses(close: () -> Unit) = androidx.activity.compose.BackHandler(true, close)

/** Yalnızca derleme sunucusundaki deneme içindir (AKAY_PLAY değişkeni). */
@Composable
private fun TestPlayer(st: AppState, url: String) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        delay(20_000)
        java.io.File(Desk.filesDir, "rapor.txt").writeText(Diag.report(ctx))
    }
    PlayerScreen(PlayReq("Deneme videosu", url, "deneme", false), st, "default", null) {}
}

@Composable
private fun BoxScope.ToastHost() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Desk.toastId) {
        if (Desk.toastId > 0) { shown = true; delay(if (Desk.toastLong) 4500 else 2200); shown = false }
    }
    if (shown) Text(
        Desk.toastText,
        Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp, start = 24.dp, end = 24.dp)
            .clip(RoundedCornerShape(22.dp)).background(Color(0xEE2A2C44)).padding(horizontal = 18.dp, vertical = 10.dp),
        color = Color.White, fontSize = 13.sp
    )
}
