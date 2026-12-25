package com.projectmidterm.client;

import com.projectmidterm.common.ProtocolUtil;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ChatClient {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private Socket socket;
    private BufferedReader reader;
    private BufferedWriter writer;
    private Thread listenThread;
    private volatile boolean running;
    private volatile int currentChannel = 16;

    public interface Listener {
        void onConnected(int channel, int channelCount);

        void onMessage(String from, int channel, String message, String at);

        void onSystem(String text);

        void onUserList(List<String> users);

        void onChannels(List<String> channels);

        void onError(String error);

        void onDisconnected();
    }

    public void connect(String host, int port, String username, Listener listener) throws IOException {
        socket = new Socket(host, port);
        reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()));
        running = true;

        sendLine("HELLO|" + username);

        listenThread = new Thread(() -> listenLoop(listener), "chat-client-listener");
        listenThread.setDaemon(true);
        listenThread.start();
    }

    public void sendMessage(String message) {
        if (!running || message == null || message.isBlank()) {
            return;
        }
        sendLine("MSG|" + ProtocolUtil.encode(message));
    }

    public void switchChannel(int channel) {
        if (!running) {
            return;
        }
        sendLine("SWITCH|" + channel);
    }

    public void requestLists() {
        if (!running) {
            return;
        }
        sendLine("LIST");
    }

    public void disconnect() {
        running = false;
        sendLine("BYE");
        closeSocket();
    }

    public int getCurrentChannel() {
        return currentChannel;
    }

    private void listenLoop(Listener listener) {
        try {
            String line;
            while (running && (line = reader.readLine()) != null) {
                String[] parts = ProtocolUtil.split(line);
                if (parts.length == 0) {
                    continue;
                }

                switch (parts[0]) {
                    case "CONNECTED" -> {
                        if (parts.length >= 3) {
                            currentChannel = Integer.parseInt(parts[1]);
                            listener.onConnected(currentChannel, Integer.parseInt(parts[2]));
                        }
                    }
                    case "MESSAGE" -> {
                        if (parts.length >= 5) {
                            int channel = Integer.parseInt(parts[1]);
                            String from = parts[2];
                            long epochMillis = Long.parseLong(parts[3]);
                            String text = ProtocolUtil.decode(parts[4]);
                            String at = TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis));
                            listener.onMessage(from, channel, text, at);
                        }
                    }
                    case "SYSTEM" -> {
                        if (parts.length >= 2) {
                            listener.onSystem(ProtocolUtil.decode(parts[1]));
                        }
                    }
                    case "USERLIST" -> {
                        if (parts.length >= 2) {
                            String decoded = ProtocolUtil.decode(parts[1]);
                            List<String> users = decoded.isBlank() ? List.of() : Arrays.asList(decoded.split(","));
                            listener.onUserList(new ArrayList<>(users));
                        }
                    }
                    case "CHANNELS" -> {
                        if (parts.length >= 2) {
                            String decoded = ProtocolUtil.decode(parts[1]);
                            List<String> channels = decoded.isBlank() ? List.of() : Arrays.asList(decoded.split(","));
                            listener.onChannels(new ArrayList<>(channels));
                        }
                    }
                    case "ERROR" -> {
                        if (parts.length >= 2) {
                            listener.onError(parts[1]);
                        }
                    }
                    default -> {
                        // Ignore unknown messages from server.
                    }
                }
            }
        } catch (Exception e) {
            if (running) {
                listener.onError(e.getMessage() == null ? "connection_error" : e.getMessage());
            }
        } finally {
            running = false;
            closeSocket();
            listener.onDisconnected();
        }
    }

    private void sendLine(String line) {
        if (writer == null) {
            return;
        }
        synchronized (writer) {
            try {
                writer.write(line);
                writer.newLine();
                writer.flush();
            } catch (IOException ignored) {
                // Connection may be closed.
            }
        }
    }

    private void closeSocket() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
            // Ignore close errors.
        }
    }
}
