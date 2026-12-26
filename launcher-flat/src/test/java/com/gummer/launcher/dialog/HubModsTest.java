package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Hub;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: клік по моду в списку модів збірки гравця веде на його сторінку. */
public class HubModsTest {

    @Test
    public void pageOfAMod() {
        assertEquals("https://modrinth.com/mod/AANobbMI", HubMods.page(new Hub.Mod("Sodium", "AANobbMI", 0)));
        assertEquals("https://www.curseforge.com/projects/238222", HubMods.page(new Hub.Mod("JEI", null, 238222)));
        assertNull("лише файл у збірці", HubMods.page(new Hub.Mod("my-mod", null, 0)));
        assertNull("в адресу йде лише номер проєкту", HubMods.page(new Hub.Mod("x", "../evil?u=1", 0)));
        assertFalse(HubMods.pages(Arrays.asList(new Hub.Mod("my-mod", null, 0))));
    }

    @Test
    public void searchStillFindsByName() {
        assertTrue(HubMods.any(Arrays.asList(new Hub.Mod("Just Enough Items (JEI)", null, 238222)), "jei"));
        assertFalse(HubMods.any(Arrays.asList(new Hub.Mod("Sodium", "AANobbMI", 0)), "iris"));
    }
}
