package org.nekit.ttproplus.utils;

import dk.bearware.TeamTalkBase;

/** Owns one TeamTalk video stream. The SDK rejects frames after a channel change. */
public final class LiveVideo implements AutoCloseable {
    private final TeamTalkBase client;
    private final int width, height;
    private int token;

    public LiveVideo(TeamTalkBase client, int channel, int width, int height,
                     int fps, int kbps, boolean screen) {
        this.client = client;
        this.width = width;
        this.height = height;
        token = start(client, channel, width, height, fps, kbps, screen);
        if (token <= 0) throw new IllegalStateException("Video transmission unavailable");
    }

    public synchronized boolean send(byte[] rgba) {
        return token > 0 && submit(client, token, width, height, rgba);
    }

    @Override public synchronized void close() {
        if (token > 0) stop(client, token);
        token = 0;
    }

    private static native int start(TeamTalkBase client, int channel, int width, int height,
                                    int fps, int kbps, boolean screen);
    private static native boolean submit(TeamTalkBase client, int token, int width, int height, byte[] rgba);
    private static native void stop(TeamTalkBase client, int token);
}
