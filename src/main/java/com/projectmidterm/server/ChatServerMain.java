package com.projectmidterm.server;

public class ChatServerMain {
    public static void main(String[] args) {
        int port = 5000;
        int maxClients = 100;

        if (args.length >= 1) {
            port = Integer.parseInt(args[0]);
        }
        if (args.length >= 2) {
            maxClients = Integer.parseInt(args[1]);
        }

        ChatServer server = new ChatServer(port, maxClients);
        server.start();
    }
}
