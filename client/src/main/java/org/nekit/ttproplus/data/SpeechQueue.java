package org.nekit.ttproplus.data;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;

// Main thread only. Times are elapsed realtime in milliseconds.
final class SpeechQueue {
    private static final long NOTICE_MS = 4000;
    private static final class Entry {
        final String key, text;
        final long time;
        Entry(String key, String text, long time) {
            this.key = key;
            this.text = text;
            this.time = time;
        }
    }

    private final LinkedHashMap<String, Entry> recent = new LinkedHashMap<>();
    private final ArrayDeque<Entry> pending = new ArrayDeque<>();

    // Record opposite transitions even when their announcement is disabled.
    boolean changed(String key, String state, long now) {
        Entry old = recent.get(key);
        if (old != null && old.text.equals(state) && now - old.time < NOTICE_MS) {
            recent.put(key, new Entry(key, state, now));
            return false;
        }
        recent.remove(key);
        if (recent.size() >= 512) recent.remove(recent.keySet().iterator().next());
        recent.put(key, new Entry(key, state, now));
        for (Iterator<Entry> it = pending.iterator(); it.hasNext();) {
            if (key.equals(it.next().key)) it.remove();
        }
        return true;
    }

    void add(String key, String text, long now) {
        // Keep chat messages separate from short-lived presence notifications.
        int count = 0;
        for (Entry entry : pending) if (entry.key != null) count++;
        if ((key != null && count >= 3) || pending.size() >= 50) {
            for (Iterator<Entry> it = pending.iterator(); it.hasNext();) {
                if (it.next().key != null) {
                    it.remove();
                    break;
                }
            }
        }
        if (pending.size() >= 50) {
            if (key != null) return;
            pending.removeFirst();
        }
        pending.addLast(new Entry(key, text, now));
    }

    String poll(long now) {
        while (!pending.isEmpty()) {
            Entry item = pending.removeFirst();
            if (item.key == null || now - item.time < NOTICE_MS) return item.text;
        }
        return null;
    }

    void clear() {
        recent.clear();
        pending.clear();
    }
}
