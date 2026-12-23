/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** 22.12.2026: каталог MineMev без мережі: розбір відповідей, адреси, пошук українською, версії. */
public class MineMevTest {

    private static JsonNode json(String s) throws IOException {
        return new ObjectMapper().readTree(s.replace('`', '"'));
    }

    @Test
    public void ukrainianQueryBecomesEnglish() {
        assertEquals("iron farm", MineMev.english("Залізна ферма"));
        assertEquals("farm iron", MineMev.english("ферма заліза"));
        assertEquals("medieval house", MineMev.english("середньовічний будинок"));
        assertEquals("storage sorter", MineMev.english("сховище з сортуванням"));
        assertEquals("tank", MineMev.english("танк"));
        assertEquals("castle", MineMev.english("замок"));
        assertEquals("cherry house", MineMev.english("cherry house"));
        assertEquals("", MineMev.english(null));
        assertEquals("єнот", MineMev.english("єнот"));
    }

    @Test
    public void versions() {
        assertEquals("1.21", MineMev.family("1.21.1"));
        assertEquals("26.", MineMev.family("26.4"));
        assertEquals("", MineMev.family(null));
        assertEquals("1.16.5 - 1.21.4", MineMev.range(Arrays.asList("1.21.4", "1.16.5", "1.20", "snapshot")));
        assertEquals("1.20", MineMev.range(Arrays.asList("1.20")));
        assertEquals("", MineMev.range(Arrays.asList("any")));
        assertEquals("1.17 - 26.x", MineMev.range(Arrays.asList("26.x", "1.17.x", "1.21.x")));
    }

    @Test
    public void onlyPublicHttpsAddresses() {
        assertTrue(MineMev.safe("https://cdn.minemev.com/a/b.litematic?x=1"));
        for (String bad : new String[]{"http://minemev.com/a", "https://localhost/a", "https://127.0.0.1/a", "https://192.168.0.1/a", "https://[::1]/a",
                "https://minemev.com:8443/a", "https://u:p@minemev.com/a", "https://router.lan/a", "file:///C:/a", "", "x"}) {
            assertFalse(bad, MineMev.safe(bad));
        }
    }

    @Test
    public void filesKeepOnlySchematics() throws Exception {
        List<MineMev.Item> l = MineMev.files(json("["
                + "{`default_file_name`:`Farm.litematic`,`file`:`https://c.minemev.com/1`,`file_size`:10,`file_type`:`stack_structure`,`versions`:[`1.20`,`1.21`]},"
                + "{`default_file_name`:`All`,`file`:`https://c.minemev.com/2.zip`,`file_size`:10,`file_type`:`zip`},"
                + "{`default_file_name`:`Moss.zip`,`file`:`https://c.minemev.com/7`,`file_size`:10,`file_type`:`litematic`},"
                + "{`default_file_name`:`House`,`file`:`https://c.minemev.com/3.SCHEM?t=1`,`file_size`:10,`file_type`:`x`},"
                + "{`default_file_name`:`Big.nbt`,`file`:`https://c.minemev.com/4`,`file_size`:99999999,`file_type`:`nbt`},"
                + "{`default_file_name`:`Evil.nbt`,`file`:`http://10.0.0.1/5`,`file_size`:1,`file_type`:`nbt`}]"));
        assertEquals(2, l.size());
        assertEquals("Farm", l.get(0).name);
        assertEquals("litematic", l.get(0).format);
        assertEquals("1.20 - 1.21", l.get(0).versions);
        assertEquals("schem", l.get(1).format);
    }

    @Test
    public void popularPageIsOrderedAndSkipsBroken() throws Exception {
        MineMev.Page p = MineMev.page(json("{`total_items`:41,`total_pages`:3,`posts`:["
                + "{`uuid`:`a`,`post_name`:`A`,`downloads`:0,`vendor`:`redenmc`},{`uuid`:`b`,`post_name`:`B`,`downloads`:7,`images`:[`http://x.y/z.png`]},"
                + "{`uuid`:``,`post_name`:`C`}]}"), MineMev.Sort.POPULAR, 3);
        assertEquals("b", p.posts.get(0).id);
        assertNull(p.posts.get(0).picture);
        assertEquals("mm-redenmc-a", p.posts.get(1).key());
        assertEquals(2, p.posts.size());
        assertEquals(41, p.total);
        assertFalse(p.more);
    }

    @Test
    public void titlesWithAllWordsGoFirst() throws Exception {
        List<MineMev.Post> l = MineMev.page(json("{`posts`:[{`uuid`:`a`,`post_name`:`Bone Meal Farm`,`downloads`:9},{`uuid`:`b`,`post_name`:`4-Core Iron Farm`,`downloads`:5},"
                + "{`uuid`:`c`,`post_name`:`Iron farm`,`downloads`:7}]}"), MineMev.Sort.POPULAR, 1).posts;
        MineMev.namedFirst(l, "farm iron");
        assertEquals("c", l.get(0).id);
        assertEquals("b", l.get(1).id);
        assertEquals("a", l.get(2).id);
    }

    @Test
    public void modExistsForGame() {
        assertTrue(SchemInstall.works("fabric", "1.21.1"));
        assertTrue(SchemInstall.works("quilt", "1.14"));
        assertTrue(SchemInstall.works("neoforge", "26.2"));
        assertTrue(SchemInstall.works("forge", "1.12.2"));
        assertTrue(SchemInstall.works("forge", "1.20.1"));
        assertFalse(SchemInstall.works("forge", "1.7.10"));
        assertFalse(SchemInstall.works("forge", "1.21.1"));
        assertFalse(SchemInstall.works("fabric", null));
        assertFalse(SchemInstall.works("", "1.21.1"));
    }
}
