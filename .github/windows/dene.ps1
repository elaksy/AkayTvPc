# Derleme sunucusunda: kur, demo listeleriyle aç, ekran görüntüsü al.
$ErrorActionPreference = 'Continue'
$out = "$PWD\sonuc"; New-Item -ItemType Directory -Force $out | Out-Null
$log = "$out\rapor.txt"
function say($t) { $t | Tee-Object -FilePath $log -Append }

$setup = Resolve-Path build\installer\AkayTV-Kurulum.exe
Start-Process $setup -ArgumentList '/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART','/NORELAUNCH=1' -Wait
$exe = "$env:LOCALAPPDATA\Programs\AkayTV\AkayTV.exe"
say "Kurulum: $(Test-Path $exe)"

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @"
using System; using System.Runtime.InteropServices;
public class U {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, UIntPtr e);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr FindWindow(string c, string t);
  [DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr h);
  [DllImport("user32.dll")] public static extern int GetWindowLong(IntPtr h, int i);
  [StructLayout(LayoutKind.Sequential)] public struct R { public int L, T, Rt, B; }
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out R r);
}
"@
function shot($name) {
  $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
  $bmp = New-Object System.Drawing.Bitmap $b.Width, $b.Height
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
  $bmp.Save("$out\$name.png"); $g.Dispose(); $bmp.Dispose()
}
# Pencerenin gerçekten tam ekran olup olmadığını ölç: başlık çubuğu yok ve ekranın tamamını kaplıyor
function olc($p, $ad) {
  $h = [U]::FindWindow([NullString]::Value, "AkayTV"); $r = New-Object U+R; [U]::GetWindowRect($h, [ref]$r) | Out-Null
  $s = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
  $baslik = ([U]::GetWindowLong($h, -16) -band 0x00C00000) -eq 0x00C00000
  $tam = (-not $baslik) -and $r.L -le 0 -and $r.T -le 0 -and $r.Rt -ge $s.Width -and $r.B -ge $s.Height
  $kap = [U]::IsZoomed($h); say "ÖLÇÜM $ad : bulundu=$($h -ne [IntPtr]::Zero) tamEkran=$tam kapli=$kap baslik=$baslik pencere=$($r.L),$($r.T),$($r.Rt),$($r.B) ekran=$($s.Width)x$($s.Height)"
}
function click($x, $y) { [U]::SetCursorPos($x, $y) | Out-Null; [U]::mouse_event(2,0,0,0,[UIntPtr]::Zero); [U]::mouse_event(4,0,0,0,[UIntPtr]::Zero) }

$raw = "https://raw.githubusercontent.com/elaksy/AkayTv/main/demo"
function seed($dir) {
  New-Item -ItemType Directory -Force "$dir\files" | Out-Null
  $acc = ConvertTo-Json -Compress @(
    @{id='d1';name='Canlı';type='m3u';url="$raw/canli.m3u";target='live'},
    @{id='d2';name='Filmler';type='m3u';url="$raw/film.m3u";target='movie'},
    @{id='d3';name='Diziler';type='m3u';url="$raw/dizi.m3u";target='series'})
  $prof = '[{"id":"default","name":"Deneme","pin":"","kids":false,"avatar":3}]'
  @{accounts=$acc; profiles=$prof; activeAccount='d1'; skipSetup=$true} | ConvertTo-Json | Set-Content -Encoding utf8NoBOM "$dir\files\akay.json"
  @{profileDone='true'; modeChosen='1'; uiMode='tv'; splashAnim='false'; autoUpdate='false'} | ConvertTo-Json | Set-Content -Encoding utf8NoBOM "$dir\files\akay_prefs.json"
  @{max='1'} | ConvertTo-Json | Set-Content -Encoding utf8NoBOM "$dir\files\akay_desktop.json"
}
$env:SKIKO_RENDER_API = 'SOFTWARE'

# 1) İlk açılış (boş kurulum)
$env:AKAY_HOME = "$env:TEMP\akay-bos"
$p = Start-Process $exe -PassThru; Start-Sleep 25; shot '01-ilk-acilis'
say "İlk açılış çalışıyor: $(-not $p.HasExited)"
Get-Process AkayTV -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep 2

