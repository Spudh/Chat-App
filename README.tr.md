# Kablosuz Kanal Sohbeti

| [English](README.md) | Türkçe |
|---|---|

Swing istemcisi ve birden fazla istemciyi destekleyen sunucusuyla Java masaüstü sohbet uygulaması.

## Özellikler

- Sunucu sertifikası doğrulanan TLS bağlantısı üzerinden hesap oluşturma ve parolayla giriş
- 100 kanal; `16` numaralı ortak lobi ve diğer kanallarda iki kişi sınırı
- Alıcı çevrimdışıyken gönderilenler dahil özel mesajlar
- Kullanıcıya özel mesaj geçmişi, okunmamış sayısı, elle okundu işaretleme ve 30 günlük saklama
- Bağlantı durumu, otomatik yeniden bağlanma, açık/koyu tema ve canlı kullanıcı/kanal listeleri
- Maven Wrapper ve otomatik protokol, depolama ve sunucu entegrasyon testleri

## Gereksinimler

- `java` ve `keytool` içeren JDK 17 veya üzeri
- Maven ve bağımlılıkları indirmek için ilk derlemede internet bağlantısı
- Aşağıdaki örnekler ve başlatıcı için Windows PowerShell
- Yönetici tarafından sağlanan PKCS12 sunucu anahtar deposu ve istemci güven deposu

**Uyumluluk değişikliği:** bu sürüm TLS ve hesap gerektirir. Eski, şifresiz istemciler bağlanamaz.

## TLS kurulumu

Sunucu yöneticisi, özel anahtarı ve sertifikayı içeren bir PKCS12 anahtar deposu sağlamalıdır. Her istemcide güvenilen sertifika veya sertifika otoritesini içeren ayrı bir PKCS12 güven deposu bulunmalıdır. İstemcide girilen sunucu adı, sertifikanın alternatif adlarından biriyle eşleşmelidir. Sertifikayı güvenli bir kanaldan dağıtıp parmak izini doğrulayın; **özel anahtar deposunu ve parolasını istemcilerle paylaşmayın**.

### Yerel deneme sertifikası

Aşağıdaki örnek `localhost` ve `127.0.0.1` için kendinden imzalı sertifika oluşturur. Yerel deneme içindir; paylaşılan ağdaki sertifika yönetiminin yerine geçmez. Komutları proje klasöründeki PowerShell'de çalıştırın:

```powershell
$env:CHAT_KEYSTORE = Join-Path (Get-Location) 'server.p12'
$env:CHAT_TRUSTSTORE = Join-Path (Get-Location) 'trust.p12'
$securePassword = Read-Host 'Yerel anahtar deposu parolası' -AsSecureString
$pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
try {
    $env:CHAT_KEYSTORE_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
}
$env:CHAT_TRUSTSTORE_PASSWORD = $env:CHAT_KEYSTORE_PASSWORD
keytool -genkeypair -alias chat -keyalg RSA -keysize 3072 -validity 365 -storetype PKCS12 -keystore $env:CHAT_KEYSTORE -storepass:env CHAT_KEYSTORE_PASSWORD -keypass:env CHAT_KEYSTORE_PASSWORD -dname "CN=localhost" -ext "SAN=DNS:localhost,IP:127.0.0.1"
keytool -exportcert -rfc -alias chat -keystore $env:CHAT_KEYSTORE -storepass:env CHAT_KEYSTORE_PASSWORD -file server.crt
keytool -importcert -noprompt -alias chat -storetype PKCS12 -keystore $env:CHAT_TRUSTSTORE -storepass:env CHAT_TRUSTSTORE_PASSWORD -file server.crt
```

Anahtar deposu için en az altı karakterlik bir parola kullanın. Dosyayı ve parolasını gizli tutun. Gerçek kullanımda sunucunun gerçek adına ait sertifika kullanın ve sertifikaya güvenmeden önce bağımsız olarak doğrulayın. Başka bir istemci makinesine yalnızca açık sertifikanın güven deposuna aktarılması gerekir.

Başlatmadan önce süreç ortam değişkenlerini ayarlayın:

| Süreç | Değişken | Açıklama |
|---|---|---|
| Sunucu | `CHAT_KEYSTORE` | PKCS12 anahtar deposu yolu |
| Sunucu | `CHAT_KEYSTORE_PASSWORD` | Depo ve özel anahtar parolası |
| Sunucu | `CHAT_DATA_DIR` | İsteğe bağlı veritabanı klasörü; varsayılan çalışma klasöründeki `data` |
| İstemci | `CHAT_TRUSTSTORE` | PKCS12 güven deposu yolu |
| İstemci | `CHAT_TRUSTSTORE_PASSWORD` | Güven deposu parolası |

Dosyaları, ortam değişkenlerini ve veritabanı yedeklerini işletim sistemi izinleriyle koruyun. Parolalar ve sertifika dosyaları depoya dahil değildir. İstemci değişkenlerini her istemci ortamında ayrı ayarlayın; istemcilerin sunucu anahtar deposu değişkenlerine ihtiyacı yoktur.

## Çalıştırma

### Windows başlatıcısı

Dört TLS değişkenini **aynı PowerShell oturumunda** ayarladıktan sonra:

