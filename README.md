# ProjectMidterm - Wireless Channel Chat (Java)

Bu proje, Java ile yazilmis istemci-sunucu tabanli bir masaustu chat uygulamasidir.

## Ozellikler

- Masaustu istemci (Swing GUI)
- Ortak kanal: `16`
- Toplam kanal sayisi: `100`
- Kullanici baglandiginda kanal `16`'da baslar
- Kanal degistirme araligi: `1..100`
- Kanal listesi ve doluluk bilgisi canli gorunur
- Kullanici listesi `username@channel` formatinda canli gorunur
- Sunucu tarafinda istemci limiti (varsayilan: `100`)
- Ozel kanallarda kapasite kontrolu (`16` disindaki kanallar en fazla 2 kisi)

## Proje Yapisi

- `com.projectmidterm.server.ChatServerMain`: Sunucu baslatma sinifi
- `com.projectmidterm.server.ChatServer`: Sunucu cekirdegi
- `com.projectmidterm.client.ChatClientMain`: GUI istemci baslatma sinifi
- `com.projectmidterm.client.ChatClientUI`: Swing arayuzu
- `com.projectmidterm.client.ChatClient`: Istemci ag katmani
- `com.projectmidterm.common.ProtocolUtil`: Basit protokol yardimcilari

## Calistirma

### Tek tikla (Windows)

- Proje klasorunde `start_chat.bat` dosyasina cift tikla.
- Script once derler, sonra 1 server terminali ve varsayilan 2 istemci penceresi acar.

Istersen terminalden parametre ile calistir:

```powershell
.\start_chat.bat -ClientCount 3 -Port 5000 -MaxClients 100
```

### 1) Sunucuyu baslat

```bash
mvn -q -DskipTests exec:java -Dexec.mainClass=com.projectmidterm.server.

cd C:\Users\Ahmet\Desktop\ProjectMidterm
java -cp out com.projectmidterm.server.ChatServerMain
```

Opsiyonel argumanlar:

```bash
mvn -q -DskipTests exec:java -Dexec.mainClass=com.projectmidterm.server.ChatServerMain -Dexec.args="5000 100"
```

- `5000`: port
- `100`: max istemci

### 2) Istemciyi baslat

Ayni anda birden fazla terminalden calistirabilirsin:

```bash
mvn -q -DskipTests exec:java -Dexec.mainClass=com.projectmidterm.client.ChatClientMain

cd C:\Users\Ahmet\Desktop\ProjectMidterm
java -cp out com.projectmidterm.client.ChatClientMain
```

GUI uzerinden:

- Host/Port/Username gir
- `Connect` ile baglan
- Mesaj kutusundan yazarak gonder
- `Go channel` alaniyla kanal degistir
- Sag panelden kullanicilari ve kanallari takip et

## Basit Protokol

Istemci -> Sunucu:

- `HELLO|username`
- `MSG|base64(message)`
- `SWITCH|channelNumber`
- `LIST`
- `BYE`

Sunucu -> Istemci:

- `CONNECTED|currentChannel|totalChannels`
- `MESSAGE|channel|from|epochMillis|base64(message)`
- `SYSTEM|base64(text)`
- `USERLIST|base64(user1@ch,user2@ch,...)`
- `CHANNELS|base64(1:0,2:1,...)`
- `ERROR|code`

## Notlar

- Username kurali: `3-20` karakter, sadece harf/rakam/`_`/`-`
- Ortak kanal (`16`) bir duyuru/lobi gibi calisir.
- `16` disindaki kanallar ozel gorusme icin 2 kisi ile sinirlandirildi.
