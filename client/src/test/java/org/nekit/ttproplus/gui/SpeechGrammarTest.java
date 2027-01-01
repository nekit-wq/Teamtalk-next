package org.nekit.ttproplus.gui;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class SpeechGrammarTest {
    @Test public void femaleWithOtherStatusFlags() {
        assertEquals("вошла", SpeechGrammar.inflect(0x103, "вошел"));
        assertEquals("вышла", SpeechGrammar.inflect(0x100, "вышел"));
        assertEquals("присоединилась к каналу", SpeechGrammar.inflect(0x100, "присоединился к каналу"));
        assertEquals("покинула канал", SpeechGrammar.inflect(0x100, "покинул канал"));
        assertEquals("изменила подписку", SpeechGrammar.inflect(0x100, "изменил подписку"));
    }

    @Test public void namesAndOtherLanguagesArePreserved() {
        assertEquals("вошел вышла из канала вышел", String.format(
                SpeechGrammar.inflect(256, "%1$s вышел из канала %2$s"), "вошел", "вышел"));
        assertEquals("вошел", SpeechGrammar.inflect(1, "вошел"));
        assertEquals("has joined", SpeechGrammar.inflect(256, "has joined"));
    }
}
