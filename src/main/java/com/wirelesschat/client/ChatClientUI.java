package com.wirelesschat.client;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.wirelesschat.common.TlsConfiguration;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ChatClientUI extends JFrame {
    private final JTextField hostField = new JTextField("localhost", 12);
    private final JTextField portField = new JTextField("5000", 5);
    private final JTextField usernameField = new JTextField("user1", 10);
    private final JPasswordField passwordField = new JPasswordField(12);
    private final JCheckBox registerBox = new JCheckBox("Create account");
    private final JCheckBox reconnectBox = new JCheckBox("Auto reconnect", true);
    private final JToggleButton themeButton = new JToggleButton("Dark theme");
    private final JButton connectButton = new JButton("Connect");
    private final JButton disconnectButton = new JButton("Disconnect");
    private final JLabel connectionStatus = new JLabel("Disconnected");

    private final JTextPane chatArea = new JTextPane();
    private final JTextField messageField = new JTextField();
    private final JTextField recipientField = new JTextField(12);
    private final JButton sendButton = new JButton("Send");
    private final JButton markReadButton = new JButton("Mark read");
    private final JLabel unreadLabel = new JLabel("Unread: 0");

    private final JSpinner channelSpinner = new JSpinner(new SpinnerNumberModel(16, 1, 100, 1));
    private final JButton switchButton = new JButton("Switch");
    private final JLabel channelLabel = new JLabel("Current: 16");

    private final DefaultListModel<String> usersModel = new DefaultListModel<>();
    private final JList<String> usersList = new JList<>(usersModel);

    private final DefaultListModel<String> channelsModel = new DefaultListModel<>();
    private final JList<String> channelsList = new JList<>(channelsModel);

    private ChatClient client;
    private final Set<Long> seenMessages = new HashSet<>();
    private final Set<Long> unreadMessages = new HashSet<>();
    private final Timer reconnectTimer = new Timer(3000, e -> connect(true));
    private boolean wasConnected;
    private boolean messagePending;
    private boolean historyLoaded;

    public ChatClientUI() {
        super("Wireless Channel Chat");
        buildUi();
        bindActions();
        reconnectTimer.setRepeats(false);
        setDisconnectedState();
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(960, 600));

        JPanel top = new JPanel(new GridLayout(2, 1));
        top.setBorder(BorderFactory.createTitledBorder("Connection"));
        JPanel credentials = new JPanel(new FlowLayout(FlowLayout.LEFT));
        credentials.add(new JLabel("Host:"));
        credentials.add(hostField);
        credentials.add(new JLabel("Port:"));
        credentials.add(portField);
        credentials.add(new JLabel("Username:"));
        credentials.add(usernameField);
        credentials.add(new JLabel("Password:"));
        credentials.add(passwordField);
        JPanel connectionActions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        connectionActions.add(registerBox);
        connectionActions.add(connectButton);
        connectionActions.add(disconnectButton);
        connectionActions.add(connectionStatus);
        connectionActions.add(reconnectBox);
        connectionActions.add(themeButton);
        top.add(credentials);
        top.add(connectionActions);

        chatArea.setEditable(false);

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
        channelPanel.add(unreadLabel);
        channelPanel.add(markReadButton);

        JPanel messagePanel = new JPanel(new BorderLayout(8, 8));
        JPanel recipientPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        recipientPanel.add(new JLabel("Private to (optional):"));
        recipientPanel.add(recipientField);
        messagePanel.add(recipientPanel, BorderLayout.WEST);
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
                reconnectTimer.stop();
                wasConnected = false;
                if (client != null) {
                    client.disconnect();
                    client = null;
                }
            }
        });
    }

    private void bindActions() {
        connectButton.addActionListener(e -> connect(false));
        disconnectButton.addActionListener(e -> disconnect());
        sendButton.addActionListener(e -> sendMessage());
        messageField.addActionListener(e -> sendMessage());
        switchButton.addActionListener(e -> switchChannel());
        markReadButton.addActionListener(e -> markRead());
        themeButton.addActionListener(e -> applyTheme());
        reconnectBox.addActionListener(e -> {
            if (!reconnectBox.isSelected() && client == null && reconnectTimer.isRunning()) {
                reconnectTimer.stop();
                wasConnected = false;
                setDisconnectedState();
            }
        });
    }

    private void connect(boolean automatic) {
        if (client != null) {
            return;
        }

        String host = hostField.getText().trim();
        String username = usernameField.getText().trim();
        char[] password = passwordField.getPassword();
        boolean register = !automatic && registerBox.isSelected();
        int port;

        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            Arrays.fill(password, '\0');
            JOptionPane.showMessageDialog(this, "Port must be a number between 1 and 65535.", "Input Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (!automatic) {
            chatArea.setText("");
            seenMessages.clear();
            unreadMessages.clear();
            updateUnread();
            wasConnected = false;
        }
        ChatClient connection = new ChatClient();
        client = connection;
        setConnectingState();
        appendSystem("Connecting to " + host + ":" + port + "...");
        Thread worker = new Thread(() -> {
            try {
                String trustStore = System.getenv("CHAT_TRUSTSTORE");
                String trustPassword = System.getenv("CHAT_TRUSTSTORE_PASSWORD");
                if (trustStore == null || trustStore.isBlank() || trustPassword == null || trustPassword.isEmpty()) {
                    throw new IOException("Set CHAT_TRUSTSTORE and CHAT_TRUSTSTORE_PASSWORD before starting the client");
                }
                char[] trustChars = trustPassword.toCharArray();
                try {
                    connection.connect(host, port, username, password, register,
                            TlsConfiguration.client(Path.of(trustStore), trustChars), new UiListener(connection));
                } finally {
                    Arrays.fill(trustChars, '\0');
                }
            } catch (IOException | GeneralSecurityException | IllegalArgumentException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (client == connection) {
                        client = null;
                        setDisconnectedState();
                        if (automatic && wasConnected && reconnectBox.isSelected()) {
                            appendSystem("Reconnect failed: " + ex.getMessage());
                            scheduleReconnect();
                        } else {
                            JOptionPane.showMessageDialog(this, "Connection failed: " + ex.getMessage(), "Connection Error", JOptionPane.ERROR_MESSAGE);
                        }
                    }
                });
            } finally {
                Arrays.fill(password, '\0');
            }
        }, "chat-connect");
        worker.setDaemon(true);
        worker.start();
    }

    private void disconnect() {
        reconnectTimer.stop();
        wasConnected = false;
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
        if (text.isEmpty() || messagePending) {
            return;
        }
        if (text.length() > 4096) {
            appendSystem("Message must not exceed 4096 characters.");
            return;
        }
        ChatClient connection = client;
        String recipient = recipientField.getText().trim();
        messagePending = true;
        messageField.setEnabled(false);
        sendButton.setEnabled(false);
        Thread worker = new Thread(() -> {
            try {
                if (recipient.isEmpty()) {
                    connection.sendMessage(text);
                } else {
                    connection.sendDirectMessage(recipient, text);
                }
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (client == connection) {
                        handleSendError(ex);
                    }
                });
            }
        }, "chat-send");
        worker.setDaemon(true);
        worker.start();
    }

    private void switchChannel() {
        if (client == null) {
            return;
        }
        int channel = (int) channelSpinner.getValue();
        try {
            client.switchChannel(channel);
        } catch (IOException ex) {
            handleSendError(ex);
        }
    }

    private void handleSendError(IOException error) {
        appendSystem("Connection error: " + error.getMessage());
        if (client != null) {
            client.disconnect();
            client = null;
        }
        setDisconnectedState();
        if (wasConnected && reconnectBox.isSelected()) {
            scheduleReconnect();
        }
    }

    private void setConnectedState() {
        connectionStatus.setText("Connected");
        hostField.setEnabled(false);
        portField.setEnabled(false);
        usernameField.setEnabled(false);
        passwordField.setEnabled(false);
        registerBox.setEnabled(false);
        connectButton.setEnabled(false);
        disconnectButton.setEnabled(true);
        messageField.setEnabled(historyLoaded);
        sendButton.setEnabled(historyLoaded);
        switchButton.setEnabled(true);
        channelSpinner.setEnabled(true);
        recipientField.setEnabled(true);
        markReadButton.setEnabled(historyLoaded && !unreadMessages.isEmpty());
    }

    private void setDisconnectedState() {
        connectionStatus.setText("Disconnected");
        channelLabel.setText("Current: -");
        messagePending = false;
        historyLoaded = false;
        usersModel.clear();
        channelsModel.clear();
        hostField.setEnabled(true);
        portField.setEnabled(true);
        usernameField.setEnabled(true);
        passwordField.setEnabled(true);
        registerBox.setEnabled(true);
        connectButton.setEnabled(true);
        disconnectButton.setEnabled(false);
        messageField.setEnabled(false);
        sendButton.setEnabled(false);
        switchButton.setEnabled(false);
        channelSpinner.setEnabled(false);
        recipientField.setEnabled(false);
        markReadButton.setEnabled(false);
    }

    private void setConnectingState() {
        setDisconnectedState();
        connectionStatus.setText("Connecting...");
        hostField.setEnabled(false);
        portField.setEnabled(false);
        usernameField.setEnabled(false);
        passwordField.setEnabled(false);
        registerBox.setEnabled(false);
        connectButton.setEnabled(false);
        disconnectButton.setEnabled(true);
    }

    private void appendChat(String line) {
        appendChat(line, false, false);
    }

    private void appendChat(String line, boolean message, boolean own) {
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        if (message) {
            StyleConstants.setBackground(attributes, own ? new Color(32, 91, 150) : new Color(80, 83, 91));
            StyleConstants.setForeground(attributes, Color.WHITE);
        }
        try {
            int offset = chatArea.getDocument().getLength();
            chatArea.getStyledDocument().insertString(offset, line + System.lineSeparator(), attributes);
            if (message) {
                SimpleAttributeSet paragraph = new SimpleAttributeSet();
                StyleConstants.setAlignment(paragraph, own ? StyleConstants.ALIGN_RIGHT : StyleConstants.ALIGN_LEFT);
                StyleConstants.setSpaceAbove(paragraph, 4);
                StyleConstants.setSpaceBelow(paragraph, 6);
                chatArea.getStyledDocument().setParagraphAttributes(offset, line.length() + 1, paragraph, false);
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException("Could not display chat message", e);
        }
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    private void appendSystem(String text) {
        appendChat("[SYSTEM] " + text);
    }

    private void updateUnread() {
        unreadLabel.setText("Unread: " + unreadMessages.size());
        markReadButton.setEnabled(client != null && historyLoaded && !unreadMessages.isEmpty());
        setTitle(unreadMessages.isEmpty() ? "Wireless Channel Chat"
                : "(" + unreadMessages.size() + ") Wireless Channel Chat");
    }

    private void markRead() {
        if (client == null) {
            return;
        }
        ChatClient connection = client;
        List<Long> pendingIds = List.copyOf(unreadMessages);
        markReadButton.setEnabled(false);
        Thread worker = new Thread(() -> {
            try {
                for (long id : pendingIds) {
                    connection.markRead(id);
                }
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    if (client == connection) {
                        handleSendError(e);
                    }
                });
            }
        }, "chat-mark-read");
        worker.setDaemon(true);
        worker.start();
    }

    private void scheduleReconnect() {
        connectionStatus.setText("Reconnecting in 3 seconds...");
        hostField.setEnabled(false);
        portField.setEnabled(false);
        usernameField.setEnabled(false);
        passwordField.setEnabled(false);
        registerBox.setEnabled(false);
        connectButton.setEnabled(false);
        disconnectButton.setEnabled(true);
        reconnectTimer.restart();
    }

    private void applyTheme() {
        try {
            UIManager.setLookAndFeel(themeButton.isSelected() ? new FlatDarkLaf() : new FlatLightLaf());
            SwingUtilities.updateComponentTreeUI(this);
        } catch (UnsupportedLookAndFeelException e) {
            themeButton.setSelected(!themeButton.isSelected());
            JOptionPane.showMessageDialog(this, "Could not change theme: " + e.getMessage(),
                    "Theme error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private final class UiListener implements ChatClient.Listener {
        private final ChatClient connection;

        private UiListener(ChatClient connection) {
            this.connection = connection;
        }

        @Override
        public void onConnected(int channel, int channelCount) {
            SwingUtilities.invokeLater(() -> {
                if (client != connection) {
                    return;
                }
                if (wasConnected) {
                    unreadMessages.clear();
                    updateUnread();
                }
                setConnectedState();
                wasConnected = true;
                registerBox.setSelected(false);
                channelLabel.setText("Current: " + channel);
                channelSpinner.setValue(channel);
                appendSystem("Connected. Channel=" + channel + " / Total channels=" + channelCount);
                try {
                    connection.requestLists();
                } catch (IOException ex) {
                    handleSendError(ex);
                }
            });
        }

        @Override
        public void onMessage(ChatClient.StoredMessage message) {
            SwingUtilities.invokeLater(() -> {
                if (client == connection) {
                    boolean own = message.sender().equals(usernameField.getText().trim());
                    if (seenMessages.add(message.id())) {
                        String destination = message.channel() == null
                                ? "private: " + message.sender() + " -> " + message.recipient()
                                : "channel " + message.channel();
                        appendChat("[" + message.at() + "] [" + destination + "] "
                                + message.sender() + ": " + message.body(), true, own);
                    }
                    if (message.unread()) {
                        unreadMessages.add(message.id());
                    } else {
                        unreadMessages.remove(message.id());
                    }
                    updateUnread();
                    if (own && messagePending) {
                        messagePending = false;
                        messageField.setText("");
                        messageField.setEnabled(true);
                        sendButton.setEnabled(true);
                    }
                }
            });
        }

        @Override
        public void onReadAcknowledged(long id) {
            SwingUtilities.invokeLater(() -> {
                if (client == connection && unreadMessages.remove(id)) {
                    updateUnread();
                }
            });
        }

        @Override
        public void onHistoryComplete() {
            SwingUtilities.invokeLater(() -> {
                if (client == connection) {
                    historyLoaded = true;
                    messageField.setEnabled(true);
                    sendButton.setEnabled(true);
                    updateUnread();
                }
            });
        }

        @Override
        public void onSystem(String text) {
            SwingUtilities.invokeLater(() -> {
                if (client != connection) {
                    return;
                }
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
                if (client != connection) {
                    return;
                }
                usersModel.clear();
                for (String user : users) {
                    usersModel.addElement(user);
                }
            });
        }

        @Override
        public void onChannels(List<String> channels) {
            SwingUtilities.invokeLater(() -> {
                if (client != connection) {
                    return;
                }
                channelsModel.clear();
                for (String channel : channels) {
                    channelsModel.addElement(channel);
                }
            });
        }

        @Override
        public void onError(String error) {
            SwingUtilities.invokeLater(() -> {
                if (client != connection) {
                    return;
                }
                appendSystem("Error: " + error);
                if (messagePending && ("invalid_payload".equals(error) || "message_too_long".equals(error)
                        || "invalid_recipient".equals(error))) {
                    messagePending = false;
                    messageField.setEnabled(true);
                    sendButton.setEnabled(true);
                }
                if ("message_not_found".equals(error)) {
                    markReadButton.setEnabled(!unreadMessages.isEmpty());
                }
                if ("username_taken".equals(error) || "invalid_username".equals(error) || "invalid_password".equals(error)
                        || "invalid_credentials".equals(error)) {
                    disconnect();
                }
            });
        }

        @Override
        public void onDisconnected() {
            SwingUtilities.invokeLater(() -> {
                if (client != connection) {
                    return;
                }
                client = null;
                setDisconnectedState();
                appendSystem("Connection closed.");
                if (wasConnected && reconnectBox.isSelected()) {
                    scheduleReconnect();
                }
            });
        }
    }
}
