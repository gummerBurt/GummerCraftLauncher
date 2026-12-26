package com.gummer.launcher.curseforge;

import com.gummer.launcher.manage.ModrinthBrowse;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026, тікет #669: e4all-neoforge-2.3.0.jar прибрано з CurseForge, а запис про нього і файл для Android лишились. */
public class GoneFileTest {

    @Test
    public void removedFileIsNotANetworkError() {
        String url = " for https://edge.forgecdn.net/files/9346/444/e4all-neoforge-2.3.0.jar";
        for (int code : new int[]{403, 404, 410}) {
            assertTrue(CurseForge.gone(new IOException("Did not get expected response code, got " + code + url)));
        }
        assertFalse(CurseForge.gone(new IOException("Did not get expected response code, got 503" + url)));
        assertFalse(CurseForge.gone(new IOException("Did not get expected response code, got 429" + url)));
        assertFalse(CurseForge.gone(new java.net.SocketTimeoutException("Read timed out")));
        assertFalse(CurseForge.gone(new IOException()));
    }

    @Test
    public void androidFileIsNotForThePc() {
        ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
        h.slug = "e4all";
        assertTrue(CurseBrowse.knownBad(h, "e4all-neoforge-2.3.0-android.jar", "1.21.1", "neoforge"));
        assertFalse(CurseBrowse.knownBad(h, "e4all-neoforge-2.3.0.jar", "1.21.1", "neoforge"));
        assertFalse(CurseBrowse.knownBad(h, "androidcraft-1.0.0.jar", "1.21.1", "neoforge"));
    }
}
