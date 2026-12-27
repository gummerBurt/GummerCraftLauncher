package com.gummer.launcher.dialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

/** 24.12.2026: малювалка скіна і фігурка: розкладка скіна, дзеркало, руки, пензель, відкат, чернетка. */
public class SkinPaintTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final int RED = 0xFFE02020;

    private static SkinModel.Face front(int part, boolean over) {
        for (SkinModel.Face f : SkinModel.faces(false)) {
            if (f.part == part && f.over == over && f.w == (part == SkinModel.HEAD || part == SkinModel.BODY ? 8 : 4) && f.x == (over ? overX(part) : baseX(part))) return f;
        }
        throw new AssertionError("no face " + part);
    }

    private static int baseX(int part) {
        return part == SkinModel.HEAD ? 8 : 20;
    }

    private static int overX(int part) {
        return part == SkinModel.HEAD ? 40 : 20;
    }

    @Test
    public void facesNeverShareAPixel() {
        for (boolean slim : new boolean[]{false, true}) {
            Set<Integer> seen = new HashSet<Integer>();
            for (SkinModel.Face f : SkinModel.faces(slim)) {
                for (int y = f.y; y < f.y + f.h; y++) for (int x = f.x; x < f.x + f.w; x++) assertTrue(x < 64 && y < 64 && seen.add(y * 64 + x));
            }
            // голова 384, тулуб 352, ноги 2 x 224, руки 2 x 224 чи 2 x 192; усе двічі, бо шарів два
            assertEquals(2 * (384 + 352 + 448 + (slim ? 384 : 448)), seen.size());
        }
    }

    @Test
    public void mirrorIsItsOwnReverseAndStaysOnTheLayer() {
        for (boolean slim : new boolean[]{false, true}) {
            for (SkinModel.Face f : SkinModel.faces(slim)) {
                for (int y = f.y; y < f.y + f.h; y++) {
                    for (int x = f.x; x < f.x + f.w; x++) {
                        int i = y * 64 + x, m = SkinModel.mirror(i, slim);
                        assertEquals(i, SkinModel.mirror(m, slim));
                        assertEquals(f.over, SkinModel.faceOf(m, slim).over);
                    }
                }
            }
        }
        assertEquals(8 * 64 + 15, SkinModel.mirror(8 * 64 + 8, false)); // край обличчя -> інший край
    }

    @Test
    public void oldSkinsAreAccepted() {
        BufferedImage old = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) old.setRGB(x, y, 0xFF808080);
        int[] p = SkinModel.pixels(old);
        assertEquals(SkinModel.N, p.length);
        assertTrue(SkinModel.whole(p)); // ліва рука і нога з'явились
        assertNull(SkinModel.pixels(new BufferedImage(50, 50, BufferedImage.TYPE_INT_ARGB)));
        assertFalse(SkinModel.whole(new int[SkinModel.N]));
        assertFalse(SkinModel.whole(null));
    }

    @Test
    public void slimArmsAndBackKeepTheSkinWhole() {
        SkinCanvas c = new SkinCanvas(SkinCanvas.blank(), false);
        int[] was = c.px.clone();
        c.arms(true);
        assertTrue(c.slim);
        assertTrue(SkinModel.whole(c.px));
        assertTrue(SkinRender.looksSlim(SkinModel.image(c.px)));
        c.undo();
        assertFalse(c.slim);
        assertArrayEquals(was, c.px);
    }

    @Test
    public void strokeIsOneUndoStep() {
        SkinCanvas c = new SkinCanvas(SkinCanvas.blank(), false);
        int[] was = c.px.clone();
        int at = 24 * 64 + 21;
        c.begin();
        c.paint(at, 1, true, RED);
        c.paint(at + 64, 1, true, RED);
        c.end();
        assertEquals(RED, c.px[at]);
        assertEquals(RED, c.px[SkinModel.mirror(at, false)]);
        int[] now = c.px.clone();
        c.undo();
        assertArrayEquals(was, c.px);
        assertFalse(c.canUndo());
        c.redo();
        assertArrayEquals(now, c.px);
        c.begin();
        c.end(); // нічого не змінено: зайвого кроку немає
        c.undo();
        assertFalse(c.canUndo());
    }

    @Test
    public void fillStaysOnItsFaceAndEraserNeverHolesTheBody() {
        SkinCanvas c = new SkinCanvas(SkinCanvas.blank(), false);
        SkinModel.Face f = front(SkinModel.BODY, false);
        c.begin();
        c.fill(f.y * 64 + f.x, false, RED);
        c.end();
        int n = 0;
        for (int p : c.px) if (p == RED) n++;
        assertEquals(f.w * f.h, n);
        c.begin();
        c.erase(f.y * 64 + f.x, 3, false);
        c.end();
        for (int y = f.y; y < f.y + f.h; y++) for (int x = f.x; x < f.x + f.w; x++) assertEquals(255, c.px[y * 64 + x] >>> 24);
        SkinModel.Face o = front(SkinModel.HEAD, true);
        int i = (o.y + 3) * 64 + o.x + 3;
        c.begin();
        c.paint(i, 1, false, RED);
        c.erase(i, 1, false);
        c.end();
        assertEquals(0, c.px[i] >>> 24); // верхній шар стирається до прозорого
    }

    @Test
    public void colorsAreDistinct() {
        int[] p = SkinCanvas.blank();
        SkinModel.Face f = front(SkinModel.BODY, false);
        for (int i = 0; i < 8; i++) p[f.y * 64 + f.x + i] = 0xFF000000 | 0x202020 + i * 0x010101;
        int near = 0;
        for (int c : new SkinCanvas(p, false).colors(20)) if ((c & 0xFF) < 0x30) near++;
        assertEquals(1, near);
    }

    @Test
    public void pngForTheGameHasNoHolesInTheBody() throws Exception {
        int[] p = SkinCanvas.blank();
        p[20 * 64 + 20] = 0;
        int[] back = SkinCatalogWindow.pixels(SkinPaint.png(p));
        assertEquals(255, back[20 * 64 + 20] >>> 24);
        assertEquals(0, back[8 * 64 + 40] >>> 24);
        assertEquals(p[8 * 64 + 8], back[8 * 64 + 8]);
    }

    @Test
    public void draftSurvivesAndSwitchesArms() throws Exception {
        SkinPaint.Drafts d = new SkinPaint.Drafts(tmp.getRoot(), "gummercraft");
        assertNull(d.read());
        int[] p = SkinCanvas.blank();
        d.write(p, false);
        assertFalse(d.read().slim);
        assertTrue(Arrays.equals(p, d.read().px));
        d.write(p, true);
        assertTrue(d.read().slim);
        assertEquals(1, new java.io.File(tmp.getRoot(), "skin-drafts").list().length);
        assertNull(new SkinPaint.Drafts(tmp.getRoot(), "staldayz").read()); // кожен сервер має свою
        d.drop();
        assertNull(d.read());
    }

    /** 27.12.2026: намальоване лише на верхньому шарі не «порожнє місце»; справді порожня частина не проходить. */
    @Test
    public void skinDrawnOnTheOuterLayerIsWhole() {
        int[] p = SkinCanvas.blank();
        assertTrue(SkinModel.whole(p));
        for (int y = 8; y < 16; y++) for (int x = 8; x < 16; x++) {
            p[y * 64 + x + 32] = p[y * 64 + x];
            p[y * 64 + x] = 0;
        }
        assertTrue(SkinModel.whole(p));
        for (int y = 8; y < 16; y++) for (int x = 40; x < 48; x++) p[y * 64 + x] = 0;
        assertFalse(SkinModel.whole(p));
    }
}
