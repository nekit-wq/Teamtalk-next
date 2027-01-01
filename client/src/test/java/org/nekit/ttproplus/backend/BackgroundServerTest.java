package org.nekit.ttproplus.backend;

import android.content.SharedPreferences;
import dk.bearware.*;
import java.util.ArrayDeque;
import java.lang.reflect.Proxy;
import org.junit.Test;
import static org.junit.Assert.*;
import org.nekit.ttproplus.data.ServerEntry;

public class BackgroundServerTest {
    private static class Client extends TeamTalkBase {
        final ArrayDeque<TTMessage> events = new ArrayDeque<>();
        boolean closed;
        Client() { super(false); }
        @Override public int getFlags() { return ClientFlag.CLIENT_AUTHORIZED; }
        @Override public int getMyUserID() { return 100; }
        @Override public boolean closeSoundOutputDevice() { return true; }
        @Override public boolean disconnect() { return true; }
        @Override public boolean closeTeamTalk() { closed = true; return true; }
        @Override public boolean getMessage(TTMessage m, int timeout) {
            assertEquals(0, timeout);
            TTMessage next = events.poll();
            if (next == null) return false;
            m.nClientEvent = next.nClientEvent;
            m.textmessage = next.textmessage;
            return true;
        }
        void message(String text, boolean more) {
            TTMessage m = new TTMessage();
            m.nClientEvent = ClientEvent.CLIENTEVENT_CMD_USER_TEXTMSG;
            m.textmessage = new TextMessage();
            m.textmessage.nMsgType = 2;
            m.textmessage.nFromUserID = 3;
            m.textmessage.szMessage = text;
            m.textmessage.bMore = more;
            events.add(m);
        }
    }

    private BackgroundServer session(String id, Client client) {
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> false);
        ServerEntry server = new ServerEntry();
        server.servername = id;
        return new BackgroundServer(id, client, server, null, prefs);
    }

    @Test public void threeServersWithOverlappingUserIdsRemainIndependent() {
        Client a = new Client(), b = new Client(), c = new Client();
        BackgroundServer first = session("A", a), second = session("B", b), third = session("C", c);
        a.message("one", true);
        b.message("two", false);
        c.message("three", false);
        assertTrue(first.poll());
        assertTrue(second.poll());
        assertTrue(third.poll());
        assertTrue(first.chat.isEmpty());
        a.message("!", false);
        assertTrue(first.poll());
        assertEquals("one!", first.chat.get(0).szMessage);
        assertEquals("two", second.chat.get(0).szMessage);
        assertEquals("three", third.chat.get(0).szMessage);
        TTMessage lost = new TTMessage();
        lost.nClientEvent = ClientEvent.CLIENTEVENT_CON_LOST;
        b.events.add(lost);
        assertFalse(second.poll());
        second.close();
        assertTrue(b.closed);
        assertFalse(a.closed);
        assertFalse(c.closed);
        assertTrue(first.poll());
        assertTrue(third.poll());
    }
}
