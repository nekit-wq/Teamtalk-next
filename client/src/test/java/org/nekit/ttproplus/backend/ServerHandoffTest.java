package org.nekit.ttproplus.backend;

import static org.junit.Assert.*;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;

public class ServerHandoffTest {
    private final ServerHandoff.Queue queue = new ServerHandoff.Queue();
    private final List<ServerHandoff> opened = new ArrayList<>();
    private final Runnable list = () -> {
        ServerHandoff request = queue.take();
        if (request != null) opened.add(request);
    };

    @Test public void resumeBeforeParkAndParkBeforeResumeBothDeliverOnce() {
        queue.observe(list);
        queue.ready(new ServerHandoff("b", true));
        queue.remove(list);
        queue.ready(new ServerHandoff("c", true));
        queue.observe(list);
        queue.changed();
        assertEquals(2, opened.size());
        assertEquals("b", opened.get(0).target);
        assertEquals("c", opened.get(1).target);
    }

    @Test public void oldActivityCannotDetachNewListener() {
        Runnable old = () -> {};
        queue.observe(old);
        queue.observe(list);
        queue.remove(old);
        queue.ready(new ServerHandoff(null, false));
        assertEquals(1, opened.size());
        assertNull(opened.get(0).target);
        assertFalse(opened.get(0).connected);
    }

    @Test public void failedParkClearsSwitch() {
        queue.ready(new ServerHandoff("b", true));
        queue.ready(null);
        queue.observe(list);
        assertTrue(opened.isEmpty());
    }
}
