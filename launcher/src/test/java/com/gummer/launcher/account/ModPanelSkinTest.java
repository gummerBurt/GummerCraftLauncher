/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.junit.Assert.*;

/** 28.12.2026: відповідь {@code mod_skin} (launcherModSkin.php) для вкладки «Скін» сторінки модератора. */
public class ModPanelSkinTest {

    private static ModPanel.Skins read(String json) throws Exception {
        return new ModPanel.Skins(new ObjectMapper().readTree(json.replace('\'', '"')));
    }

    @Test
    public void bothServers() throws Exception {
        ModPanel.Skins s = read("{'ok':true,'nick':'Bad','skins':[{'srv':'gc','tex':'aa','slim':true,'back':false,'by':'','at':0},"
                + "{'srv':'dz','tex':'','slim':false,'back':true,'by':'Mod','at':5}]}");
        assertEquals("Bad", s.nick);
        assertEquals(2, s.skins.size());
        assertTrue(s.skins.get(0).slim);
        assertFalse(s.skins.get(0).back);
        assertEquals("", s.skins.get(1).tex);
        assertTrue(s.skins.get(1).back);
        assertEquals("Mod", s.skins.get(1).by);
    }

    @Test
    public void emptyAnswer() throws Exception {
        assertTrue(read("{}").skins.isEmpty());
    }
}
