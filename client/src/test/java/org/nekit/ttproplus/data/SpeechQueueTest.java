package org.nekit.ttproplus.data;

import static org.junit.Assert.*;
import org.junit.Test;

public class SpeechQueueTest {
    private final SpeechQueue queue = new SpeechQueue();

    @Test public void repeatBurstAndDistinctUsers() {
        assertTrue(queue.changed("channel:1", "join:1", 0));
        for (int i = 1; i <= 10; i++)
            assertFalse(queue.changed("channel:1", "join:1", i * 1000));
        assertTrue(queue.changed("channel:2", "join:1", 10000));
        assertTrue(queue.changed("channel:1", "join:2", 10001));
        assertTrue(queue.changed("channel:1", "join:2", 14001));
    }

    @Test public void silentExitCancelsOldJoinAndAllowsReentry() {
        assertTrue(queue.changed("a", "in", 0));
        queue.add("a", "entered", 0);
        assertTrue(queue.changed("a", "out", 1));
        assertNull(queue.poll(2));
        assertTrue(queue.changed("a", "in", 3));
    }

    @Test public void expireNoticesButKeepRepeatedChat() {
        queue.add(null, "hello", 0);
        queue.add("a", "old", 0);
        queue.add(null, "hello", 1);
        assertEquals("hello", queue.poll(4000));
        assertEquals("hello", queue.poll(4000));
        assertNull(queue.poll(4000));
    }

    @Test public void limitNoticesDuringLogin() {
        for (int i = 0; i < 100; i++) queue.add("id" + i, "" + i, i);
        for (int i = 97; i < 100; i++) assertEquals("" + i, queue.poll(200));
        assertNull(queue.poll(200));
    }

    @Test public void clearDiscardsPendingAndHistory() {
        queue.changed("a", "in", 0);
        queue.add(null, "private", 1);
        queue.add("a", "entered", 2);
        queue.clear();
        assertNull(queue.poll(3));
        assertTrue(queue.changed("a", "in", 3));
    }
}
