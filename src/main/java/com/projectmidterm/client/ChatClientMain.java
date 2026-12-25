package com.projectmidterm.client;

import javax.swing.SwingUtilities;

public class ChatClientMain {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ChatClientUI().setVisible(true));
    }
}
