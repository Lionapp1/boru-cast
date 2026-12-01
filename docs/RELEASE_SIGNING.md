# Sürüm ve İmzalama

## 1) Yerel/CI imzalama mantığı
- `keystore.properties` varsa ve doluysa **release** imzası kullanılır.
- Yoksa build **debug/unsigned release** yerine CI'da debug APK üretir; release imzası için secrets gerekir.
- `keystore.properties`, `*.jks`, `*.keystore` `.gitignore` içindedir; commit etmeyin.

## 2) Keystore oluşturma
```bash
keytool -genkeypair -v \
  -keystore release-keystore.jks \
  -alias borucast \
  -keyalg RSA -keysize 2048 -validity 10000
```

`keystore.properties` oluştur:
```properties
storeFile=release-keystore.jks
storePassword=...
keyAlias=borucast
keyPassword=...
```

## 3) GitHub Actions Secrets
Repo Settings → Secrets and variables → Actions:
- `ANDROID_KEYSTORE_BASE64`: `base64 -w0 release-keystore.jks`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS` (örn. `borucast`)
- `ANDROID_KEY_PASSWORD`

Secrets varsa workflow release APK imzalar.

## 4) Sürüm çıkarma
Tag atınca release oluşturulur:
```bash
git tag v0.2.0
git push origin v0.2.0
```
Workflow: versionName=`0.2.0`, versionCode=`GITHUB_RUN_NUMBER`, APK'lar GitHub Release'e eklenir.

## 5) TV uyumu notları
- Receiver manifest: `LEANBACK_LAUNCHER`, `leanback required=false`, `touchscreen required=false`.
- Banner: `@drawable/boru_banner` (320x180 önerilir; mevcut basit placeholder, üretim için marka banner ile değiştirin).
- Gerçek cihaz testi olmadan "TV'de mükemmel çalışıyor" iddiası yapılmaz.
