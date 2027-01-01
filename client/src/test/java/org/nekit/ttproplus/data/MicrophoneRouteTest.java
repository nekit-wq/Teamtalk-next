package org.nekit.ttproplus.data;

import static org.junit.Assert.*;
import org.junit.Test;

public class MicrophoneRouteTest {
    @Test public void rejectMissingAndReplacedMicrophones() {
        assertTrue(MicrophoneRoute.matchesInput("42", 42));
        assertFalse(MicrophoneRoute.matchesInput("42", -1));
        assertFalse(MicrophoneRoute.matchesInput("42", 24));
    }

    @Test public void initialSelectionIsNative() {
        assertEquals(MicrophoneRoute.NATIVE, MicrophoneRoute.selected(null));
        assertEquals(MicrophoneRoute.NATIVE, MicrophoneRoute.selected(""));
    }

    @Test public void explicitAndroidChoicesSurviveUpdates() {
        for (String id : new String[]{"default", "call_mic", "42"}) {
            assertEquals(id, MicrophoneRoute.selected(id));
            assertFalse(MicrophoneRoute.useNative(id, false, false, false));
        }
    }

    @Test public void softwareProcessingTemporarilyUsesAndroid() {
        String id = MicrophoneRoute.selected(null);
        for (int mask = 7; mask >= 0; mask--) {
            assertEquals(mask == 0, MicrophoneRoute.useNative(id,
                    (mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0));
        }
    }
}
