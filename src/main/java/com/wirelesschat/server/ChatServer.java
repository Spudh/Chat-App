package com.wirelesschat.server;

import com.wirelesschat.common.ProtocolUtil;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public class ChatServer {
    public static final int CHANNEL_COUNT = 100;
    public static final int COMMON_CHANNEL = 16;

    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9_-]{3,20}$");

    private final int port;
    private final int maxClients;
    private final ServerSocket listeningSocket;
    private final ChatStorage storage;
    private final Map<String, ClientConnection> clientsByUsername = new ConcurrentHashMap<>();
    private final Map<Integer, Set<String>> channelMembers = new ConcurrentHashMap<>();
    private final ExecutorService clientPool = Executors.newCachedThreadPool();
    private final ScheduledExecutorService retentionWorker = Executors.newSingleThreadScheduledExecutor();
    private final Semaphore connectionSlots;
    private final Object stateLock = new Object();

    ChatServer(ServerSocket listeningSocket, int maxClients, ChatStorage storage) {
        this.port = listeningSocket.getLocalPort();
        this.maxClients = maxClients;
        this.listeningSocket = listeningSocket;
        this.storage = storage;
        this.connectionSlots = new Semaphore(maxClients + 10);
        for (int i = 1; i <= CHANNEL_COUNT; i++) {
            channelMembers.put(i, ConcurrentHashMap.newKeySet());
        }
    }

    public void start() {
        System.out.println("Server starts on port " + port + " (max clients: " + maxClients + ")");
        retentionWorker.scheduleAtFixedRate(() -> {
            try {
                storage.prune(System.currentTimeMillis());
            } catch (SQLException e) {
                System.err.println("Message retention cleanup failed: " + e.getMessage());
            }
        }, 1, 1, TimeUnit.HOURS);
        try (ServerSocket serverSocket = listeningSocket) {
            while (true) {
                Socket socket;
                try {
                    socket = serverSocket.accept();
                } catch (SocketException e) {
                    if (serverSocket.isClosed()) {
                        break;
                    }
                    throw e;
                }
                if (!connectionSlots.tryAcquire()) {
                    socket.close();
                    continue;
                }
                try {
                    socket.setSoTimeout(15_000);
                    clientPool.submit(new ClientConnection(socket));
                } catch (IOException | RuntimeException e) {
                    connectionSlots.release();
                    socket.close();
                    System.err.println("Could not accept client: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Server failed", e);
        } finally {
            retentionWorker.shutdownNow();
            clientPool.shutdown();
        }
    }

    private void handleAuth(ClientConnection client, String username, String encodedPassword, boolean register)
            throws SQLException, GeneralSecurityException, IOException {
        if (client.isRegistered()) {
            client.send("ERROR|already_registered");
            return;
        }
        if (!VALID_USERNAME.matcher(username).matches()) {
            client.send("ERROR|invalid_username");
            return;
        }
        char[] password;
        try {
            password = ProtocolUtil.decode(encodedPassword).toCharArray();
        } catch (IllegalArgumentException e) {
            client.send("ERROR|invalid_payload");
            return;
        }
        boolean accepted;
        try {
            if (password.length > 128 || (register && password.length < 12)) {
                client.send("ERROR|invalid_password");
                return;
            }
            accepted = register ? storage.register(username, password) : storage.authenticate(username, password);
        } finally {
            Arrays.fill(password, '\0');
        }
        if (!accepted) {
            client.send(register ? "ERROR|username_taken" : "ERROR|invalid_credentials");
            if (++client.authAttempts >= 5) {
                client.close();
            }
            return;
        }
        synchronized (stateLock) {
            if (clientsByUsername.containsKey(username)) {
                client.send("ERROR|already_online");
                client.close();
                return;
            }
            if (clientsByUsername.size() >= maxClients) {
                client.send("ERROR|server_full");
                client.close();
                return;
            }

            client.username = username;
            client.currentChannel = COMMON_CHANNEL;
            if (!client.send("CONNECTED|" + COMMON_CHANNEL + "|" + CHANNEL_COUNT)) {
                return;
            }
            clientsByUsername.put(username, client);
            channelMembers.get(COMMON_CHANNEL).add(username);
        }

        client.socket.setSoTimeout(0);
        long historyTime = System.currentTimeMillis();
        long lastId = storage.latestMessageId(username, historyTime);
        long afterId = 0;
        List<ChatStorage.Message> page;
        do {
            page = storage.historyPage(username, historyTime, afterId, lastId);
            for (ChatStorage.Message message : page) {
                if (!client.send(messageLine(message, message.unread()))) {
                    return;
                }
                afterId = message.id();
            }
        } while (page.size() == 200);
        if (!client.send("HISTORY_END")) {
            return;
        }
        broadcastSystemToChannel(COMMON_CHANNEL, username + " joined channel " + COMMON_CHANNEL + ".");
        broadcastUserList();
        broadcastChannelSnapshot();
    }

    private void handleSwitch(ClientConnection client, int targetChannel) {
        if (!client.isRegistered()) {
            client.send("ERROR|register_first");
            return;
        }
        if (targetChannel < 1 || targetChannel > CHANNEL_COUNT) {
            client.send("ERROR|invalid_channel");
            return;
        }

        synchronized (stateLock) {
            int oldChannel = client.currentChannel;
            if (oldChannel == targetChannel) {
                client.send("SYSTEM|" + ProtocolUtil.encode("You are already on channel " + targetChannel + "."));
                return;
            }

            if (targetChannel != COMMON_CHANNEL) {
                int occupied = channelMembers.get(targetChannel).size();
                if (occupied >= 2) {
                    for (ClientConnection connection : clientsByUsername.values()) {
                        if (connection.currentChannel == targetChannel) {
                            connection.send("SYSTEM|" + ProtocolUtil.encode("Alert: " + client.username + " attempted to join occupied private channel " + targetChannel + "."));
                        }
                    }
                    client.send("ERROR|channel_occupied");
                    return;
                }
            }

            channelMembers.get(oldChannel).remove(client.username);
            channelMembers.get(targetChannel).add(client.username);
            client.currentChannel = targetChannel;
        }

        client.send("SYSTEM|" + ProtocolUtil.encode("Switched to channel " + targetChannel + "."));
        broadcastSystemToChannel(COMMON_CHANNEL, client.username + " changed channel to " + targetChannel + ".");
        broadcastUserList();
        broadcastChannelSnapshot();
    }

    private void handleMessage(ClientConnection client, String encodedBody, String recipient) throws SQLException {
        if (!client.isRegistered()) {
            client.send("ERROR|register_first");
            return;
        }

        String body;
        try {
            body = ProtocolUtil.decode(encodedBody);
        } catch (IllegalArgumentException e) {
            client.send("ERROR|invalid_payload");
            return;
        }

        if (body.isBlank()) {
            return;
        }
        if (body.length() > 4096) {
            client.send("ERROR|message_too_long");
            return;
        }
        Set<String> recipients;
        Integer channel;
        if (recipient != null) {
            if (!VALID_USERNAME.matcher(recipient).matches() || recipient.equals(client.username)
                    || !storage.accountExists(recipient)) {
                client.send("ERROR|invalid_recipient");
                return;
            }
            recipients = Set.of(client.username, recipient);
            channel = null;
        } else {
            channel = client.currentChannel;
            synchronized (stateLock) {
                recipients = new HashSet<>(channelMembers.get(channel));
            }
        }
        ChatStorage.Message message = storage.saveMessage(client.username, recipient, channel, body,
                recipients, Instant.now().toEpochMilli());
        for (String username : recipients) {
            ClientConnection connection = clientsByUsername.get(username);
            if (connection != null) {
                connection.send(messageLine(message, !message.sender().equals(username)));
            }
        }
    }

    private String messageLine(ChatStorage.Message message, boolean unread) {
        return "STORED|" + message.id() + "|" + message.sender() + "|"
                + (message.recipient() == null ? "" : message.recipient()) + "|"
                + (message.channel() == null ? "" : message.channel()) + "|"
                + message.timestamp() + "|" + ProtocolUtil.encode(message.body()) + "|"
                + (unread ? "1" : "0");
    }

    private void disconnect(ClientConnection client) {
        if (!client.isRegistered()) {
            return;
        }

        boolean removed;
        synchronized (stateLock) {
            removed = clientsByUsername.remove(client.username, client);
            if (removed) {
                channelMembers.get(client.currentChannel).remove(client.username);
            }
        }

        if (removed) {
            broadcastSystemToChannel(COMMON_CHANNEL, client.username + " disconnected.");
            broadcastUserList();
            broadcastChannelSnapshot();
        }
    }

    private void broadcastSystemToChannel(int channel, String text) {
        String line = "SYSTEM|" + ProtocolUtil.encode(text);
        for (ClientConnection connection : clientsByUsername.values()) {
            if (connection.currentChannel == channel) {
                connection.send(line);
            }
        }
    }

    private void broadcastUserList() {
        List<String> users = new ArrayList<>();
        for (ClientConnection client : clientsByUsername.values()) {
            users.add(client.username + "@" + client.currentChannel);
        }
        users.sort(Comparator.naturalOrder());
        String line = "USERLIST|" + ProtocolUtil.encode(String.join(",", users));
        for (ClientConnection client : clientsByUsername.values()) {
            client.send(line);
        }
    }

    private void broadcastChannelSnapshot() {
        List<String> channels = new ArrayList<>();
        for (int i = 1; i <= CHANNEL_COUNT; i++) {
            channels.add(i + ":" + channelMembers.get(i).size());
        }
        String line = "CHANNELS|" + ProtocolUtil.encode(String.join(",", channels));
        for (ClientConnection client : clientsByUsername.values()) {
            client.send(line);
        }
    }

    private final class ClientConnection implements Runnable {
        private final Socket socket;
        private final BufferedReader reader;
        private final BufferedWriter writer;

        private volatile String username;
        private volatile int currentChannel = COMMON_CHANNEL;
        private int authAttempts;

        private ClientConnection(Socket socket) throws IOException {
            this.socket = socket;
            this.reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            this.writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        private boolean isRegistered() {
            return username != null;
        }

        @Override
        public void run() {
            try {
                String line;
                while ((line = readLine()) != null) {
                    String[] parts = ProtocolUtil.split(line);
                    if (parts.length == 0) {
                        continue;
                    }

                    switch (parts[0]) {
                        case "LOGIN", "REGISTER" -> {
                            if (parts.length != 3) {
                                send("ERROR|invalid_hello");
                                continue;
                            }
                            handleAuth(this, parts[1], parts[2], "REGISTER".equals(parts[0]));
                        }
                        case "SWITCH" -> {
                            if (parts.length < 2) {
                                send("ERROR|invalid_switch");
                                continue;
                            }
                            try {
                                handleSwitch(this, Integer.parseInt(parts[1]));
                            } catch (NumberFormatException e) {
                                send("ERROR|invalid_channel");
                            }
                        }
                        case "MSG" -> {
                            if (parts.length < 2) {
                                send("ERROR|invalid_message");
                                continue;
                            }
                            handleMessage(this, parts[1], null);
                        }
                        case "DM" -> {
                            if (parts.length != 3) {
                                send("ERROR|invalid_message");
                                continue;
                            }
                            handleMessage(this, parts[2], parts[1]);
                        }
                        case "READ" -> {
                            if (!isRegistered()) {
                                send("ERROR|register_first");
                                continue;
                            }
                            if (parts.length != 2) {
                                send("ERROR|invalid_message");
                                continue;
                            }
                            try {
                                long id = Long.parseLong(parts[1]);
                                if (storage.markRead(username, id)) {
                                    send("READACK|" + id);
                                } else {
                                    send("ERROR|message_not_found");
                                }
                            } catch (NumberFormatException e) {
                                send("ERROR|invalid_message");
                            }
                        }
                        case "LIST" -> {
                            if (!isRegistered()) {
                                send("ERROR|register_first");
                                continue;
                            }
                            broadcastUserList();
                            broadcastChannelSnapshot();
                        }
                        case "BYE" -> {
                            close();
                            return;
                        }
                        default -> send("ERROR|unknown_command");
                    }
                }
            } catch (SQLException | GeneralSecurityException e) {
                System.err.println("Client operation failed: " + e.getMessage());
                send("ERROR|server_error");
            } catch (IOException e) {
                if (!socket.isClosed()) {
                    System.err.println("Client connection ended: " + e.getMessage());
                }
            } finally {
                disconnect(this);
                close();
                connectionSlots.release();
            }
        }

        private String readLine() throws IOException {
            StringBuilder line = new StringBuilder();
            int character;
            while ((character = reader.read()) != -1) {
                if (character == '\n') {
                    return line.toString();
                }
                if (character != '\r') {
                    if (line.length() >= 32768) {
                        throw new IOException("Protocol line is too long");
                    }
                    line.append((char) character);
                }
            }
            return line.length() == 0 ? null : line.toString();
        }

        private boolean send(String line) {
            synchronized (writer) {
                try {
                    writer.write(line);
                    writer.newLine();
                    writer.flush();
                    return true;
                } catch (IOException e) {
                    close();
                    return false;
                }
            }
        }

        private void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Ignore close errors.
            }
        }
    }
}
