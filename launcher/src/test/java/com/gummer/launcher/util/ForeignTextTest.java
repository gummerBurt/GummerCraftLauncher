package com.gummer.launcher.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.common.io.Files;
import com.skcraft.launcher.install.ZipExtract;
import com.skcraft.launcher.swing.SwingHelper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JLabel;
import java.io.File;
import java.io.FileOutputStream;
import java.net.URI;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** 27.12.2026 (аудит безпеки): чужі назви не малюються як веб-сторінка, архів не пише поза своєю текою. */
public class ForeignTextTest {

    private static final String BAD = "<html><img src='http://127.0.0.1:1/x.png'>Sodium";

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    /** Чи малював би Swing цей підпис як веб-сторінку. */
    private static boolean page(String text) {
        return new JLabel(text).getClientProperty("html") != null;
    }

    @Test
    public void labelStaysText() {
        assertTrue(page(BAD)); // саме це й робив Swing
        assertFalse(page(Json.noHtml(BAD)));
        assertFalse(page(Json.noHtml("<HtMl>" + BAD)));
        assertFalse(page(Json.noHtml("<ht<html>ml><b>x")));
        assertFalse(Json.noHtml("рядок\n<html>другий").contains("<html>"));
        assertEquals("Better <MC> & Co", Json.noHtml("Better <MC> & Co"));
        assertNull(Json.noHtml((String) null));
    }

    @Test
    public void wholeAnswer() throws Exception {
        JsonNode n = Json.newMapper().readTree("{\"a\":[{\"title\":\"\\u003chtml>x\",\"n\":5,\"z\":null}],\"b\":\"<html>\",\"c\":\"ok\"}");
        assertSame(n, Json.noHtml(n));
        assertEquals("{\"a\":[{\"title\":\"x\",\"n\":5,\"z\":null}],\"b\":\"\",\"c\":\"ok\"}", n.toString());
    }

    @Test
    public void onlyWebPagesOpen() throws Exception {
        // нічого не запускається і нічого не падає: на машині збірки браузера може не бути
        for (String u : new String[]{"file:///C:/Windows/System32/calc.exe", "file://server/share/a.jar", "ms-settings:about", "relative"})
            SwingHelper.openURL(new URI(u));
    }

    @Test
    public void archiveStaysInItsFolder() throws Exception {
        File dir = tmp.getRoot();
        File zip = new File(dir, "a.zip"), to = new File(dir, "out/natives");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip))) {
            z.putNextEntry(new ZipEntry("lib/ok.dll"));
            z.write(1);
            z.putNextEntry(new ZipEntry("../../evil.txt"));
            z.write(1);
        }
        String why = null;
        try {
            new ZipExtract(Files.asByteSource(zip), to).run();
        } catch (RuntimeException e) {
            why = e.getMessage();
        }
        assertTrue(String.valueOf(why), why != null && why.contains("Bad path"));
        assertTrue(new File(to, "lib/ok.dll").isFile());
        assertFalse(new File(dir, "evil.txt").exists());
    }
}
