package com.wirelesschat.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatStorageTest {
    @TempDir
    Path directory;

    @Test
    void accountsAndMessagesSurviveRestartAndRemainPrivate() throws Exception {
        long now = System.currentTimeMillis();
        long messageId;
        try (ChatStorage storage = new ChatStorage(directory)) {
            assertTrue(storage.register("alice", "correct horse battery".toCharArray()));
            assertTrue(storage.register("bob", "another strong password".toCharArray()));
            assertFalse(storage.register("alice", "different password".toCharArray()));
            assertTrue(storage.authenticate("alice", "correct horse battery".toCharArray()));
            assertFalse(storage.authenticate("alice", "wrong password".toCharArray()));
            assertFalse(storage.authenticate("nobody", "correct horse battery".toCharArray()));
            messageId = storage.saveMessage("alice", "bob", null, "hello",
                    Set.of("alice", "bob"), now).id();
            assertTrue(history(storage, "bob", now).get(0).unread());
            assertTrue(history(storage, "nobody", now).isEmpty());
            assertFalse(storage.markRead("nobody", messageId));
        }

        try (ChatStorage storage = new ChatStorage(directory)) {
            assertTrue(storage.authenticate("alice", "correct horse battery".toCharArray()));
            List<ChatStorage.Message> history = history(storage, "bob", now);
            assertEquals(1, history.size());
            assertEquals("hello", history.get(0).body());
            assertTrue(storage.markRead("bob", messageId));
            assertFalse(history(storage, "bob", now).get(0).unread());
        }
    }

    @Test
    void removesMessagesOlderThanThirtyDays() throws Exception {
        long now = System.currentTimeMillis();
        try (ChatStorage storage = new ChatStorage(directory)) {
            storage.saveMessage("alice", "bob", null, "expired", Set.of("alice", "bob"),
                    now - Duration.ofDays(30).toMillis() - 1);
            storage.saveMessage("alice", "bob", null, "retained", Set.of("alice", "bob"),
                    now - Duration.ofDays(30).toMillis());
            assertEquals(List.of("retained"), history(storage, "bob", now).stream().map(ChatStorage.Message::body).toList());
            storage.prune(now);
            assertEquals(List.of("retained"), history(storage, "bob", now).stream().map(ChatStorage.Message::body).toList());
        }
    }

    @Test
    void historyCanBeRetrievedInBoundedPages() throws Exception {
        long now = System.currentTimeMillis();
        try (ChatStorage storage = new ChatStorage(directory)) {
            for (int i = 0; i < 201; i++) {
                storage.saveMessage("alice", "bob", null, "message " + i, Set.of("alice", "bob"), now);
            }
            long lastId = storage.latestMessageId("bob", now);
            List<ChatStorage.Message> first = storage.historyPage("bob", now, 0, lastId);
            List<ChatStorage.Message> second = storage.historyPage("bob", now, first.get(199).id(), lastId);
            assertEquals(200, first.size());
            assertEquals(1, second.size());
            assertEquals("message 200", second.get(0).body());
        }
    }

    private List<ChatStorage.Message> history(ChatStorage storage, String username, long now) throws Exception {
        return storage.historyPage(username, now, 0, storage.latestMessageId(username, now));
    }
}
