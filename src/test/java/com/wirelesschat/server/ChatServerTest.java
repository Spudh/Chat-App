package com.wirelesschat.server;

import com.wirelesschat.common.ProtocolUtil;
import com.wirelesschat.client.ChatClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatServerTest {
    private static final String PASSWORD = "test-only-password";
    @TempDir
    static Path tlsDirectory;
    @TempDir
    Path dataDirectory;
    private static TlsTestMaterial tls;
    private ServerSocket listener;
    private ChatStorage storage;
    private ExecutorService executor;
    private Future<?> server;

    @BeforeAll
    static void createTlsMaterial() throws Exception {
        tls = new TlsTestMaterial(tlsDirectory);
    }

    @BeforeEach
    void startServer() throws Exception {
        listener = tls.server.getServerSocketFactory().createServerSocket(0, 50, InetAddress.getLoopbackAddress());
        storage = new ChatStorage(dataDirectory);
        ChatServer chatServer = new ChatServer(listener, 10, storage);
        executor = Executors.newSingleThreadExecutor();
        server = executor.submit(chatServer::start);
    }

    @AfterEach
    void stopServer() throws Exception {
        listener.close();
        try {
            server.get(3, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            storage.close();
        }
    }

    @Test
    void rejectsInvalidAndAlreadyConnectedUsernames() throws Exception {
        try (Peer invalid = new Peer(listener.getLocalPort())) {
            invalid.send("MSG|" + ProtocolUtil.encode("not authenticated"));
            assertEquals("ERROR|register_first", invalid.await("ERROR|"));
            invalid.send("REGISTER|bad name|" + ProtocolUtil.encode(PASSWORD));
            assertEquals("ERROR|invalid_username", invalid.await("ERROR|"));
            invalid.send("REGISTER|alice|" + ProtocolUtil.encode("short"));
            assertEquals("ERROR|invalid_password", invalid.await("ERROR|"));
        }

        try (Peer first = new Peer(listener.getLocalPort());
             Peer duplicate = new Peer(listener.getLocalPort())) {
            first.connect("alice");
            duplicate.send("REGISTER|alice|" + ProtocolUtil.encode(PASSWORD));
            assertEquals("ERROR|username_taken", duplicate.await("ERROR|"));
            first.send("MSG|not base64!");
            assertEquals("ERROR|invalid_payload", first.await("ERROR|"));
        }
    }

    @Test
    void enforcesPrivateChannelCapacityAndDeliversMessages() throws Exception {
        try (Peer first = new Peer(listener.getLocalPort());
             Peer second = new Peer(listener.getLocalPort());
             Peer third = new Peer(listener.getLocalPort())) {
            first.connect("alice");
            second.connect("bob");
            third.connect("carol");
            first.switchTo(1);
            second.switchTo(1);

            third.send("SWITCH|1");
            assertEquals("ERROR|channel_occupied", third.await("ERROR|"));

            first.send("MSG|" + ProtocolUtil.encode("Merhaba!"));
            String[] parts = ProtocolUtil.split(second.await("STORED|"));
            assertEquals("1", parts[4]);
            assertEquals("alice", parts[2]);
            assertEquals("Merhaba!", ProtocolUtil.decode(parts[6]));
        }
    }

    @Test
    void repeatedHelloDoesNotReplaceTheExistingIdentity() throws Exception {
        try (Peer alice = new Peer(listener.getLocalPort());
             Peer observer = new Peer(listener.getLocalPort())) {
            alice.connect("alice");
            observer.connect("observer");
            alice.send("REGISTER|bob|" + ProtocolUtil.encode(PASSWORD));
            assertEquals("ERROR|already_registered", alice.await("ERROR|"));
            try (Peer bob = new Peer(listener.getLocalPort())) {
                bob.connect("bob");
            }
            alice.send("BYE");
            observer.awaitSystem("alice disconnected.");
            try (Peer reconnected = new Peer(listener.getLocalPort())) {
                reconnected.login("alice");
            }
        }
    }

    @Test
    void clientTracksConfirmedChannelSwitch() throws Exception {
        CountDownLatch connected = new CountDownLatch(1);
        CountDownLatch switched = new CountDownLatch(1);
        ChatClient client = new ChatClient();
        try {
            client.connect("127.0.0.1", listener.getLocalPort(), "alice", PASSWORD.toCharArray(), true,
                    tls.client, new ChatClient.Listener() {
                public void onConnected(int channel, int channelCount) { connected.countDown(); }
                public void onMessage(ChatClient.StoredMessage message) { }
                public void onReadAcknowledged(long id) { }
                public void onHistoryComplete() { }
                public void onSystem(String text) {
                    if ("Switched to channel 1.".equals(text)) {
                        switched.countDown();
                    }
                }
                public void onUserList(List<String> users) { }
                public void onChannels(List<String> channels) { }
                public void onError(String error) { }
                public void onDisconnected() { }
            });
            assertTrue(connected.await(3, TimeUnit.SECONDS));
            client.switchChannel(1);
            assertTrue(switched.await(3, TimeUnit.SECONDS));
            assertEquals(1, client.getCurrentChannel());
        } finally {
            client.disconnect();
        }
        assertThrows(IOException.class, () -> client.sendMessage("not sent"));
    }

    @Test
    void deliversOfflineDirectMessagesAndPersistsReadStatus() throws Exception {
        try (Peer alice = new Peer(listener.getLocalPort())) {
            alice.connect("alice");
            try (Peer bob = new Peer(listener.getLocalPort())) {
                bob.connect("bob");
            }

            alice.awaitSystem("bob disconnected.");
            alice.send("DM|bob|" + ProtocolUtil.encode("offline hello"));
            String[] sent = ProtocolUtil.split(alice.await("STORED|"));
            assertEquals("0", sent[7]);

            try (Peer bob = new Peer(listener.getLocalPort())) {
                bob.login("bob");
                String[] received = ProtocolUtil.split(bob.await("STORED|"));
                assertEquals(sent[1], received[1]);
                assertEquals("offline hello", ProtocolUtil.decode(received[6]));
                assertEquals("1", received[7]);
                bob.send("READ|" + received[1]);
                assertEquals("READACK|" + received[1], bob.await("READACK|"));
            }
            alice.awaitSystem("bob disconnected.");
            try (Peer bob = new Peer(listener.getLocalPort())) {
                bob.login("bob");
                assertEquals("0", ProtocolUtil.split(bob.await("STORED|"))[7]);
            }
        }
    }

    @Test
    void offlineMessagesSurviveServerRestart() throws Exception {
        try (Peer alice = new Peer(listener.getLocalPort())) {
            alice.connect("alice");
            try (Peer bob = new Peer(listener.getLocalPort())) {
                bob.connect("bob");
            }
            alice.awaitSystem("bob disconnected.");
            alice.send("DM|bob|" + ProtocolUtil.encode("persist across restart"));
            alice.await("STORED|");
        }
        stopServer();
        startServer();
        try (Peer bob = new Peer(listener.getLocalPort())) {
            bob.login("bob");
            String[] received = ProtocolUtil.split(bob.await("STORED|"));
            assertEquals("persist across restart", ProtocolUtil.decode(received[6]));
            assertEquals("1", received[7]);
        }
    }

    @Test
    void rejectsUntrustedCertificatesAndIncorrectPasswords() throws Exception {
        try (SSLSocket untrusted = (SSLSocket) SSLContext.getDefault().getSocketFactory()
                .createSocket("127.0.0.1", listener.getLocalPort())) {
            untrusted.setSoTimeout(3000);
            assertThrows(SSLHandshakeException.class, untrusted::startHandshake);
        }
        try (Socket transport = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
             SSLSocket wrongHost = (SSLSocket) tls.client.getSocketFactory()
                     .createSocket(transport, "wrong.example", listener.getLocalPort(), true)) {
            SSLParameters parameters = wrongHost.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            wrongHost.setSSLParameters(parameters);
            wrongHost.setSoTimeout(3000);
            assertThrows(SSLHandshakeException.class, wrongHost::startHandshake);
        }
        try (Peer alice = new Peer(listener.getLocalPort())) {
            alice.connect("alice");
        }

        try (Peer other = new Peer(listener.getLocalPort())) {
            other.send("LOGIN|alice|" + ProtocolUtil.encode("incorrect password"));
            assertEquals("ERROR|invalid_credentials", other.await("ERROR|"));
        }
    }

    @Test
    void channelHistoryCannotBeReadByLaterMembers() throws Exception {
        try (Peer alice = new Peer(listener.getLocalPort());
             Peer bob = new Peer(listener.getLocalPort());
             Peer carol = new Peer(listener.getLocalPort())) {
            alice.connect("alice");
            bob.connect("bob");
            carol.connect("carol");
            alice.switchTo(1);
            bob.switchTo(1);
            alice.send("MSG|" + ProtocolUtil.encode("private channel message"));
            String[] sent = ProtocolUtil.split(alice.await("STORED|"));
            bob.await("STORED|");
            alice.switchTo(16);
            carol.switchTo(1);
            carol.send("READ|" + sent[1]);
            assertEquals("ERROR|message_not_found", carol.await("ERROR|"));
            assertTrue(storage.historyPage("carol", System.currentTimeMillis(), 0, Long.MAX_VALUE).isEmpty());
        }
    }

    private static final class Peer implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader reader;
        private final BufferedWriter writer;

        private Peer(int port) throws IOException {
            SSLSocket tlsSocket = (SSLSocket) tls.client.getSocketFactory().createSocket("127.0.0.1", port);
            SSLParameters parameters = tlsSocket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tlsSocket.setSSLParameters(parameters);
            tlsSocket.startHandshake();
            socket = tlsSocket;
            socket.setSoTimeout(3000);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        private void send(String line) throws IOException {
            writer.write(line);
            writer.newLine();
            writer.flush();
        }

        private String await(String prefix) throws IOException {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(prefix)) {
                    return line;
                }
            }
            throw new IOException("Connection closed before receiving " + prefix);
        }

        private void connect(String username) throws IOException {
            send("REGISTER|" + username + "|" + ProtocolUtil.encode(PASSWORD));
            assertEquals("CONNECTED|16|100", await("CONNECTED|"));
        }

        private void login(String username) throws IOException {
            send("LOGIN|" + username + "|" + ProtocolUtil.encode(PASSWORD));
            assertEquals("CONNECTED|16|100", await("CONNECTED|"));
        }

        private void switchTo(int channel) throws IOException {
            send("SWITCH|" + channel);
            awaitSystem("Switched to channel " + channel + ".");
        }

        private void awaitSystem(String expected) throws IOException {
            String line;
            do {
                line = await("SYSTEM|");
            } while (!ProtocolUtil.decode(ProtocolUtil.split(line)[1]).equals(expected));
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
