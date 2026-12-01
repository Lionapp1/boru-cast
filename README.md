# BÖRÜ CAST

**Telefonundan televizyona. Yerel ağda, sade ve güvenli.**

BÖRÜ CAST; Android telefonlardan Android TV alıcısına veya tarayıcı üzerinden açılabilen TV alıcısına fotoğraf, video, müzik ve dosya göndermek için geliştirilen açık kaynaklı bir projedir.

## Bu depoda neler var

- **`android-sender`**: Android telefon gönderici uygulaması (Kotlin + Jetpack Compose).
- **`android-receiver-tv`**: Android TV / Android cihazlar için yerel alıcı uygulaması. PIN üretir, QR gösterir, aynı ağdaki göndericiden medya/dosya kabul eder.

## Mevcut çalışan akışlar

### 1) Android TV / Android alıcı uygulaması
1. TV/Android cihazda `android-receiver-tv` APK'sını kur ve aç.
2. Alıcı ekranda 6 haneli PIN ve QR/adres gösterir.
3. Telefondaki `android-sender` uygulamasında alıcı adresini ve PIN'i girip **Eşleştir**.
4. İçerik seçip **Alıcıya gönder**.

### 2) Tarayıcı alıcısı (yedek)
1. Telefonda içerik seç.
2. **Tarayıcı aktarımını başlat**.
3. TV tarayıcısında gösterilen `http://telefon-ip:8080` adresini aç.
4. PIN gir; medya oynat veya dosyayı indir.

## Geliştirme durumu

- [x] Android/Compose gönderici iskeleti
- [x] Yerel ağda tarayıcı üzerinden medya/dosya aktarımı
- [x] PIN tabanlı eşleştirme (tek kullanımlık, süreli)
- [x] Android alıcı modülü iskeleti (PIN/QR, upload/medya sunumu)
- [x] GitHub Actions ile iki APK derleme
- [ ] Otomatik cihaz keşfi (mDNS/NSD)
- [ ] QR tarayıcıyla tam otomatik eşleştirme
- [ ] MediaProjection + WebRTC canlı ekran yansıtma
- [ ] Tam uzaktan kumanda protokolü ve TV odak UX
- [ ] Gerçek cihaz uçtan uca kabul testleri

> Ekran yansıtma ve tam uzaktan kumanda **geliştirme aşamasındadır**; gerçek cihazda doğrulanmadan tamamlandı sayılmaz.

## Derleme

Gereksinimler:
- JDK 17
- Android SDK Platform 35
- Gradle 8.9
- Android Gradle Plugin 8.7.3

Komutlar:

```bash
gradle :android-sender:assembleDebug :android-receiver-tv:assembleDebug
# İmzalı release (keystore.properties gerekli)
gradle :android-sender:assembleRelease :android-receiver-tv:assembleRelease -PversionName=0.2.0 -PversionCode=2
```

APK çıktıları:
- `android-sender/build/outputs/apk/debug|release/`
- `android-receiver-tv/build/outputs/apk/debug|release/`

## İmzalama ve sürüm

- İmzalama/secrets/tag release akışı: [`docs/RELEASE_SIGNING.md`](docs/RELEASE_SIGNING.md)
- `v*` tag push edildiğinde GitHub Actions APK'ları derler ve Release'e ekler.
- Release imzası için repo secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
- Secrets yoksa CI debug APK üretir; bu, mağaza/kalıcı güncelleme imzası yerine geçmez.

## Güvenlik ilkeleri

- Varsayılan aktarım aynı yerel ağdadır; bulut aktarımı varsayılan değildir.
- PIN kısa ömürlü ve tek kullanımlıktır.
- Ekran paylaşımı MediaProjection sistem izni olmadan başlatılmayacaktır.
- Ağ oturumu doğrulanmadan dosya/komut kabul edilmemelidir.

## Lisans

MIT
