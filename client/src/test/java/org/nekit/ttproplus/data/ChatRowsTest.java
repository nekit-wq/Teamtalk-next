package org.nekit.ttproplus.data;

import static org.junit.Assert.*;
import java.util.Vector;
import org.junit.Test;

public class ChatRowsTest {
    private final Vector<MyTextMessage> history = new Vector<>();

    private MyTextMessage add(int type) {
        MyTextMessage m = new MyTextMessage();
        m.nMsgType = type;
        history.add(m);
        return m;
    }

    @Test public void clearingServerHistoryCannotInvalidatePosition56() {
        for (int i = 0; i < 56; i++) add(2);
        MyTextMessage last = add(2);
        ChatRows displayed = new ChatRows(history, true);
        history.clear();
        assertSame(last, displayed.at(56));
        assertEquals(57, displayed.size());
        ChatRows empty = new ChatRows(history, true);
        assertEquals(0, empty.size());
        assertNull(empty.at(56));
        assertNull(empty.at(0));
        assertNull(empty.at(-1));
    }

    @Test public void sameSizeHistoryRotationRecomputesFilter() {
        add(MyTextMessage.MSGTYPE_LOG_INFO);
        MyTextMessage first = add(2);
        ChatRows before = new ChatRows(history, false);
        history.remove(0);
        MyTextMessage second = add(1);
        ChatRows after = new ChatRows(history, false);
        assertEquals(1, before.size());
        assertSame(first, before.at(0));
        assertEquals(2, after.size());
        assertSame(first, after.at(0));
        assertSame(second, after.at(1));
    }

    @Test public void togglingLogsPreservesServerAndChatRows() {
        add(MyTextMessage.MSGTYPE_LOG_INFO);
        history.add(null);
        MyTextMessage server = add(MyTextMessage.MSGTYPE_SERVERPROP);
        add(MyTextMessage.MSGTYPE_LOG_ERROR);
        MyTextMessage message = add(3);
        ChatRows filtered = new ChatRows(history, false);
        assertEquals(2, filtered.size());
        assertSame(server, filtered.at(0));
        assertSame(message, filtered.at(1));
        assertNull(filtered.at(2));
        assertEquals(4, new ChatRows(history, true).size());
    }

    @Test public void concurrentTrimmingCannotChangePublishedRows() throws Exception {
        Thread writer = new Thread(() -> {
            for (int i = 0; i < 3000; i++) {
                add(2);
                if (history.size() > 100) history.remove(0);
                if (i % 157 == 0) history.clear();
            }
        });
        writer.start();
        try {
            for (int i = 0; i < 1000; i++) {
                ChatRows rows = new ChatRows(history, true);
                for (int j = 0; j < rows.size(); j++) assertNotNull(rows.at(j));
                assertNull(rows.at(rows.size()));
            }
        } finally {
            writer.join();
        }
    }
}
