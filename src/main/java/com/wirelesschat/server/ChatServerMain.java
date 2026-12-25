package com.wirelesschat.server;

import com.wirelesschat.common.TlsConfiguration;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.util.Arrays;

public class ChatServerMain {
    public static void main(String[] args) throws IOException, GeneralSecurityException, SQLException {
        int port = 5000;
        int maxClients = 100;

        if (args.length >= 1) {
            port = Integer.parseInt(args[0]);
        }
        if (args.length >= 2) {
            maxClients = Integer.parseInt(args[1]);
        }

        if (port < 1 || port > 65535 || maxClients < 1 || maxClients > 10000) {
            throw new IllegalArgumentException("Port must be 1-65535 and max clients must be 1-10000");
        }

        Path keyStore = Path.of(requiredEnvironment("CHAT_KEYSTORE"));
        char[] password = requiredEnvironment("CHAT_KEYSTORE_PASSWORD").toCharArray();
        SSLContext context;
        try {
            context = TlsConfiguration.server(keyStore, password);
        } finally {
            Arrays.fill(password, '\0');
        }
        String dataDirectory = System.getenv("CHAT_DATA_DIR");
        Path dataPath = Path.of(dataDirectory == null || dataDirectory.isBlank() ? "data" : dataDirectory);
        try (ChatStorage storage = new ChatStorage(dataPath);
             SSLServerSocket socket = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(port)) {
            new ChatServer(socket, maxClients, storage).start();
        }
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " before starting the server");
        }
        return value;
    }
}