```powershell
.\start_chat.bat -ClientCount 2 -Port 5000 -MaxClients 100
```

Başlatıcı projeyi derler, sunucu terminalini açar, portu bekler ve istenen sayıda istemci penceresi açar. Batch dosyasına çift tıklamak yalnızca değişkenler Explorer'ın başlattığı süreçte zaten mevcutsa çalışır.

### Terminalden manuel başlatma

Proje klasöründe uygulamayı derleyip çalışma zamanı sınıf yolunu oluşturun:

```powershell
.\mvnw.cmd -DskipTests package dependency:build-classpath "-Dmdep.outputFile=target\classpath.txt" "-DincludeScope=runtime"
```

Sunucu TLS değişkenlerinin ayarlı olduğu terminalde sunucuyu başlatın:

```powershell
$classpath = "target\classes;" + (Get-Content -Raw target\classpath.txt).Trim()
java -cp $classpath com.wirelesschat.server.ChatServerMain 5000 100
```

İstemci güven deposu değişkenlerinin ayarlı olduğu başka bir terminalde istemciyi başlatın:

```powershell
$classpath = "target\classes;" + (Get-Content -Raw target\classpath.txt).Trim()
java -cp $classpath com.wirelesschat.client.ChatClientMain
```

Ek istemcileri ayrı terminallerde başlatın. Yukarıdaki yerel sertifika için `localhost` ve `5000` portunu kullanın.

### Uygulamayı deneyin

1. Her istemcide farklı bir kullanıcı adı ve parola girin, **Create account** seçeneğini işaretleyip **Connect** düğmesine basın. Sonraki girişlerde **Create account** işaretini kaldırın.
2. Kanal mesajı gönderin veya özel mesaj için **Private to** alanına başka bir hesabın kullanıcı adını yazın. Çevrimdışı alıcı mesajı sonraki girişinde alır.
3. Okunmamış mesajları **Mark read** ile işaretleyin, **Go channel** ile kanal değiştirin ve **Dark theme** ile temayı değiştirin.
4. Beklenmedik bağlantı kopmalarında yeniden denemek için **Auto reconnect** seçili kalsın. Denemeyi durdurmak için **Disconnect** kullanın.

Kullanıcı adları 3–20 ASCII harf, rakam, `_` veya `-` içermelidir; yeni hesap parolaları 12–128 karakter olmalıdır. Henüz parola sıfırlama veya hesap kurtarma yoktur.

### Testler

```powershell
.\mvnw.cmd test
```

Testler geçici sertifikalar, güven depoları, hesaplar ve veritabanları oluşturur; çalışan sunucunun verilerini kullanmaz.

## Mimari

```mermaid
flowchart LR
    UI["Swing istemcisi"] --> Client["İstemci ağ katmanı"]
    Client <-->|"TLS + satır protokolü"| Server["Sohbet sunucusu"]
    Other["Diğer istemciler"] <-->|"TLS + satır protokolü"| Server
    Server --> State["Çevrimiçi kullanıcılar ve kanal doluluğu"]
    Server --> Database["H2 hesap ve mesaj geçmişi"]
```

Parolalar rastgele tuzlu PBKDF2-HMAC-SHA256 özetleri olarak saklanır. Sunucu mesajları saklar ve okuyabilir: TLS **aktarım şifrelemesidir**, uçtan uca şifreleme değildir ve H2 veritabanı diskte şifreli değildir. Veri klasörüne ve yedeklere erişimi sınırlandırın.

Geçmişte kanal mesajlarını yalnızca gönderen ve mesaj gönderilirken kanalda bulunan alıcılar, özel mesajları ise yalnızca gönderen ve alıcı görür. İki kişilik kanala sonradan katılan kişi eski mesajları okuyamaz. Kanal kapasitesi bir davet veya erişim kontrol sistemi **değildir**: hesabı olan herkes boş kanala katılabilir. 30 günden eski veriler geçmişte gösterilmez; sunucu başlangıcında ve saatlik temizlikte silinir. Yedeklerde ve veritabanının boş alanında kopyalar kalabilir.

## Protokol özeti

Komutlar TLS üzerinden UTF-8 kullanır. Metin ve parolalar çerçeveleme için Base64 ile kodlanır; Base64 şifreleme değildir.

İstemciden sunucuya: `REGISTER|username|base64(password)`, `LOGIN|username|base64(password)`, `MSG|base64(text)`, `DM|recipient|base64(text)`, `SWITCH|channel`, `READ|messageId`, `LIST`, `BYE`.

Sunucudan istemciye: `CONNECTED|channel|channelCount`, `STORED|id|sender|recipient|channel|epochMillis|base64(text)|unread`, `HISTORY_END`, `READACK|messageId`, `SYSTEM|base64(text)`, `USERLIST|base64(users)`, `CHANNELS|base64(channels)`, `ERROR|code`. Kanal mesajlarında alıcı alanı, özel mesajlarda kanal alanı boştur.

Bu bir eğitim uygulamasıdır; bağımsız denetimden geçmiş bir güvenlik ürünü değildir. Parola sıfırlama, hesap silme, sunucu genelinde giriş hızı sınırlaması veya uçtan uca şifreleme henüz yoktur.
