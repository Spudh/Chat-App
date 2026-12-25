# Wireless Channel Chat

| English | [Türkçe](README.tr.md) |
|---|---|

A Java desktop chat application with a Swing client and a multi-client server. Users join a shared lobby and can switch between channels.

## Features

- Swing desktop client
- 100 channels; users connect to the shared lobby on channel `16`
- Live channel occupancy and `username@channel` user lists
- Server-configurable client limit (default: `100`)
- Private channels support up to two users each
- Simple line-based client/server protocol

## Requirements

- Java 17 or later
- Windows PowerShell for the one-click launcher

## Run

### Windows

Double-click `start_chat.bat` to compile the application, start the server, and open two client windows. You can also configure the number of clients, port, and server limit:

```powershell
.\start_chat.bat -ClientCount 3 -Port 5000 -MaxClients 100
```

In the client, enter the host, port, and username, then select **Connect**. Use the message box to chat and **Go channel** to switch channels.

### Manual terminal launch

Open PowerShell in the project folder. Compile the Java source files:

```powershell
New-Item -ItemType Directory -Force out | Out-Null
$javaFiles = Get-ChildItem -Path src\main\java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac -d out $javaFiles
if ($LASTEXITCODE -ne 0) { throw "Compilation failed." }
```

In the same terminal, start the server. The optional arguments are the port and maximum number of clients:

```powershell
java -cp out com.wirelesschat.server.ChatServerMain 5000 100
```

Open a second PowerShell window in the project folder and start a client:

```powershell
java -cp out com.wirelesschat.client.ChatClientMain
```

Run the client command again in another terminal to open more clients. Connect to `localhost` on port `5000` when prompted. Keep the server terminal open while chatting.

## Project structure

- `server` — server startup and channel management
- `client` — desktop client startup, Swing interface, and networking
- `common` — protocol helpers

## Protocol overview

Client to server:

- `HELLO|username`
- `MSG|base64(message)`
- `SWITCH|channelNumber`
- `LIST`
- `BYE`

Server to client:

- `CONNECTED|currentChannel|totalChannels`
- `MESSAGE|channel|from|epochMillis|base64(message)`
- `SYSTEM|base64(text)`
- `USERLIST|base64(user1@channel,user2@channel,...)`
- `CHANNELS|base64(1:occupancy,2:occupancy,...)`
- `ERROR|code`

## Current rules and limitations

- Usernames must be 3–20 characters and contain only letters, digits, `_`, or `-`.
- Channel `16` is the shared lobby. Other channels are limited to two users.
- Messages are not persisted; chat history is lost when clients disconnect or the server stops.
- The current protocol does not provide transport encryption or user authentication.

## Ideas for future improvements

- Add private messages and a message history, with user-controlled storage and retention.
- Add reconnection handling and clearer connection status in the client.
- Add automated tests for channel capacity, username validation, and protocol handling.
- Add authenticated accounts and encrypted connections before using the app beyond a trusted local network.

These are suggestions, not features currently included in the application.
