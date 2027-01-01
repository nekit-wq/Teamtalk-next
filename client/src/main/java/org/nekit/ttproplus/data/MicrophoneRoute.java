package org.nekit.ttproplus.data;

public final class MicrophoneRoute {
    public static final String NATIVE = "teamtalk_native";

    private MicrophoneRoute() {}

    public static String selected(String saved) {
        return saved == null || saved.isEmpty() ? NATIVE : saved;
    }

    public static boolean matchesInput(String pinned, int actual) {
        return actual >= 0 && String.valueOf(actual).equals(pinned);
    }

    public static boolean useNative(String device, boolean sharing, boolean changingVoice, boolean fir) {
        return NATIVE.equals(device) && !sharing && !changingVoice && !fir;
    }
}
