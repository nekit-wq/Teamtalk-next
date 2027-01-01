package org.nekit.ttproplus.gui;

import org.nekit.ttproplus.backend.TeamTalkConstants;

public final class SpeechGrammar {
    // Only process resource templates, never user names, channel names or messages.
    public static String inflect(int status, String template) {
        if ((status & TeamTalkConstants.STATUSMODE_FEMALE) == 0) return template;
        if (template.startsWith("изменил ")) return "изменила " + template.substring(8);
        switch (template) {
            case "вошел": return "вошла";
            case "вышел": return "вышла";
            case "присоединился к каналу": return "присоединилась к каналу";
            case "покинул канал": return "покинула канал";
            default: return template.replace("%1$s вошел ", "%1$s вошла ")
                                    .replace("%1$s вышел ", "%1$s вышла ");
        }
    }
}
