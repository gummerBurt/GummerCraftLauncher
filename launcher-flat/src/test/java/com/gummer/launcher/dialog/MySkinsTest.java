package com.gummer.launcher.dialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** 27.12.2026: «Мої скіни»: зберігання, повтори, порядок, руки, чужі файли в теці. */
public class MySkinsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static int[] skin(int color) {
        int[] p = new int[64 * 64];
        Arrays.fill(p, color);
        return p;
    }

    private static void at(File f, long ms) {
        assertTrue(f.setLastModified(ms));
    }

    @Test
    public void keepsOnceAndNewestFirst() throws Exception {
        File base = tmp.getRoot();
        assertTrue(MySkins.list(base).isEmpty());
        assertTrue(MySkins.add(base, skin(0xFFE02020), false));
        assertTrue(MySkins.add(base, skin(0xFF2020E0), false)); // та сама секунда: інша назва
        assertEquals(2, MySkins.list(base).size());
        for (MySkins.Skin s : MySkins.list(base)) at(s.file, s.px[0] == 0xFFE02020 ? 1_000_000_000_000L : 1_100_000_000_000L);
        assertEquals(0xFF2020E0, MySkins.list(base).get(0).px[0]);
        assertFalse(MySkins.add(base, skin(0xFFE02020), false)); // такий вже є: стає першим
        List<MySkins.Skin> l = MySkins.list(base);
        assertEquals(2, l.size());
        assertEquals(0xFFE02020, l.get(0).px[0]);
    }

    @Test
    public void armsStay() throws Exception {
        File base = tmp.getRoot();
        assertTrue(MySkins.add(base, skin(0xFF30A030), true));
        assertTrue(MySkins.add(base, skin(0xFF30A030), false)); // той самий малюнок з іншими руками це інший скін
        int slim = 0;
        for (MySkins.Skin s : MySkins.list(base)) if (s.slim) slim++;
        assertEquals(1, slim);
        for (String n : MySkins.dir(base).list()) assertTrue(n, n.endsWith(".png"));
    }

    @Test
    public void foreignFiles() throws Exception {
        File base = tmp.getRoot(), d = MySkins.dir(base);
        assertTrue(d.mkdirs());
        Files.write(new File(d, "нотатки.txt").toPath(), new byte[10]);
        Files.write(new File(d, "битий.png").toPath(), new byte[100]);
        ImageIO.write(new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB), "png", new File(d, "фото.png"));
        ImageIO.write(SkinModel.image(skin(0xFF808080)), "png", new File(d, "мій лицар.png"));
        List<MySkins.Skin> l = MySkins.list(base);
        assertEquals(1, l.size());
        assertEquals("мій лицар.png", l.get(0).file.getName());

        File old = tmp.newFile("old.png"); // 64x32
        BufferedImage b = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) b.setRGB(x, y, 0xFF404040);
        ImageIO.write(b, "png", old);
        assertEquals(Boolean.TRUE, MySkins.addFile(base, old));
        assertEquals(Boolean.FALSE, MySkins.addFile(base, old));
        assertNull(MySkins.addFile(base, new File(d, "фото.png")));
        assertNull(MySkins.addFile(base, new File(d, "битий.png")));
        assertEquals(2, MySkins.list(base).size());
    }
}
