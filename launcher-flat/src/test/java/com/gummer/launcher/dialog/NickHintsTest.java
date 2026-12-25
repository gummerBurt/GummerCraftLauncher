package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.account.Community;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** 25.12.2026: підказки ніка на сторінці модератора. */
public class NickHintsTest {

    private static List<Community.Found> found(String... nicks) throws Exception {
        Constructor<Community.Found> c = Community.Found.class.getDeclaredConstructor(JsonNode.class);
        c.setAccessible(true);
        List<Community.Found> l = new ArrayList<Community.Found>();
        for (String n : nicks) l.add(c.newInstance(new ObjectMapper().createObjectNode().put("nick", n)));
        return l;
    }

    private static String names(List<Community.Found> l) {
        StringBuilder b = new StringBuilder();
        for (Community.Found f : l) b.append(f.nick).append(' ');
        return b.toString().trim();
    }

    @Test
    public void longerBeginningIsFilteredHere() throws Exception {
        List<Community.Found> all = found("Steve", "Steven", "SteveUA", "Stepan");
        assertEquals("Steve Steven SteveUA", names(NickHints.narrow(all, "ste", "STEVE")));
        assertEquals("", names(NickHints.narrow(all, "ste", "stex")));
    }

    @Test
    public void exactNickGoesFirst() throws Exception {
        assertEquals("ste_a ste_ab", names(NickHints.narrow(found("ste_ab", "ste_a"), "ste", "ste_a")));
    }

    @Test
    public void asksServerWhenListIsNotWhole() throws Exception {
        String[] full = new String[NickHints.FULL];
        for (int i = 0; i < full.length; i++) full[i] = "steve" + i;
        assertNull("сервер міг віддати не всіх", NickHints.narrow(found(full), "ste", "steve"));
        assertNull("коротший початок: могли бути й інші", NickHints.narrow(found("Steve"), "steve", "ste"));
        assertNull(NickHints.narrow(null, "", "ste"));
    }

    @Test
    public void lengthLikeOnServer() {
        assertFalse(NickHints.fits("ab"));
        assertTrue(NickHints.fits("abc"));
        assertFalse(NickHints.fits("12345678901234567"));
    }
}
