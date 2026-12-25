# Kablosuz Kanal Sohbeti

| [English](README.md) | Türkçe |
|---|---|

Swing istemcisi ve birden fazla istemciyi destekleyen sunucusuyla Java masaüstü sohbet uygulaması. Kullanıcılar ortak lobiye katılabilir ve kanallar arasında geçiş yapabilir.

## Özellikler

- Swing masaüstü istemcisi
- 100 kanal; kullanıcılar ortak lobi olan `16` numaralı kanala bağlanır
- Canlı kanal doluluk bilgisi ve `kullanici@kanal` biçiminde kullanıcı listesi
- Sunucuda ayarlanabilir istemci sınırı (varsayılan: `100`)
- Özel kanallarda en fazla iki kullanıcı
- Basit, satır tabanlı istemci/sunucu protokolü

## Gereksinimler

- Java 17 veya üzeri
- Tek tıkla başlatıcı için Windows PowerShell

## Çalıştırma

### Windows

Uygulamayı derlemek, sunucuyu başlatmak ve iki istemci penceresi açmak için `start_chat.bat` dosyasına çift tıklayın. İstemci sayısını, portu ve sunucu sınırını parametrelerle de ayarlayabilirsiniz:

```powershell
.\start_chat.bat -ClientCount 3 -Port 5000 -MaxClients 100
```

İstemcide sunucu adresini, portu ve kullanıcı adını girip **Connect** seçeneğine tıklayın. Sohbet etmek için mesaj kutusunu, kanal değiştirmek için **Go channel** alanını kullanın.

### Terminalden manuel başlatma

Proje klasöründe PowerShell açıp Java kaynak dosyalarını derleyin:

```powershell
New-Item -ItemType Directory -Force out | Out-Null
$javaFiles = Get-ChildItem -Path src\main\java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac -d out $javaFiles
if ($LASTEXITCODE -ne 0) { throw "Compilation failed." }
```

Aynı terminalde sunucuyu başlatın. İsteğe bağlı parametreler port ve en fazla istemci sayısıdır:

```powershell
java -cp out com.wirelesschat.server.ChatServerMain 5000 100
```

Proje klasöründe ikinci bir PowerShell penceresi açıp istemciyi başlatın:

```powershell
java -cp out com.wirelesschat.client.ChatClientMain
```

Daha fazla istemci açmak için istemci komutunu başka bir terminalde yeniden çalıştırın. Bağlantı ekranında `localhost` ve `5000` portunu kullanın. Sohbet ederken sunucu terminali açık kalmalıdır.

## Proje yapısı

- `server` — sunucu başlangıcı ve kanal yönetimi
- `client` — masaüstü istemcisi başlangıcı, Swing arayüzü ve ağ katmanı
- `common` — protokol yardımcıları

## Protokol özeti

İstemciden sunucuya:

- `HELLO|username`
- `MSG|base64(message)`
- `SWITCH|channelNumber`
- `LIST`
- `BYE`

Sunucudan istemciye:

- `CONNECTED|currentChannel|totalChannels`
- `MESSAGE|channel|from|epochMillis|base64(message)`
- `SYSTEM|base64(text)`
- `USERLIST|base64(user1@channel,user2@channel,...)`
- `CHANNELS|base64(1:occupancy,2:occupancy,...)`
- `ERROR|code`

## Mevcut kurallar ve kısıtlamalar

- Kullanıcı adları 3–20 karakter olmalı; yalnızca harf, rakam, `_` veya `-` içerebilir.
- `16` numaralı kanal ortak lobidir. Diğer kanallarda en fazla iki kullanıcı bulunabilir.
- Mesajlar saklanmaz; istemciler bağlantıyı kestiğinde veya sunucu durduğunda sohbet geçmişi kaybolur.
- Mevcut protokol, aktarım şifrelemesi veya kullanıcı kimlik doğrulaması sağlamaz.

## Gelecekte eklenebilecek iyileştirmeler

- Kullanıcı kontrollü saklama ve saklama süresiyle özel mesajlar ve sohbet geçmişi eklemek.
- Yeniden bağlanma desteği ve istemcide daha anlaşılır bağlantı durumu eklemek.
- Kanal kapasitesi, kullanıcı adı doğrulaması ve protokol işleyişi için otomatik testler eklemek.
- Güvenilir yerel ağ dışında kullanımdan önce kimlik doğrulama ve şifreli bağlantı eklemek.

Bunlar öneridir; uygulamada şu anda bulunan özellikler değildir.
