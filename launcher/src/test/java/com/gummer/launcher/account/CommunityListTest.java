/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.Assert.*;

/** 21.12.2026 (гаммер: «Переробити за макетом»): відповіді сервера для нових списків «Обговорень» і «Спільноти». */
public class CommunityListTest {

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace('\'', '"'));
    }

    @Test
    public void topicStart() throws Exception {
        Forum.Page p = new Forum.Page(json("{'topics':[{'tid':5,'board':'help','title':'Назва','text':'Початок допису','replies':2}]}"));
        assertEquals("Початок допису", p.topics.get(0).text);
        // сервер без цього поля: рядок теми просто нижчий, а не «null»
        assertEquals("", new Forum.Page(json("{'topics':[{'tid':5,'title':'Назва'}]}")).topics.get(0).text);
    }

    @Test
    public void editorsPick() throws Exception {
        Hub.Page p = new Hub.Page(json("{'items':[{'id':'a'},{'id':'b'}],'pick':{'id':'b','title':'Добра збірка','got':7}}"));
        assertEquals("b", p.pick.id);
        assertEquals(7, p.pick.got);
        assertNull(new Hub.Page(json("{'items':[{'id':'a'}]}")).pick);
        assertNull(new Hub.Page(json("{'items':[],'pick':null}")).pick);
        assertTrue(new Hub.Info(json("{'pub':{'id':'a'},'list':[],'pick':true}")).pick);
        assertFalse(new Hub.Info(json("{'pub':{'id':'a'},'list':[]}")).pick);
    }

    /** Кожна дошка, сортування і нова кнопка підписані обома мовами, підписи без дублів ключа. */
    @Test
    public void texts() throws Exception {
        String[] keys = {"community.find", "community.moreBoards", "community.forum.solution", "community.closeTip", "community.hub.pick", "community.hub.pickOn",
                "community.hub.pickOff", "community.hub.pickOnDone", "community.hub.pickOffDone", "community.hub.fresh", "community.hub.mine",
                "community.hub.sort.top", "community.hub.sort.new", "community.hub.sort.got", "community.forum.mine", "profile.friends.all", "profile.friends.less"};
        for (String lang : new String[]{"uk_ua", "en_us"}) {
            Properties all = new Properties();
            final java.util.Set<String> twice = new java.util.TreeSet<String>();
            Properties p = new Properties() {
                @Override
                public synchronized Object put(Object k, Object v) {
                    if (containsKey(k) && k.toString().startsWith("community.")) twice.add(k.toString());
                    return super.put(k, v);
                }
            };
            try (InputStream in = getClass().getResourceAsStream("/com/gummer/launcher/lang/Launcher_" + lang + ".properties")) {
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            all.putAll(p);
            for (String k : keys) assertFalse(lang + " " + k, all.getProperty(k, "").trim().isEmpty());
            for (String t : Find.TAGS) assertFalse(lang + " " + t, all.getProperty("community.tag." + t, "").trim().isEmpty());
            for (String t : Find.SKIN_TAGS) assertFalse(lang + " " + t, all.getProperty("skinCatalog.cat." + t, "").trim().isEmpty());
            for (String f : new String[]{Find.MC, Find.LOADER, Find.TAG, Find.PACK, "all"}) {
                assertFalse(lang + " " + f, all.getProperty("community.filter." + f, "").trim().isEmpty());
            }
            for (String s : new String[]{"sort." + Find.ALL, "from." + Find.FRIENDS, "from." + Find.LIKED, "none." + Find.FRIENDS, "none." + Find.LIKED}) {
                assertFalse(lang + " " + s, all.getProperty("community.hub." + s, "").trim().isEmpty());
            }
            for (String b : Forum.BOARDS) assertFalse(lang + " " + b, all.getProperty("community.forum.board." + b, "").trim().isEmpty());
            assertTrue(lang + ": двічі " + twice, twice.isEmpty());
        }
    }
}
