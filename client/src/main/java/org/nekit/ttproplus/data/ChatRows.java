package org.nekit.ttproplus.data;

import java.util.ArrayList;
import java.util.Vector;

/** Structural snapshot of the rows published to ListView, independent of the service history. */
final class ChatRows {
    private final ArrayList<MyTextMessage> rows;

    ChatRows(Vector<MyTextMessage> source, boolean showLogs) {
        synchronized (source) {
            rows = new ArrayList<>(source.size());
            for (MyTextMessage message : source) {
                if (message == null) continue;
                if (!showLogs && (message.nMsgType == MyTextMessage.MSGTYPE_LOG_ERROR
                        || message.nMsgType == MyTextMessage.MSGTYPE_LOG_INFO)) continue;
                rows.add(message);
            }
        }
    }

    int size() { return rows.size(); }

    MyTextMessage at(int position) {
        return position >= 0 && position < rows.size() ? rows.get(position) : null;
    }
}
