package org.nekit.ttproplus.utils;

import java.nio.ByteBuffer;
import org.junit.Test;
import static org.junit.Assert.*;

public class VideoPixelsTest {
    @Test public void fitsPortraitLandscapeAndSmallScreens() {
        assertEquals(800, VideoPixels.scaledEdge(2400, 2400, 800));
        assertEquals(360, VideoPixels.scaledEdge(1080, 2400, 800));
        assertEquals(448, VideoPixels.scaledEdge(1080, 1920, 800));
        assertEquals(320, VideoPixels.scaledEdge(320, 320, 480));
        assertEquals(4, VideoPixels.scaledEdge(1, 2000, 480));
    }

    @Test public void ignoresRowPaddingWithoutRequiringTrailingPadding() {
        ByteBuffer data = ByteBuffer.wrap(new byte[]{9,1,2,3,4,0,0,0,0,5,6,7,8});
        data.position(1);
        byte[] output = new byte[8];
        VideoPixels.copyRgba(data, 8, 1, 2, output);
        assertArrayEquals(new byte[]{1,2,3,4,5,6,7,8}, output);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsTruncatedPlane() {
        VideoPixels.copyRgba(ByteBuffer.allocate(11), 8, 1, 2, new byte[8]);
    }

    @Test public void swapsBlueAndRedWithoutChangingAlphaOrPadding() {
        byte[] pixels = {1,2,3,4,5,6,7,8,9};
        VideoPixels.bgraToRgba(pixels, 2);
        assertArrayEquals(new byte[]{3,2,1,4,7,6,5,8,9}, pixels);
    }
}
