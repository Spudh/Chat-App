package com.projectmidterm.client;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

public class ChatClientUI extends JFrame {
    private final JTextField hostField = new JTextField("127.0.0.1", 12);
    private final JTextField portField = new JTextField("5000", 5);
    private final JTextField usernameField = new JTextField("user1", 10);
    private final JButton connectButton = new JButton("Connect");
    private final JButton disconnectButton = new JButton("Disconnect");

    private final JTextArea chatArea = new JTextArea();
    private final JTextField messageField = new JTextField();
    private final JButton sendButton = new JButton("Send");

    private final JSpinner channelSpinner = new JSpinner(new SpinnerNumberModel(16, 1, 100, 1));
    private final JButton switchButton = new JButton("Switch");
    private final JLabel channelLabel = new JLabel("Current: 16");

    private final DefaultListModel<String> usersModel = new DefaultListModel<>();
    private final JList<String> usersList = new JList<>(usersModel);

    private final DefaultListModel<String> channelsModel = new DefaultListModel<>();
    private final JList<String> channelsList = new JList<>(channelsModel);

    private ChatClient client;

    public ChatClientUI() {
        super("Wireless Channel Chat");
        buildUi();
        bindActions();
        setDisconnectedState();
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(960, 600));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.setBorder(BorderFactory.createTitledBorder("Connection"));
        top.add(new JLabel("Host:"));
        top.add(hostField);
        top.add(new JLabel("Port:"));
        top.add(portField);
        top.add(new JLabel("Username:"));
        top.add(usernameField);
        top.add(connectButton);
        top.add(disconnectButton);

        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);

        JScrollPane chatScroll = new JScrollPane(chatArea);
        chatScroll.setBorder(BorderFactory.createTitledBorder("Messages"));

        JPanel side = new JPanel(new GridLayout(2, 1, 8, 8));
        JScrollPane usersScroll = new JScrollPane(usersList);
        usersScroll.setBorder(BorderFactory.createTitledBorder("Users @ channel"));
        JScrollPane channelsScroll = new JScrollPane(channelsList);
        channelsScroll.setBorder(BorderFactory.createTitledBorder("Channel occupancy"));
        side.add(usersScroll);
        side.add(channelsScroll);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, chatScroll, side);
        splitPane.setResizeWeight(0.72);

        JPanel bottom = new JPanel(new BorderLayout(8, 8));
        bottom.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel channelPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        channelPanel.add(new JLabel("Go channel:"));
        channelPanel.add(channelSpinner);
        channelPanel.add(switchButton);
        channelPanel.add(channelLabel);

        JPanel messagePanel = new JPanel(new BorderLayout(8, 8));
        messagePanel.add(messageField, BorderLayout.CENTER);
        messagePanel.add(sendButton, BorderLayout.EAST);

        bottom.add(channelPanel, BorderLayout.NORTH);
        bottom.add(messagePanel, BorderLayout.CENTER);

        setLayout(new BorderLayout(8, 8));
        add(top, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (client != null) {
                    client.disconnect();
                }
            }
        });
    }

    private void bindActions() {
        connectButton.addActionListener(e -> connect());
        disconnectButton.addActionListener(e -> disconnect());
        sendButton.addActionListener(e -> sendMessage());
        messageField.addActionListener(e -> sendMessage());
        switchButton.addActionListener(e -> switchChannel());
    }

    private void connect() {
        if (client != null) {
            return;
        }

        String host = hostField.getText().trim();
        String username = usernameField.getText().trim();
        int port;

        try {
            port = Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Port must be a number.", "Input Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        client = new ChatClient();
        try {
            client.connect(host, port, username, new UiListener());
            appendSystem("Connecting to " + host + ":" + port + "...");
            setConnectedState();
        } catch (Exception ex) {
            client = null;
            JOptionPane.showMessageDialog(this, "Connection failed: " + ex.getMessage(), "Connection Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void disconnect() {
        if (client != null) {
            client.disconnect();
            client = null;
        }
        setDisconnectedState();
        appendSystem("Disconnected.");
    }

    private void sendMessage() {
        if (client == null) {
            return;
        }
        String text = messageField.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        client.sendMessage(text);
        messageField.setText("");
    }

    private void switchChannel() {
        if (client == null) {
            return;
        }
        int channel = (int) channelSpinner.getValue();
        client.switchChannel(channel);
    }

    private void setConnectedState() {
        hostField.setEnabled(false);
        portField.setEnabled(false);
        usernameField.setEnabled(false);
        connectButton.setEnabled(false);
        disconnectButton.setEnabled(true);
        messageField.setEnabled(true);
        sendButton.setEnabled(true);
        switchButton.setEnabled(true);
        channelSpinner.setEnabled(true);
    }

    private void setDisconnectedState() {
        hostField.setEnabled(true);
        portField.setEnabled(true);
        usernameField.setEnabled(true);
        connectButton.setEnabled(true);
        disconnectButton.setEnabled(false);
        messageField.setEnabled(false);
        sendButton.setEnabled(false);
        switchButton.setEnabled(false);
        channelSpinner.setEnabled(false);
    }

    private void appendChat(String line) {
        chatArea.append(line + System.lineSeparator());
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    private void appendSystem(String text) {
        appendChat("[SYSTEM] " + text);
    }

    private final class UiListener implements ChatClient.Listener {
        @Override
        public void onConnected(int channel, int channelCount) {
            SwingUtilities.invokeLater(() -> {
                channelLabel.setText("Current: " + channel);
                channelSpinner.setValue(channel);
                appendSystem("Connected. Channel=" + channel + " / Total channels=" + channelCount);
                if (client != null) {
                    client.requestLists();
                }
            });
        }

        @Override
        public void onMessage(String from, int channel, String message, String at) {
            SwingUtilities.invokeLater(() -> appendChat("[" + at + "] [" + channel + "] " + from + ": " + message));
        }

        @Override
        public void onSystem(String text) {
            SwingUtilities.invokeLater(() -> {
                appendSystem(text);
                if (text.startsWith("Switched to channel ")) {
                    try {
                        String number = text.replace("Switched to channel ", "").replace(".", "").trim();
                        int ch = Integer.parseInt(number);
                        channelLabel.setText("Current: " + ch);
                        channelSpinner.setValue(ch);
                    } catch (NumberFormatException ignored) {
                        // Ignore malformed server text.
                    }
                }
            });
        }

        @Override
        public void onUserList(List<String> users) {
            SwingUtilities.invokeLater(() -> {
                usersModel.clear();
                for (String user : users) {
                    usersModel.addElement(user);
                }
            });
        }

        @Override
        public void onChannels(List<String> channels) {
            SwingUtilities.invokeLater(() -> {
                channelsModel.clear();
                for (String channel : channels) {
                    channelsModel.addElement(channel);
                }
            });
        }

        @Override
        public void onError(String error) {
            SwingUtilities.invokeLater(() -> {
                appendSystem("Error: " + error);
                if ("server_full".equals(error) || "username_taken".equals(error) || "invalid_username".equals(error)) {
                    disconnect();
                }
            });
        }

        @Override
        public void onDisconnected() {
            SwingUtilities.invokeLater(() -> {
                if (client != null) {
                    client = null;
                }
                setDisconnectedState();
                appendSystem("Connection closed.");
            });
        }
    }
}
