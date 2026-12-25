# Wireless Channel Chat

| English | [Türkçe](README.tr.md) |
|---|---|

A Java desktop chat application with a Swing client and a multi-client server.

## Features

- Account registration and password login over TLS with server certificate verification
- 100 channels, with a shared lobby on channel `16` and a two-person limit on other channels
- Direct messages, including messages sent while the recipient is offline
- Per-user message history, unread counts, manual read acknowledgements, and 30-day retention
- Connection status, automatic reconnection, light/dark themes, and live user and channel lists
- Maven Wrapper and automated protocol, storage, and server integration tests

## Requirements

- JDK 17 or later, including `java` and `keytool`
- Internet access on the first build to download Maven and dependencies
- Windows PowerShell for the examples and launcher below
- An administrator-provided PKCS12 server keystore and a client PKCS12 truststore

**Breaking change:** this version requires TLS and accounts. Earlier plaintext clients cannot connect.

## TLS setup

The server administrator must provide a PKCS12 keystore with its private key and certificate. Each client needs a separate PKCS12 truststore containing the trusted certificate or CA. The host entered in the client must match the certificate's subject alternative name. Distribute the certificate and verify its fingerprint over a trusted channel; **never distribute the private keystore or its password to clients**.

### Local demonstration certificate

The following example creates a self-signed certificate for `localhost` and `127.0.0.1`. It is for local testing, not a substitute for certificate management on a shared network. Run it from the project folder in PowerShell:

```powershell
$env:CHAT_KEYSTORE = Join-Path (Get-Location) 'server.p12'
$env:CHAT_TRUSTSTORE = Join-Path (Get-Location) 'trust.p12'
$securePassword = Read-Host 'Local keystore password' -AsSecureString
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

Use a password of at least six characters for the keystore. Keep its file and password private. For a real deployment, use a certificate for the server's actual hostname and independently verify the certificate before trusting it. A different client machine needs only the public certificate imported into its own truststore.

Set these process environment variables before launching:

| Process | Variable | Purpose |
|---|---|---|
| Server | `CHAT_KEYSTORE` | PKCS12 keystore path |
| Server | `CHAT_KEYSTORE_PASSWORD` | Keystore and private-key password |
| Server | `CHAT_DATA_DIR` | Optional database directory; defaults to `data` under the working directory |
| Client | `CHAT_TRUSTSTORE` | PKCS12 truststore path |
| Client | `CHAT_TRUSTSTORE_PASSWORD` | Truststore password |

Protect these files, environment variables, and database backups with operating-system permissions. Passwords and certificate files are not included in the repository. Set the client variables separately in each client environment; clients do not need the server keystore variables.

## Run

### Windows launcher

After setting all four TLS variables in the **same PowerShell session**, run:

```powershell
.\start_chat.bat -ClientCount 2 -Port 5000 -MaxClients 100
```

The launcher builds the project, starts a server terminal, waits for its port, and opens the requested client windows. Double-clicking the batch file works only if the variables are already available to the process launched by Explorer.

### Manual terminal launch

From the project folder, build and generate the runtime classpath:

```powershell
.\mvnw.cmd -DskipTests package dependency:build-classpath "-Dmdep.outputFile=target\classpath.txt" "-DincludeScope=runtime"
```

In a terminal with the server TLS variables set, start the server:

```powershell
$classpath = "target\classes;" + (Get-Content -Raw target\classpath.txt).Trim()
java -cp $classpath com.wirelesschat.server.ChatServerMain 5000 100
```

In another terminal with the client truststore variables set, start a client:

```powershell
$classpath = "target\classes;" + (Get-Content -Raw target\classpath.txt).Trim()
java -cp $classpath com.wirelesschat.client.ChatClientMain
```

Start additional clients in separate terminals. For the local certificate above, use `localhost` and port `5000`.

### Try the app

1. In each client, choose a distinct username and password, select **Create account**, and click **Connect**. On later visits, leave **Create account** unchecked to log in.
2. Send a channel message or enter another account's username in **Private to** for a direct message. Offline recipients receive it on their next login.
3. Use **Mark read** to acknowledge unread messages, **Go channel** to switch channels, and **Dark theme** to change the appearance.
4. Leave **Auto reconnect** selected to retry after an unexpected disconnect. Select **Disconnect** to stop retrying.

Usernames are 3–20 ASCII letters, digits, `_`, or `-`; new account passwords must be 12–128 characters. There is no password reset or account recovery mechanism yet.

### Tests

```powershell
.\mvnw.cmd test
```

Tests create temporary certificates, truststores, accounts, and databases; they do not use the running server's data.

## Architecture

```mermaid
flowchart LR
    UI["Swing client"] --> Client["Client networking"]
    Client <-->|"TLS + line protocol"| Server["Chat server"]
    Other["Other clients"] <-->|"TLS + line protocol"| Server
    Server --> State["Online users and channel occupancy"]
    Server --> Database["H2 accounts and message history"]
```

Passwords are stored as salted PBKDF2-HMAC-SHA256 hashes. The server stores messages and can read them: TLS is **transport encryption**, not end-to-end encryption, and the H2 database is not encrypted at rest. Restrict access to the data directory and backups.

Messages are visible in history only to their sender and recipients present when a channel message was sent, or to the sender and recipient of a direct message. A later member of a two-person channel cannot read earlier messages. Channel capacity is **not** an invitation or access-control system: anyone with an account may join an available channel. Data older than 30 days is excluded from history and deleted on startup and by hourly cleanup; backups and database free space may retain copies.

## Protocol overview

All commands use UTF-8 over TLS. Text payloads and passwords are Base64-encoded for framing; Base64 is not encryption.

Client to server: `REGISTER|username|base64(password)`, `LOGIN|username|base64(password)`, `MSG|base64(text)`, `DM|recipient|base64(text)`, `SWITCH|channel`, `READ|messageId`, `LIST`, `BYE`.

Server to client: `CONNECTED|channel|channelCount`, `STORED|id|sender|recipient|channel|epochMillis|base64(text)|unread`, `HISTORY_END`, `READACK|messageId`, `SYSTEM|base64(text)`, `USERLIST|base64(users)`, `CHANNELS|base64(channels)`, `ERROR|code`. The recipient field is empty for channel messages; the channel field is empty for direct messages.

This is an educational application, not an independently audited security product. It has no password reset, account deletion, server-side global login rate limiting, or end-to-end encryption.
