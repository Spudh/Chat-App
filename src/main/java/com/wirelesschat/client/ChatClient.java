package com.wirelesschat.client;

import com.wirelesschat.common.ProtocolUtil;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatClient {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final Pattern CHANNEL_SWITCHED = Pattern.compile("^Switched to channel (\\d{1,3})\\.$");

    public record StoredMessage(long id, String sender, String recipient, Integer channel,
                                String at, String body, boolean unread) { }

    private volatile SSLSocket socket;
    private BufferedReader reader;
    private BufferedWriter writer;
    private Thread listenThread;
    private volatile boolean running;
    private boolean cancelled;
    private volatile int currentChannel = 16;

    public interface Listener {
        void onConnected(int channel, int channelCount);

        void onMessage(StoredMessage message);

        void onReadAcknowledged(long id);

        void onHistoryComplete();

        void onSystem(String text);

        void onUserList(List<String> users);

        void onChannels(List<String> channels);

        void onError(String error);

        void onDisconnected();
    }

    public void connect(String host, int port, String username, char[] password, boolean register,
                        SSLContext tls, Listener listener) throws IOException {
        SSLSocket newSocket = (SSLSocket) tls.getSocketFactory().createSocket();
        synchronized (this) {
            if (cancelled || socket != null) {
                newSocket.close();
                throw new SocketException("Connection already closed or started");
            }
            socket = newSocket;
        }
        try {
            newSocket.connect(new InetSocketAddress(host, port), 5000);
            newSocket.setSoTimeout(5000);
            SSLParameters parameters = newSocket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            newSocket.setSSLParameters(parameters);
            newSocket.startHandshake();
            newSocket.setSoTimeout(0);
            synchronized (this) {
                if (cancelled) {
                    throw new SocketException("Connection cancelled");
                }
                reader = new BufferedReader(new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8));
                writer = new BufferedWriter(new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8));
                running = true;
            }
            sendLine((register ? "REGISTER|" : "LOGIN|") + username + "|" + ProtocolUtil.encode(new String(password)));
        } catch (IOException | RuntimeException e) {
            running = false;
            closeSocket();
            throw e;
        }

        listenThread = new Thread(() -> listenLoop(listener), "chat-client-listener");
        listenThread.setDaemon(true);
        listenThread.start();
    }

    public void sendMessage(String message) throws IOException {
        if (!running) {
            throw new IOException("Not connected");
        }
        if (message == null || message.isBlank()) {
            return;
        }
        sendLine("MSG|" + ProtocolUtil.encode(message));
    }

    public void switchChannel(int channel) throws IOException {
        if (!running) {
            throw new IOException("Not connected");
        }
        sendLine("SWITCH|" + channel);
    }

    public void sendDirectMessage(String recipient, String message) throws IOException {
        if (!running) {
            throw new IOException("Not connected");
        }
        sendLine("DM|" + recipient + "|" + ProtocolUtil.encode(message));
    }

    public void markRead(long messageId) throws IOException {
        if (!running) {
            throw new IOException("Not connected");
        }
        sendLine("READ|" + messageId);
    }

    public void requestLists() throws IOException {
        if (!running) {
            throw new IOException("Not connected");
        }
        sendLine("LIST");
    }

    public void disconnect() {
        synchronized (this) {
            cancelled = true;
        }
        running = false;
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
                    case "STORED" -> {
                        if (parts.length == 8) {
                            long id = Long.parseLong(parts[1]);
                            String from = parts[2];
                            String recipient = parts[3].isEmpty() ? null : parts[3];
                            Integer channel = parts[4].isEmpty() ? null : Integer.parseInt(parts[4]);
                            long epochMillis = Long.parseLong(parts[5]);
                            String text = ProtocolUtil.decode(parts[6]);
                            String at = TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis));
                            listener.onMessage(new StoredMessage(id, from, recipient, channel, at, text,
                                    "1".equals(parts[7])));
                        }
                    }
                    case "READACK" -> {
                        if (parts.length == 2) {
                            listener.onReadAcknowledged(Long.parseLong(parts[1]));
                        }
                    }
                    case "HISTORY_END" -> listener.onHistoryComplete();
                    case "SYSTEM" -> {
                        if (parts.length >= 2) {
                            String text = ProtocolUtil.decode(parts[1]);
                            Matcher match = CHANNEL_SWITCHED.matcher(text);
                            if (match.matches()) {
                                currentChannel = Integer.parseInt(match.group(1));
                            }
                            listener.onSystem(text);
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

    private void sendLine(String line) throws IOException {
        if (writer == null) {
            throw new IOException("Connection is not ready");
        }
        synchronized (writer) {
            writer.write(line);
            writer.newLine();
            writer.flush();
        }
    }

    private void closeSocket() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException e) {
            System.err.println("Failed to close client socket: " + e.getMessage());
        }
    }
}