# 2) Demo listeleriyle gezinme
$env:AKAY_HOME = "$env:TEMP\akay-demo"; seed $env:AKAY_HOME
$p = Start-Process $exe -PassThru; Start-Sleep 25; shot '02-profil'
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}'); Start-Sleep 15; shot '03-ana-sayfa'
$b = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
$i = 1
foreach ($n in 'canli','filmler','diziler','radyo','ayarlar') {
  click ([int]($b.Width * (2*$i+1) / 12)) ($b.Height - 34); Start-Sleep 7; shot "0$($i+3)-$n"; $i++
}
say "Gezinme sonrası çalışıyor: $(-not $p.HasExited)"
if (Test-Path "$env:AKAY_HOME\files\crash.txt") { Get-Content "$env:AKAY_HOME\files\crash.txt" | Add-Content $log }
Get-Process AkayTV -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep 2

# 3) Özellik özellik deneme: klavye, arama, tam ekran, Esc, detay, hata analizi
$env:AKAY_HOME = "$env:TEMP\akay-test"; seed $env:AKAY_HOME
$p = Start-Process $exe -PassThru; Start-Sleep 25
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}'); Start-Sleep 15
$b = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
function tab($i) { click ([int]($b.Width * (2*$i+1) / 12)) ($b.Height - 34); Start-Sleep 6 }
function keys($t) { [System.Windows.Forms.SendKeys]::SendWait($t); Start-Sleep 4 }

click 400 80; Start-Sleep 2; keys 'matrix'; shot '20-ana-arama'
keys '^a{BACKSPACE}'
tab 1; click 400 84; Start-Sleep 2; keys 'trt'; shot '21-kanal-arama'
click 400 214; Start-Sleep 14; shot '22-kanal-acildi'; olc $p 'kanal açılınca'
click 300 460; Start-Sleep 1; shot '23-kanal-dugmeler'
keys '{F11}'; shot '25-f11'; olc $p 'F11 sonrası'
keys '{ESC}'; keys '{ESC}'; shot '26-esc-sonrasi'
keys '{ESC}'; shot '27-esc-sonrasi-2'
tab 2; click 400 84; Start-Sleep 2; keys 'matrix'; shot '28-film-arama'
click 70 250; Start-Sleep 6; shot '29-film-detay'
keys '{ESC}'
tab 3; click 400 84; Start-Sleep 2; keys 'the'; shot '30-dizi-arama'
tab 5; shot '31-ayarlar'
click 250 400; Start-Sleep 5; shot '32-hesap-yonetimi'
keys '{ESC}'
keys '{F12}'; shot '33-hata-analizi'
say "Özellik denemesi sonunda çalışıyor: $(-not $p.HasExited)"
if (Test-Path "$env:AKAY_HOME\files\akay.log") { say '--- akay.log ---'; Get-Content "$env:AKAY_HOME\files\akay.log" | Add-Content $log }
if (Test-Path "$env:AKAY_HOME\files\crash.txt") { say '--- ÇÖKME ---'; Get-Content "$env:AKAY_HOME\files\crash.txt" | Add-Content $log }
Get-Process AkayTV -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep 2

# 3) Oynatıcı (VLC)
$env:AKAY_HOME = "$env:TEMP\akay-video"; seed $env:AKAY_HOME
$url = 'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8'   # herkese açık deneme yayını (HLS)
$env:AKAY_PLAY = $url
$p = Start-Process $exe -PassThru; Start-Sleep 14; shot '09-oynatici'; olc $p 'oynatıcı açılışı'; Start-Sleep 9; shot '10-oynatici'
$b = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
function goster { click ([int]($b.Width * 0.3)) ([int]($b.Height * 0.6)); Start-Sleep 2 }
goster; shot '11-dugmeler'
keys '{F11}'; olc $p 'F11 ile küçültme'; shot '12-pencere'
keys '{F11}'; olc $p 'F11 ile büyütme'; shot '13-tam'
say "Oynatıcı çalışıyor: $(-not $p.HasExited)  adres: $url"
if (Test-Path "$env:AKAY_HOME\files\rapor.txt") { Get-Content "$env:AKAY_HOME\files\rapor.txt" | Add-Content $log }
if (Test-Path "$env:AKAY_HOME\files\crash.txt") { Get-Content "$env:AKAY_HOME\files\crash.txt" | Add-Content $log }
Get-Process AkayTV -ErrorAction SilentlyContinue | Stop-Process -Force
