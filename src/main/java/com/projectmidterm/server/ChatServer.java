package com.projectmidterm.server;

import com.projectmidterm.common.ProtocolUtil;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public class ChatServer {
    public static final int CHANNEL_COUNT = 100;
    public static final int COMMON_CHANNEL = 16;

    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9_-]{3,20}$");

    private final int port;
    private final int maxClients;
    private final Map<String, ClientConnection> clientsByUsername = new ConcurrentHashMap<>();
    private final Map<Integer, Set<String>> channelMembers = new ConcurrentHashMap<>();
    private final ExecutorService clientPool = Executors.newCachedThreadPool();
    private final Object stateLock = new Object();

    public ChatServer(int port, int maxClients) {
        this.port = port;
        this.maxClients = maxClients;
        for (int i = 1; i <= CHANNEL_COUNT; i++) {
            channelMembers.put(i, ConcurrentHashMap.newKeySet());
        }
    }

    public void start() {
        System.out.println("Server starts on port " + port + " (max clients: " + maxClients + ")");
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            while (true) {
                Socket socket = serverSocket.accept();
                clientPool.submit(new ClientConnection(socket));
            }
        } catch (IOException e) {
            throw new RuntimeException("Server failed", e);
        }
    }

    private void handleHello(ClientConnection client, String username) {
        synchronized (stateLock) {
            if (!VALID_USERNAME.matcher(username).matches()) {
                client.send("ERROR|invalid_username");
                client.close();
                return;
            }
            if (clientsByUsername.containsKey(username)) {
                client.send("ERROR|username_taken");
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
            clientsByUsername.put(username, client);
            channelMembers.get(COMMON_CHANNEL).add(username);
        }

        client.send("CONNECTED|" + COMMON_CHANNEL + "|" + CHANNEL_COUNT);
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

    private void handleMessage(ClientConnection client, String encodedBody) {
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

        String payload = "MESSAGE|" + client.currentChannel + "|" + client.username + "|" + Instant.now().toEpochMilli() + "|" + ProtocolUtil.encode(body);
        for (ClientConnection connection : clientsByUsername.values()) {
            if (connection.currentChannel == client.currentChannel) {
                connection.send(payload);
            }
        }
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

        private ClientConnection(Socket socket) throws IOException {
            this.socket = socket;
            this.reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            this.writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()));
        }

        private boolean isRegistered() {
            return username != null;
        }

        @Override
        public void run() {
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] parts = ProtocolUtil.split(line);
                    if (parts.length == 0) {
                        continue;
                    }

                    switch (parts[0]) {
                        case "HELLO" -> {
                            if (parts.length < 2) {
                                send("ERROR|invalid_hello");
                                continue;
                            }
                            handleHello(this, parts[1]);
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
                            handleMessage(this, parts[1]);
                        }
                        case "LIST" -> {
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
            } catch (IOException ignored) {
                // Client disconnected.
            } finally {
                disconnect(this);
                close();
            }
        }

        private void send(String line) {
            synchronized (writer) {
                try {
                    writer.write(line);
                    writer.newLine();
                    writer.flush();
                } catch (IOException ignored) {
                    // Connection closed.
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
