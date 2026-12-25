package com.wirelesschat.client;

import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.SwingUtilities;

public class ChatClientMain {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            if (!FlatLightLaf.setup()) {
                throw new IllegalStateException("Could not initialize the application theme");
            }
            new ChatClientUI().setVisible(true);
        });
    }
}
