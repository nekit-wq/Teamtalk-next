package org.nekit.ttproplus.gui;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class CameraBroadcastTest {
    @Test public void rotatesNonSquareNv21WithoutDroppingPixels() {
        byte[] source = {16, 32, 48, 64, 80, 96, 112, (byte)128,
                -128, -128, -128, -128};
        int[][] order = {{0,1,2,3,4,5,6,7}, {4,0,5,1,6,2,7,3},
                {7,6,5,4,3,2,1,0}, {3,7,2,6,1,5,0,4}};
        int[] levels = {0,19,37,56,75,93,112,130};
        for (int turn = 0; turn < 4; turn++) {
            byte[] pixels = new byte[32];
            CameraBroadcast.convert(source, 4, 2, 4, 2, turn * 90, pixels);
            for (int i = 0; i < 8; i++) {
                for (int c = 0; c < 3; c++)
                    assertEquals(levels[order[turn][i]], pixels[i * 4 + c] & 255);
                assertEquals(255, pixels[i * 4 + 3] & 255);
            }
        }
    }

    @Test public void redUsesVuChromaAndClampsOutput() {
        byte[] pixels = new byte[16];
        CameraBroadcast.convert(new byte[]{82,82,82,82,(byte)240,90}, 2,2,2,2,0,pixels);
        assertEquals(255, pixels[0] & 255);
        assertEquals(1, pixels[1] & 255);
        assertEquals(0, pixels[2] & 255);
    }

    @Test public void downscalingPreservesChromaAndRotation() {
        byte[] source = new byte[10 * 6 * 3 / 2];
        new java.util.Random(51).nextBytes(source);
        for (int angle = 0; angle < 360; angle += 90) {
            byte[] actual = new byte[4 * 4 * 4];
            CameraBroadcast.convert(source, 10, 6, 4, 4, angle, actual);
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    int sx = x * 10 / 4, sy = y * 6 / 4;
                    int uv = 60 + sy / 2 * 10 + (sx & ~1);
                    byte[] sample = {source[sy * 10 + sx], 0, 0, 0, source[uv], source[uv + 1]};
                    byte[] expected = new byte[16];
                    CameraBroadcast.convert(sample, 2, 2, 2, 2, 0, expected);
                    int dx = x, dy = y;
                    for (int turn = 0; turn < angle; turn += 90) {
                        int oldX = dx;
                        dx = 3 - dy;
                        dy = oldX;
                    }
                    for (int c = 0; c < 4; c++)
                        assertEquals(expected[c], actual[(dy * 4 + dx) * 4 + c]);
                }
            }
        }
    }
}
