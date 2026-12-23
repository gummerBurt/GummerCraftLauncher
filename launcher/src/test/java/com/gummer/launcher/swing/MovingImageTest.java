/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** Анімовані картинки редактора інтерфейсу: кадри складаються правильно, а межі не дають з'їсти пам'ять. */
public class MovingImageTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    /** Кадр: колір, місце, розмір, затримка в сотих і що робити після нього. */
    private static final class F {
        final Color c;
        final int x, y, s, delay;
        final String after;

        F(Color c, int x, int y, int s, int delay, String after) {
            this.c = c;
            this.x = x;
            this.y = y;
            this.s = s;
            this.delay = delay;
            this.after = after;
        }
    }

    private File gif(String name, F... frames) throws Exception {
        File f = new File(dir.getRoot(), name);
        ImageWriter w = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(f)) {
            w.setOutput(out);
            w.prepareWriteSequence(null);
            for (F k : frames) {
                BufferedImage img = new BufferedImage(k.s, k.s, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = img.createGraphics();
                g.setColor(k.c);
                g.fillRect(0, 0, k.s, k.s);
                g.dispose();
                IIOMetadata m = w.getDefaultImageMetadata(new ImageTypeSpecifier(img), null);
                IIOMetadataNode root = new IIOMetadataNode("javax_imageio_gif_image_1.0"), d = new IIOMetadataNode("ImageDescriptor"),
                        c = new IIOMetadataNode("GraphicControlExtension");
                d.setAttribute("imageLeftPosition", "" + k.x);
                d.setAttribute("imageTopPosition", "" + k.y);
                d.setAttribute("imageWidth", "" + k.s);
                d.setAttribute("imageHeight", "" + k.s);
                d.setAttribute("interlaceFlag", "FALSE");
                c.setAttribute("disposalMethod", k.after);
                c.setAttribute("userInputFlag", "FALSE");
                c.setAttribute("transparentColorFlag", "FALSE");
                c.setAttribute("transparentColorIndex", "0");
                c.setAttribute("delayTime", "" + k.delay);
                root.appendChild(d);
                root.appendChild(c);
                m.mergeTree("javax_imageio_gif_image_1.0", root);
                w.writeToSequence(new IIOImage(img, null, m), null);
            }
            w.endWriteSequence();
        } finally {
            w.dispose();
        }
        return f;
    }

    private static void at(Color want, BufferedImage img, int x, int y) {
        int got = img.getRGB(x, y);
        if (want == null) assertEquals("прозоро", 0, got >>> 24);
        else assertEquals(Integer.toHexString(want.getRGB()), Integer.toHexString(got));
    }

    @Test
    public void framesAreComposedOnTheCanvas() throws Exception {
        File f = gif("a.gif", new F(Color.RED, 0, 0, 40, 20, "doNotDispose"), new F(Color.GREEN, 10, 10, 10, 20, "restoreToPrevious"),
                new F(Color.BLUE, 20, 20, 10, 30, "restoreToBackgroundColor"), new F(Color.WHITE, 0, 0, 5, 10, "none"));
        assertTrue(MovingImage.animated(f));
        assertTrue(MovingImage.animated(Files.readAllBytes(f.toPath())));
        MovingImage.Reel r = MovingImage.decode(f, MovingImage.FRAMES, 640);
        assertArrayEquals(new int[]{200, 400, 700, 800}, r.ends);
        at(Color.RED, r.frames[0], 12, 12);
        at(Color.GREEN, r.frames[1], 12, 12);
        at(Color.RED, r.frames[1], 30, 30);
        at(Color.RED, r.frames[2], 12, 12); // «попередній» повернувся
        at(Color.BLUE, r.frames[2], 25, 25);
        at(null, r.frames[3], 25, 25); // місце синього стерто
        at(Color.WHITE, r.frames[3], 2, 2);
        assertEquals(0, r.at(0));
        assertEquals(1, r.at(200));
        assertEquals(3, r.at(799));
        assertEquals(0, r.at(800)); // по колу
    }

    @Test
    public void ordinaryPicturesStayStill() throws Exception {
        File one = gif("one.gif", new F(Color.RED, 0, 0, 20, 10, "none"));
        assertFalse(MovingImage.animated(one));
        assertNull(MovingImage.open(one));
        File png = new File(dir.getRoot(), "a.gif");
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", png);
        assertFalse(MovingImage.animated(png));
        File bad = new File(dir.getRoot(), "bad.gif");
        Files.write(bad.toPath(), new byte[]{'G', 'I', 'F', '8', '9', 'a', 1, 2, 3});
        assertFalse(MovingImage.animated(bad));
        assertFalse(MovingImage.animated(new File(dir.getRoot(), "немає.gif")));
        BufferedImage plain = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        assertSame(plain, MovingImage.now(plain));
    }

    @Test
    public void fastAndLongAnimationsAreThinnedButKeepTheirTime() {
        int[] fast = new int[100]; // 50 кадрів на секунду, 2 с
        for (int i = 0; i < fast.length; i++) fast[i] = (i + 1) * 20;
        int n = count(MovingImage.keep(fast, MovingImage.FRAMES));
        assertTrue("кадрів " + n, n >= 28 && n <= 31);
        int[] slow = {500, 1000, 1500};
        assertEquals(3, count(MovingImage.keep(slow, MovingImage.FRAMES)));
        int[] ten = new int[40]; // 10 кадрів на секунду: усі
        for (int i = 0; i < ten.length; i++) ten[i] = (i + 1) * 100;
        assertEquals(40, count(MovingImage.keep(ten, MovingImage.FRAMES)));
        int[] film = new int[1000];
        for (int i = 0; i < film.length; i++) film[i] = (i + 1) * 100;
        assertTrue(count(MovingImage.keep(film, MovingImage.FRAMES)) <= MovingImage.FRAMES);
    }

    @Test
    public void theFirstFrameIsThePictureAndTheRestLoadsLater() throws Exception {
        MovingImage m = MovingImage.open(gif("b.gif", new F(Color.RED, 0, 0, 900, 10, "none"), new F(Color.BLUE, 0, 0, 900, 10, "none")));
        assertNotNull(m);
        assertEquals(640, m.getWidth()); // велике зменшується
        at(Color.RED, m, 5, 5);
        for (int i = 0; i < 200 && m.frame() < 0; i++) Thread.sleep(20);
        assertTrue(m.frame() >= 0);
        assertTrue(m.left() > 0 && m.left() <= 100);
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        for (int i = 0; i < 100; i++) {
            seen.add(MovingImage.now(m).getRGB(5, 5));
            Thread.sleep(5);
        }
        assertEquals(2, seen.size());
        MovingImage.trim();
        assertEquals(-1, m.frame()); // почалась гра: кадрів немає, наступний показ читає їх знову
        assertSame(m, MovingImage.now(m).getWidth() == 640 ? m : null);
    }

    /** 22.12.2026: кадри займають стільки, скільки треба для показу, інакше на всі кнопки інтерфейсу пам'яті не вистачало. */
    @Test
    public void framesAreAsBigAsThePictureIsDrawn() throws Exception {
        MovingImage m = MovingImage.open(gif("size.gif", new F(Color.RED, 0, 0, 900, 10, "none"), new F(Color.BLUE, 0, 0, 900, 10, "none")));
        int small = widthOfFrames(m, 80);
        assertTrue("" + small, small >= 80 && small <= 110);
        int big = widthOfFrames(m, 300); // збільшили кнопку: кадри більші
        assertTrue("" + big, big >= 300 && big <= 400);
        assertEquals(big, widthOfFrames(m, 80)); // та сама картинка ще й на меншій кнопці: не менше
    }

    private static int widthOfFrames(MovingImage m, int w) throws Exception {
        int h = Math.max(1, m.getHeight() * w / m.getWidth()), got = 0;
        for (int i = 0; i < 200; i++) {
            MovingImage.frameFor(m, w, h);
            got = m.frame() < 0 ? 0 : MovingImage.now(m).getWidth();
            if (got >= w) break;
            Thread.sleep(20);
        }
        return got;
    }

    private static int count(boolean[] k) {
        int n = 0;
        for (boolean b : k) if (b) n++;
        return n;
    }
}
