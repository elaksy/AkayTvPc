# AkayTV – Windows

[AkayTV](https://github.com/elaksy/AkayTv) Android uygulamasının Windows sürümü. İçerik barındırmaz; yalnızca kendi listelerini oynatır.

Ekranlar, listeler, ayarlar ve oynatıcı arayüzü **Android deposundaki aynı kaynak dosyalarından** derlenir.
Bu depoda yalnızca Android'e özel parçaların Windows karşılıkları (`src/`), kurulum (`installer.iss`) ve derleme akışı vardır.

## Derleme
"Windows derle" iş akışı `AkayTV-Kurulum.exe` üretir.
- Bu depoya her gönderimde, ya da **Actions > Windows derle > Run workflow** ile çalışır.
- Günde bir kez Android kodunu kontrol eder; `app/` değiştiyse yeni Windows sürümü çıkarır.

Gereken gizli değişkenler (Settings > Secrets and variables > Actions):

| Ad | Ne için |
|---|---|
| `KEYSTORE_B64`, `KEYSTORE_PASS` | Kurulum dosyasını Akay anahtarıyla imzalar. Yoksa sürüm yayınlanmaz, otomatik güncelleme çalışmaz. |
| `TMDB_KEY` | Afiş, özet ve puan bilgileri |

Yerelde derlemek için Android deposunu `android/` klasörüne indirip `gradle createDistributable` çalıştır.

## Kullanım
- Kısayollar: **Esc** geri, **F11** tam ekran, **F12** hata analizi, **Ctrl+F** arama
- Windows'ta olmayanlar: Chromecast, sesli arama. Hatırlatıcılar yalnızca uygulama açıkken bildirir.
