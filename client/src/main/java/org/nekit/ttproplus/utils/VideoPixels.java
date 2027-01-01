package org.nekit.ttproplus.utils;

import java.nio.ByteBuffer;

/** Pixel layout conversions shared by screen capture and VP8 playback. */
public final class VideoPixels {
    private VideoPixels() {}

    public static int scaledEdge(int edge, int longest, int limit) {
        if (edge <= 0 || longest < edge || limit < 4)
            throw new IllegalArgumentException("Invalid display dimensions");
        return Math.max(4, (int) ((long) Math.min(limit, longest) * edge / longest) & ~3);
    }

    public static void copyRgba(ByteBuffer source, int stride, int width, int height, byte[] output) {
        int start = source.position();
        int bytes = width * 4;
        if (stride < bytes || (long) stride * (height - 1) + bytes > source.remaining())
            throw new IllegalArgumentException("Incomplete screen buffer");
        for (int row = 0; row < height; row++) {
            source.position(start + row * stride);
            source.get(output, row * bytes, bytes);
        }
    }

    public static void bgraToRgba(byte[] pixels, int count) {
        for (int i = 0; i < count * 4; i += 4) {
            byte blue = pixels[i];
            pixels[i] = pixels[i + 2];
            pixels[i + 2] = blue;
        }
    }
}
