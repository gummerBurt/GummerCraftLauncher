package com.gummer.launcher.curseforge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.PackCatalog;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: версії гри шейдера чи ресурспака з CurseForge: найновіший файл на кожну гру, з модлоадером чи без нього. */
public class PackVersionsTest {

    private static String latest(String game, String loader, int file) {
        return "{\"game\":\"" + game + "\",\"loader\":\"" + loader + "\",\"file\":" + file + "}";
    }

    @Test
    public void oneVersionPerFile() throws Exception {
        List<ModrinthBrowse.PackVersion> l = CurseBrowse.packVersions(new ObjectMapper().readTree("[" + String.join(",",
                latest("1.21.1", "", 5), latest("1.21.1", "iris", 5), latest("1.20.1", "", 5), latest("1.8.9", "", 2), latest("24w14a", "", 9)) + "]"));
        assertEquals(2, l.size());
        assertEquals(Arrays.asList("1.21.1", "1.20.1"), l.get(0).games);
        assertTrue(PackCatalog.fits(l, "1.8.9"));
        assertFalse(PackCatalog.fits(l, "24w14a"));
    }
}
