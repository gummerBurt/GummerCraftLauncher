package com.gummer.launcher.prefs;

import org.junit.Test;

import java.awt.Dimension;
import java.awt.Rectangle;

import static org.junit.Assert.*;

/** 16.12.2026: редактор інтерфейсу, розкладка гравця. Без LauncherPrefs.init: лише в пам'яті. */
public class UiLayoutTest {

    private static final Rectangle FULL = new Rectangle(300, 0, 1620, 1000); // на весь екран, бокове меню 300
    private static final Rectangle WINDOW = new Rectangle(220, 0, 974, 700); // найменше вікно

    @Test
    public void cornerStaysCorner() {
        Dimension size = new Dimension(200, 80);
        // гравець поставив блок у правий нижній кут на весь екран, 20 px від країв
        Rectangle put = new Rectangle(FULL.x + FULL.width - 220, FULL.height - 100, 200, 80);
        UiLayout.Spot s = UiLayout.spotOf(put, FULL, 1.0);
        assertEquals(1.0, s.ax, 0);
        assertEquals(1.0, s.ay, 0);
        assertEquals(put, UiLayout.place(s, size, FULL, 1.0));
        // у вікні він теж за 20 px від правого і нижнього краю
        Rectangle w = UiLayout.place(s, size, WINDOW, 1.0);
        assertEquals(WINDOW.x + WINDOW.width - 220, w.x);
        assertEquals(WINDOW.height - 100, w.y);
        // з множником масштабу 1.2 відстань теж більша
        Rectangle z = UiLayout.place(s, size, FULL, 1.2);
        assertEquals(FULL.x + FULL.width - 24 - 200, z.x);
    }

    @Test
    public void centerAndLeft() {
        Dimension size = new Dimension(100, 40);
        Rectangle put = new Rectangle((int) FULL.getCenterX() - 50 + 30, 10, 100, 40);
        UiLayout.Spot s = UiLayout.spotOf(put, FULL, 1.0);
        assertEquals(0.5, s.ax, 0);
        assertEquals(0.0, s.ay, 0);
        Rectangle w = UiLayout.place(s, size, WINDOW, 1.0);
        // 18.12.2026: 30 px правіше центру на весь екран це та сама частка сцени у вікні
        assertEquals((int) Math.round(WINDOW.getCenterX() + 30.0 / FULL.width * WINDOW.width - 50), w.x);
        assertEquals(10, w.y);
        UiLayout.Spot left = UiLayout.spotOf(new Rectangle(FULL.x + 5, 500, 100, 40), FULL, 1.0);
        assertEquals(0.0, left.ax, 0);
        assertEquals(0.5, left.ay, 0);
    }

    /** 18.12.2026 (гаммер: картинка з лівої половини на весь екран у вікні стояла посередині). */
    @Test
    public void leftHalfStaysLeftHalf() {
        Dimension size = new Dimension(300, 200);
        Rectangle put = new Rectangle((int) (FULL.x + FULL.width * 0.25) - 150, 400, 300, 200);
        UiLayout.Spot s = UiLayout.spotOf(put, FULL, 1.0);
        assertEquals(0.5, s.ax, 0);
        assertEquals(put, UiLayout.place(s, size, FULL, 1.0));
        Rectangle w = UiLayout.place(s, size, WINDOW, 1.0);
        assertEquals(WINDOW.x + WINDOW.width * 0.25, w.getCenterX(), 2);
        // збереглося і прочиталося з тими самими частками
        UiLayout.Look l = new UiLayout.Look();
        l.blocks.put("pic", s);
        assertEquals(s, UiLayout.fromSnapshot(UiLayout.snapshot(l)).blocks.get("pic"));
    }

    /** 18.12.2026: кнопки, винесені разом біля центру, у вікні стоять так само поруч, а не розсипаються. */
    @Test
    public void groupKeepsSpacing() {
        Rectangle a = new Rectangle(900, 500, 120, 40), b = new Rectangle(1030, 500, 120, 40);
        Rectangle all = a.union(b);
        double[] an = UiLayout.anchorOf(all, FULL);
        UiLayout.Spot sa = UiLayout.spotOf(a, all, FULL, 1.0, an[0], an[1]);
        UiLayout.Spot sb = UiLayout.spotOf(b, all, FULL, 1.0, an[0], an[1]);
        Rectangle wa = UiLayout.place(sa, a.getSize(), WINDOW, 1.0), wb = UiLayout.place(sb, b.getSize(), WINDOW, 1.0);
        assertEquals(130, wb.x - wa.x);
        assertEquals(wa.y, wb.y);
        assertEquals(a, UiLayout.place(sa, a.getSize(), FULL, 1.0));
    }

    /** 18.12.2026: ряд біля лівого краю, третю кнопку поставили впритул: у вужчому вікні вона лишається поруч. */
    @Test
    public void neighborKeepsRow() {
        Rectangle wiki = new Rectangle(FULL.x + 100, FULL.y + FULL.height - 90, 90, 70);
        UiLayout.Spot sw = UiLayout.spotOf(wiki, FULL, 1.0);
        Rectangle support = new Rectangle(wiki.x + wiki.width + 10, FULL.y + FULL.height - 150, 170, 130);
        int i = UiLayout.neighbor(support, java.util.Collections.singletonList(wiki), 24);
        assertEquals(0, i);
        UiLayout.Spot ss = UiLayout.spotLike(support, sw, FULL, 1.0);
        Rectangle w2 = UiLayout.place(sw, wiki.getSize(), WINDOW, 1.0), s2 = UiLayout.place(ss, support.getSize(), WINDOW, 1.0);
        assertEquals(10, s2.x - (w2.x + w2.width));
        assertEquals(w2.y + w2.height, s2.y + s2.height);
        assertEquals(support, UiLayout.place(ss, support.getSize(), FULL, 1.0));
        // далеко від сусіда: сусіда немає
        assertEquals(-1, UiLayout.neighbor(new Rectangle(wiki.x + 400, wiki.y, 90, 70), java.util.Collections.singletonList(wiki), 24));
    }

    /** 18.12.2026: збільшене на весь екран у вікні меншає пропорційно, але не нижче звичайного; зменшене як є. */
    @Test
    public void bigStyleShrinksInWindow() {
        UiLayout.Style big = new UiLayout.Style(2.0, 15, -1).withBox(3.0, 1.2);
        UiLayout.Style f = UiLayout.fitStyle(big, 0.7);
        assertEquals(1.4, f.scale, 1e-9);
        assertEquals(2.1, f.w, 1e-9);
        assertEquals(1.0, f.h, 1e-9);
        assertEquals(15, f.angle, 1e-9);
        assertEquals(big, UiLayout.fitStyle(big, 1.0));
        UiLayout.Style small = new UiLayout.Style(0.6, 0, -1);
        assertEquals(0.6, UiLayout.fitStyle(small, 0.5).scale, 1e-9);
    }

    /** Старі збереження без fx, fy стоять, як стояли. */
    @Test
    public void oldSpotsUnchanged() {
        UiLayout.Spot old = new UiLayout.Spot(0.5, 0.5, 30, -20);
        Rectangle r = UiLayout.place(old, new Dimension(100, 40), WINDOW, 1.0);
        assertEquals((int) Math.round(WINDOW.getCenterX() + 30 - 50), r.x);
        assertEquals((int) Math.round(WINDOW.getCenterY() - 20 - 20), r.y);
    }

    @Test
    public void neverOutside() {
        // далеко від лівого краю на широкому екрані: у вузькому вікні впирається в правий край, а не вилазить
        UiLayout.Spot s = new UiLayout.Spot(0, 0, 1500, 2000);
        Rectangle r = UiLayout.place(s, new Dimension(120, 60), WINDOW, 1.0);
        assertTrue(WINDOW.contains(r));
        // блок більший за сцену: обрізаний до неї
        Rectangle big = UiLayout.place(new UiLayout.Spot(1, 1, 0, 0), new Dimension(5000, 5000), WINDOW, 1.0);
        assertEquals(WINDOW, big);
    }

    @Test
    public void avoidsOthers() {
        UiLayout.Spot bottom = new UiLayout.Spot(1, 1, 10, 10);
        Rectangle taken = new Rectangle(WINDOW.x + WINDOW.width - 300, WINDOW.height - 110, 300, 110);
        Rectangle r = UiLayout.place(bottom, new Dimension(200, 60), WINDOW, 1.0);
        Rectangle moved = UiLayout.avoid(r, WINDOW, UiLayout.list(taken), bottom, 6);
        assertFalse(moved.intersects(taken));
        assertTrue(moved.y + moved.height <= taken.y); // прив'язаний знизу йде вгору
        assertTrue(WINDOW.contains(moved));
        // вільно: не рухається
        assertSame(r, UiLayout.avoid(r, WINDOW, UiLayout.list(new Rectangle(0, 0, 10, 10)), bottom, 6));
    }

    @Test
    public void saveLoadRename() {
        LauncherPrefs.set(UiLayout.PREF, "");
        assertTrue(UiLayout.load("glass").isDefault());
        UiLayout.Look l = new UiLayout.Look();
        l.side = 1.25;
        l.blocks.put("account", new UiLayout.Spot(1, 0, 12, 8));
        l.setScene("Fabric 26.3", new double[]{0.1, -0.05, 1.2, 0.02, 0, 1.5});
        l.setScene("Чиста", UiLayout.plainScene()); // звичайне не пишеться
        UiLayout.save("glass", l);
        UiLayout.Look back = UiLayout.load("glass");
        assertEquals(1.25, back.side, 1e-9);
        assertEquals(new UiLayout.Spot(1, 0, 12, 8), back.blocks.get("account"));
        assertArrayEquals(new double[]{0.1, -0.05, 1.2, 0.02, 0, 1.5, 0, 0, 0, 1, 0}, back.scene("Fabric 26.3"), 1e-9);
        assertFalse(back.scenes.containsKey("Чиста"));
        assertTrue(UiLayout.load("classic").isDefault()); // вигляди окремо
        UiLayout.renamed("Fabric 26.3", "Fabric 26.4");
        assertTrue(UiLayout.isPlain(UiLayout.load("glass").scene("Fabric 26.3")));
        assertEquals(1.2, UiLayout.load("glass").scene("Fabric 26.4")[2], 1e-9);
        // за замовчуванням: запис вигляду зникає
        UiLayout.save("glass", new UiLayout.Look());
        assertTrue(UiLayout.load("glass").isDefault());
        assertEquals("", LauncherPrefs.getString(UiLayout.PREF, "x"));
    }

    @Test
    public void perBuildLooksPresetsAndMigration() {
        // 16.12.2026 ~22:15: у кожної збірки свій вигляд, спільна лише ширина бокового меню
        LauncherPrefs.set(UiLayout.PREF, "");
        UiLayout.Look a = new UiLayout.Look();
        a.side = 1.3;
        a.blocks.put("launch", new UiLayout.Spot(1, 1, 20, 20));
        a.setStyle("mods", UiLayout.PLAIN_STYLE.withColor(0xFF0000));
        double[] sc = UiLayout.plainScene();
        sc[UiLayout.SPLASH_SCALE] = 1.8;
        sc[UiLayout.SPLASH_ANGLE] = -30;
        a.setScene("A", sc);
        UiLayout.save("glass", "A", a);
        UiLayout.Look b = UiLayout.load("glass", "B");
        assertTrue(b.blocks.isEmpty());
        assertTrue(b.styles.isEmpty());
        assertEquals(1.3, b.side, 1e-9); // бокове меню одне
        UiLayout.Look back = UiLayout.load("glass", "A");
        assertEquals(new UiLayout.Spot(1, 1, 20, 20), back.blocks.get("launch"));
        assertEquals(1.8, back.scene("A")[UiLayout.SPLASH_SCALE], 1e-9);
        assertEquals(-30, back.scene("A")[UiLayout.SPLASH_ANGLE], 1e-9);
        assertTrue(UiLayout.load("classic", "A").blocks.isEmpty());
        // пресет: з A на B, сцена переходить на B, ширину меню не несе
        assertTrue(UiLayout.savePreset("glass", "  Мій\nпресет  ", back, "A"));
        assertEquals(java.util.Collections.singletonList("Мій пресет"), UiLayout.presets("glass"));
        UiLayout.Look p = UiLayout.loadPreset("glass", "Мій пресет", "B");
        assertEquals(0xFF0000, p.style("mods").color);
        assertEquals(1.8, p.scene("B")[UiLayout.SPLASH_SCALE], 1e-9);
        assertFalse(p.scenes.containsKey("A"));
        assertEquals(1.0, p.side, 1e-9);
        // перейменування збірки несе і її вигляд
        UiLayout.renamed("A", "A2");
        assertTrue(UiLayout.load("glass", "A").blocks.isEmpty());
        assertEquals(1.8, UiLayout.load("glass", "A2").scene("A2")[UiLayout.SPLASH_SCALE], 1e-9);
        assertNotNull(UiLayout.loadPreset("glass", "Мій пресет", "B")); // пресет не чіпається
        UiLayout.deletePreset("glass", "Мій пресет");
        assertTrue(UiLayout.presets("glass").isEmpty());
        // старий спільний вигляд: спільне до першої відкритої збірки і в пресет, сцена кожної збірки до неї
        LauncherPrefs.set(UiLayout.PREF, "{\"v\":1,\"glass\":{\"side\":1.2,\"blocks\":{\"wiki\":{\"ax\":0,\"ay\":0,\"x\":5,\"y\":6}},"
                + "\"scenes\":{\"X\":[0.1,0,1,0,0,1],\"Y\":[0,0,2,0,0,1]},\"texts\":{\"Y\":\"Привіт\"}}}");
        UiLayout.Look x = UiLayout.load("glass", "X");
        assertEquals(new UiLayout.Spot(0, 0, 5, 6), x.blocks.get("wiki"));
        assertEquals(0.1, x.scene("X")[0], 1e-9);
        assertEquals(1.2, x.side, 1e-9);
        UiLayout.Look y = UiLayout.load("glass", "Y");
        assertTrue(y.blocks.isEmpty());
        assertEquals(2, y.scene("Y")[2], 1e-9);
        assertEquals("Привіт", y.text("Y"));
        assertEquals(1, UiLayout.presets("glass").size());
        assertEquals(new UiLayout.Spot(0, 0, 5, 6), UiLayout.loadPreset("glass", UiLayout.presets("glass").get(0), "Z").blocks.get("wiki"));
        assertTrue(UiLayout.load("glass", "Z").blocks.isEmpty()); // міграція лише раз
        LauncherPrefs.set(UiLayout.PREF, "");
    }

    /** 18.12.2026: вигляд на весь екран і у вікні окремі; у вікно переноситься лише раз, збільшене меншає. */
    @Test
    public void fullAndWindowLooksIndependent() {
        LauncherPrefs.set(UiLayout.PREF, "");
        UiLayout.Look full = new UiLayout.Look();
        full.blocks.put("wiki", new UiLayout.Spot(0, 1, 100, 20));
        full.setStyle("launch", UiLayout.PLAIN_STYLE.withScale(2.0));
        UiLayout.save(UiLayout.modeLook("glass", false), "A", full);
        // перший раз у вікні: взято з повного екрана, збільшене поменшало, і вже записано як своє
        UiLayout.Look win = UiLayout.loadMode("glass", "A", true, 0.6);
        assertEquals(new UiLayout.Spot(0, 1, 100, 20), win.blocks.get("wiki"));
        assertEquals(1.2, win.style("launch").scale, 1e-9);
        assertTrue(UiLayout.hasMode("glass", "A", true));
        // далі незалежні: зміна на весь екран не йде у вікно
        full.blocks.put("wiki", new UiLayout.Spot(0, 1, 300, 20));
        UiLayout.save(UiLayout.modeLook("glass", false), "A", full);
        assertEquals(new UiLayout.Spot(0, 1, 100, 20), UiLayout.loadMode("glass", "A", true, 0.6).blocks.get("wiki"));
        assertEquals(new UiLayout.Spot(0, 1, 300, 20), UiLayout.loadMode("glass", "A", false, 1).blocks.get("wiki"));
        // звичайний вигляд у вікні лишається своїм і вдруге не переноситься
        UiLayout.save(UiLayout.modeLook("glass", true), "A", new UiLayout.Look());
        assertTrue(UiLayout.loadMode("glass", "A", true, 0.6).blocks.isEmpty());
        // інша збірка без свого ніде: нічого не переноситься
        assertFalse(UiLayout.hasMode("glass", "B", true));
        assertTrue(UiLayout.loadMode("glass", "B", true, 0.6).blocks.isEmpty());
        assertFalse(UiLayout.hasMode("glass", "B", true));
        // перейменування несе і вигляд у вікні
        UiLayout.Look w2 = new UiLayout.Look();
        w2.blocks.put("mods", new UiLayout.Spot(1, 1, 5, 5));
        UiLayout.save(UiLayout.modeLook("glass", true), "A", w2);
        UiLayout.renamed("A", "A2");
        assertEquals(new UiLayout.Spot(1, 1, 5, 5), UiLayout.loadMode("glass", "A2", true, 0.6).blocks.get("mods"));
        LauncherPrefs.set(UiLayout.PREF, "");
    }

    @Test
    public void brokenTextIsDefault() {
        assertTrue(UiLayout.parse("{не json", "glass").isDefault());
        UiLayout.Look l = UiLayout.parse("{\"glass\":{\"side\":9,\"blocks\":{\"a\":{\"x\":\"NaN\"},\"b\":5},"
                + "\"scenes\":{\"x\":[1,2],\"y\":[9,9,99,9,9,0]}}}", "glass");
        assertEquals(UiLayout.SIDE_MAX, l.side, 1e-9);
        assertTrue(l.blocks.isEmpty());
        assertArrayEquals(new double[]{1, 1, UiLayout.LOGO_MAX, 1, 1, 1, 0, 0, 0, 1, 0}, l.scene("y"), 1e-9);
        assertFalse(l.scenes.containsKey("x"));
    }

    @Test
    public void groupKeepsEdgeAnchor() {
        // 16.12.2026: верхній ряд Класики (праворуч угорі, ширший за третину сцени) прив'язаний до правого верхнього кута,
        // тож на вужчому вікні він їде цілим, а кнопки в ньому не розсипаються
        java.awt.Rectangle area = new java.awt.Rectangle(300, 0, 1200, 800);
        java.awt.Rectangle row = new java.awt.Rectangle(950, 10, 540, 36);
        assertArrayEquals(new double[]{1, 0}, UiLayout.anchorOf(row, area), 1e-9);
        assertArrayEquals(new double[]{0.5, 0.5}, UiLayout.anchorOf(new java.awt.Rectangle(800, 350, 100, 100), area), 1e-9);
        UiLayout.Spot s = UiLayout.spotOf(new java.awt.Rectangle(1300, 10, 80, 36), area, 1, 1, 0);
        java.awt.Rectangle narrow = new java.awt.Rectangle(300, 0, 900, 800);
        assertEquals(new java.awt.Rectangle(1300 - 300, 10, 80, 36), UiLayout.place(s, new java.awt.Dimension(80, 36), narrow, 1));
    }

    @Test
    public void constructorRoundTrip() {
        // 16.12.2026: розмір, поворот і колір кнопок, свої картинки, поворот і «прибрано» логотипа переживають запис
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("launch", new UiLayout.Style(1.5, 370, 0x1E88E5));
        l.setStyle("wiki", UiLayout.PLAIN_STYLE);
        UiLayout.Decor d = new UiLayout.Decor();
        d.id = d.file = "d-1.png";
        d.build = "Тест 3";
        d.at = new UiLayout.Spot(1, 0, 20, 30);
        d.w = 180;
        d.a = -30;
        l.decor.add(d);
        l.setScene("Тест 3", new double[]{0, 0, 1, 0, 0, 1, 45, 1});
        assertFalse(l.isDefault());
        UiLayout.Look r = UiLayout.parse("{\"glass\":" + UiLayout.toJson(l) + "}", "glass");
        assertTrue(UiLayout.same(l, r));
        assertEquals(1.5, r.style("launch").scale, 1e-9);
        assertEquals(10, r.style("launch").angle, 1e-9);
        assertEquals(0x1E88E5, r.style("launch").color);
        assertFalse(r.styles.containsKey("wiki"));
        assertEquals(1, r.decor.size());
        assertEquals("Тест 3", r.decor.get(0).build);
        assertEquals(-30, r.decor.get(0).a, 1e-9);
        assertEquals(45, r.scene("Тест 3")[UiLayout.LOGO_ANGLE], 1e-9);
        assertEquals(1, r.scene("Тест 3")[UiLayout.LOGO_HIDDEN], 1e-9);
        // старий запис з шести чисел читається як і раніше
        UiLayout.Look old = UiLayout.parse("{\"glass\":{\"scenes\":{\"a\":[0.1,0,1,0,0,1]}}}", "glass");
        assertEquals(UiLayout.SCENE_LEN, old.scene("a").length);
        assertEquals(0.1, old.scene("a")[0], 1e-9);
        // шлях замість імені файлу картинки не приймається
        assertTrue(UiLayout.parse("{\"glass\":{\"decor\":[{\"file\":\"../x.png\",\"x\":0,\"y\":0,\"w\":10}]}}", "glass").decor.isEmpty());
    }

    @Test
    public void faceRemovedAndTextRoundTrip() {
        // 16.12.2026 ~19:00: ширина і висота кнопки, своя іконка, без підпису і рамки, видалена наліпка, свій текст
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("launch", UiLayout.PLAIN_STYLE.withBox(1.8, 0.5).withImage("d-7.png").withNoText(true).withNoFrame(true));
        l.setStyle("wiki", UiLayout.PLAIN_STYLE.withImage("../evil.png")); // шлях не приймається: стиль звичайний
        l.removed.add(UiLayout.STICKER);
        l.setText("Тест 3", "  Привіт,\n світе!  ");
        l.setScene("Тест 3", new double[]{0, 0, 1, 0, 0, 1, 0, 0, 1});
        assertFalse(l.isDefault());
        assertFalse(l.styles.containsKey("wiki"));
        UiLayout.Look r = UiLayout.parse("{\"glass\":" + UiLayout.toJson(l) + "}", "glass");
        assertTrue(UiLayout.same(l, r));
        UiLayout.Style s = r.style("launch");
        assertEquals(1.8, s.w, 1e-9);
        assertEquals(0.5, s.h, 1e-9);
        assertEquals("d-7.png", s.img);
        assertTrue(s.noText && s.noFrame && s.hasFace());
        assertTrue(r.removed.contains(UiLayout.STICKER));
        assertEquals("Привіт, світе!", r.text("Тест 3"));
        assertEquals(1, r.scene("Тест 3")[UiLayout.SPLASH_HIDDEN], 1e-9);
        assertTrue(UiLayout.parse("{\"glass\":{\"styles\":{\"a\":{\"img\":\"../x.png\"}}}}", "glass").styles.isEmpty());
        // невідомий блок у «removed» ігнорується, порожній текст прибирає свій
        assertTrue(UiLayout.parse("{\"glass\":{\"removed\":[\"launch\"]}}", "glass").removed.isEmpty());
        r.setText("Тест 3", "   ");
        assertEquals(null, r.text("Тест 3"));
    }

    @Test
    public void backAndTextOffsetRoundTrip() {
        // 16.12.2026 ~19:30: без фону окремо від рамки, зсув підпису в межах ±0.5 кнопки
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("mods", UiLayout.PLAIN_STYLE.withNoBack(true).withText(0.25, -2));
        l.setStyle("wiki", UiLayout.PLAIN_STYLE.withText(0.0001, 0)); // зсув менший за поріг: стиль звичайний
        assertFalse(l.styles.containsKey("wiki"));
        UiLayout.Look r = UiLayout.parse("{\"glass\":" + UiLayout.toJson(l) + "}", "glass");
        assertTrue(UiLayout.same(l, r));
        UiLayout.Style s = r.style("mods");
        assertTrue(s.noBack && !s.noFrame && s.hasFace());
        assertEquals(0.25, s.tx, 1e-9);
        assertEquals(-UiLayout.TEXT_MAX, s.ty, 1e-9);
        assertTrue(s.withText(0, 0).withNoBack(false).isPlain());
    }

    @Test
    public void backAlphaRoundTrip() {
        // 20.12.2026: непрозорість фону однієї кнопки; 100 % це звичайний стиль
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("mods", UiLayout.PLAIN_STYLE.withBackAlpha(25));
        l.setStyle("wiki", UiLayout.PLAIN_STYLE.withBackAlpha(100));
        assertFalse(l.styles.containsKey("wiki"));
        UiLayout.Look r = UiLayout.parse("{\"glass\":" + UiLayout.toJson(l) + "}", "glass");
        assertTrue(UiLayout.same(l, r));
        UiLayout.Style s = r.style("mods");
        assertEquals(25, s.ba);
        assertEquals(0.25f, s.backAlpha(), 1e-6);
        assertTrue(s.hasFace());
        assertEquals(25, s.withScale(1.2).withNoFrame(true).ba); // інші правки прозорість не скидають
        assertTrue(s.withBackAlpha(100).isPlain());
    }

    @Test
    public void textColorFontChromeRoundTrip() {
        // 16.12.2026 ~20:00: колір і шрифт підпису, колір і непрозорість меню та смуги
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("mods", UiLayout.PLAIN_STYLE.withTextColor(0xFF00AA).withFont("minecraft"));
        l.setStyle("wiki", UiLayout.PLAIN_STYLE.withFont("../evil")); // невідомий шрифт: звичайний
        assertFalse(l.styles.containsKey("wiki"));
        l.sideColor = 0x112233;
        l.sideAlpha = 40;
        l.barAlpha = 150; // більше 100: обрізається
        UiLayout.Look r = UiLayout.parse("{\"glass\":" + UiLayout.toJson(l) + "}", "glass");
        assertEquals(0xFF00AA, r.style("mods").tc);
        assertEquals("minecraft", r.style("mods").tf);
        assertEquals(0x112233, r.sideColor);
        assertEquals(40, r.sideAlpha);
        assertEquals(100, r.barAlpha);
        assertEquals(-1, r.barColor);
        assertFalse(r.isDefault());
        assertTrue(r.style("mods").withTextColor(-1).withFont(null).isPlain());
    }

    @Test
    public void shareCodeRoundTrip() {
        // 16.12.2026 ~20:00: код вигляду для друга: без своїх картинок, сцена вибраної збірки стає сценою його збірки
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("mods", UiLayout.PLAIN_STYLE.withColor(0x00E5FF).withImage("a.png"));
        l.setStyle("launch", UiLayout.PLAIN_STYLE.withImage("b.png")); // лише картинка: без неї стиль звичайний
        l.sideColor = 0x101010;
        double[] sc = UiLayout.plainScene();
        sc[2] = 1.5;
        l.setScene("Моя", sc);
        l.setText("Моя", "Привіт");
        l.setText("Інша", "ні");
        String code = UiLayout.shareCode(l, "Моя");
        assertTrue(code.startsWith(UiLayout.SHARE_PREFIX));
        UiLayout.Look r = UiLayout.fromShareCode("ось мій лаунчер: " + code + " скопіюй", "Друга");
        assertNotNull(r);
        assertEquals(0x00E5FF, r.style("mods").color);
        assertNull(r.style("mods").img);
        assertFalse(r.styles.containsKey("launch"));
        assertEquals(0x101010, r.sideColor);
        assertEquals(1.5, r.scene("Друга")[2], 1e-9);
        assertEquals("Привіт", r.text("Друга"));
        assertEquals(1, r.texts.size());
        assertNull(UiLayout.fromShareCode("GCLOOK1:не-код", "Друга"));
        assertNull(UiLayout.fromShareCode("просто текст", "Друга"));
        // крок назад редактора
        assertTrue(UiLayout.same(l, UiLayout.fromSnapshot(UiLayout.snapshot(l))));
    }

    @Test
    public void textSizeRoundTrip() {
        // 16.12.2026 ~19:35: розмір підпису кнопки, 0.5-3, 1 звичайний
        UiLayout.Look l = new UiLayout.Look();
        l.setStyle("mods", UiLayout.PLAIN_STYLE.withTextSize(1.5));
        l.setStyle("wiki", UiLayout.PLAIN_STYLE.withTextSize(99));
        l.setStyle("help", UiLayout.PLAIN_STYLE.withTextSize(1.0004)); // менше порогу: звичайний
        assertFalse(l.styles.containsKey("help"));
        UiLayout.Look r = UiLayout.parse("{\"glass\":" + UiLayout.toJson(l) + "}", "glass");
        assertTrue(UiLayout.same(l, r));
        assertEquals(1.5, r.style("mods").ts, 1e-9);
        assertEquals(UiLayout.TEXT_SIZE_MAX, r.style("wiki").ts, 1e-9);
        assertTrue(r.style("mods").hasFace() && !r.style("mods").plainText());
        assertTrue(r.style("mods").withTextSize(1).isPlain());
    }

    /** 22.12.2026 (гаммер: «Зроби всі пресети універсальними між виглядами інтерфейсів»). */
    @Test
    public void onePresetForAllLooks() {
        LauncherPrefs.set(UiLayout.PREF, "");
        UiLayout.Look a = new UiLayout.Look();
        a.blocks.put("wiki", new UiLayout.Spot(0, 0, 40, 100));
        a.setStyle("wiki", UiLayout.PLAIN_STYLE.withImage("wiki.png"));
        assertTrue(UiLayout.savePreset("glass", "Windows XP", a, "A"));
        for (String look : UiLayout.LOOKS) {
            assertEquals(look, java.util.Collections.singletonList("Windows XP"), UiLayout.presets(look));
            UiLayout.Look p = UiLayout.loadPreset(look, "Windows XP", "B");
            assertEquals(look, "glass", p.from);
            // кнопка лишається такою, як у вигляді, де її зробили
            UiLayout.Base base = p.baseFor("wiki", look);
            if ("glass".equals(look)) assertNull(base);
            else {
                assertEquals(100, base.w, 0);
                assertEquals(88, base.h, 0);
            }
        }
        // кнопка лише іншого кольору, але винесена, теж береться такою, як там, а невинесена звичайною
        UiLayout.Look c = new UiLayout.Look();
        c.blocks.put("options", new UiLayout.Spot(0, 1, 16, 10));
        c.blocks.put("account", new UiLayout.Spot(1, 0, 16, 10));
        c.setStyle("options", UiLayout.PLAIN_STYLE.withColor(0x00ACC1));
        c.setStyle("mods", UiLayout.PLAIN_STYLE.withColor(0x00ACC1));
        assertTrue(UiLayout.savePreset("glass", "Океан", c, "A"));
        UiLayout.Look ocean = UiLayout.loadPreset("classic", "Океан", "B");
        assertEquals(100, ocean.baseFor("options", "classic").w, 0);
        assertNull(ocean.baseFor("mods", "classic"));
        assertNull(ocean.baseFor("account", "classic"));
        assertNull(ocean.baseFor("options", "glass"));
        UiLayout.deletePreset("classic", "Океан");
        // та сама назва з іншого вигляду замінює, а не плодить два
        assertTrue(UiLayout.savePreset("classic", "Windows XP", a, "A"));
        assertEquals(1, UiLayout.presets("library").size());
        assertEquals("classic", UiLayout.loadPreset("glass", "Windows XP", "B").from);
        UiLayout.deletePreset("library", "Windows XP");
        for (String look : UiLayout.LOOKS) assertTrue(look, UiLayout.presets(look).isEmpty());
    }

    /** Інтерфейс збірки видно в кожному вигляді, доки там не зберегли свій. */
    @Test
    public void lookBorrowedUntilSavedHere() {
        LauncherPrefs.set(UiLayout.PREF, "");
        UiLayout.Look a = new UiLayout.Look();
        a.blocks.put("launch", new UiLayout.Spot(0, 1, 0, 0));
        a.setStyle("launch", UiLayout.PLAIN_STYLE.withImage("start.png"));
        a.side = 1.3;
        UiLayout.save("glass#win", "A", a);
        String before = LauncherPrefs.getString(UiLayout.PREF, "");
        for (String look : new String[]{"classic", "library"}) {
            UiLayout.Look l = UiLayout.loadMode(look, "A", true, 0.7);
            assertEquals(look, "glass", l.from);
            assertEquals(look, new UiLayout.Spot(0, 1, 0, 0), l.blocks.get("launch"));
            assertEquals(look, 320, l.baseFor("launch", look).w, 0);
            assertEquals(look, 1.0, l.side, 1e-9); // ширина бокового меню у кожного вигляду своя
            assertTrue(look, UiLayout.loadMode(look, "B", true, 0.7).isDefault());
        }
        assertEquals("саме читання нічого не пише", before, LauncherPrefs.getString(UiLayout.PREF, ""));

        // у Класиці повернули звичайний вигляд: він порожній там, а в інших лишається
        UiLayout.save("classic#win", "A", new UiLayout.Look());
        assertTrue(UiLayout.loadMode("classic", "A", true, 0.7).isDefault());
        assertFalse(UiLayout.loadMode("library", "A", true, 0.7).isDefault());
        // «Повернути як було» після встановлення: запису не було, і його знову немає
        UiLayout.forget("classic#win", "A");
        assertFalse(UiLayout.loadMode("classic", "A", true, 0.7).isDefault());

        // змінили в Бібліотеці: далі там свій, з тими самими розмірами кнопок
        UiLayout.Look own = UiLayout.loadMode("library", "A", true, 0.7);
        own.blocks.put("launch", new UiLayout.Spot(1, 1, 10, 10));
        UiLayout.save("library#win", "A", own);
        UiLayout.Look back = UiLayout.loadMode("library", "A", true, 0.7);
        assertEquals(new UiLayout.Spot(1, 1, 10, 10), back.blocks.get("launch"));
        assertEquals("glass", back.from);
        assertEquals(320, back.baseFor("launch", "library").w, 0);
        assertEquals(new UiLayout.Spot(0, 1, 0, 0), UiLayout.loadMode("glass", "A", true, 0.7).blocks.get("launch"));
    }

    /** 22.12.2026: «Застосувати до всіх збірок»: усі отримали інтерфейс джерела, повернення відновлює кожному його власний. */
    @Test
    public void spreadToAllAndBack() {
        String was = LauncherPrefs.getString(UiLayout.PREF, "");
        try {
            String k = UiLayout.modeLook("glass", false);
            String a = UiLayout.buildKey(k, "a"), b = UiLayout.buildKey(k, "b"), c = UiLayout.buildKey(k, "c");
            LauncherPrefs.set(UiLayout.PREF, "{'A':{'side':1.4},'B':{'side':0.8},'v':2}".replace("'A'", "'" + a + "'").replace("'B'", "'" + b + "'").replace((char) 39, (char) 34));
            assertTrue(UiLayout.touched("a"));
            assertFalse(UiLayout.touched("c"));
            assertFalse(UiLayout.canUnspread());
            String start = UiLayout.root(LauncherPrefs.getString(UiLayout.PREF, "")).toString();
            UiLayout.spread("a", java.util.Arrays.asList("a", "b", "c"));
            com.fasterxml.jackson.databind.JsonNode all = UiLayout.root(LauncherPrefs.getString(UiLayout.PREF, ""));
            for (String x : new String[]{a, b, c}) assertEquals(1.4, all.path(x).path("side").asDouble(), 1e-6);
            assertTrue(UiLayout.canUnspread());
            assertTrue(UiLayout.unspread());
            assertEquals(start, UiLayout.root(LauncherPrefs.getString(UiLayout.PREF, "")).toString());
            assertFalse(UiLayout.canUnspread());
            assertFalse(UiLayout.unspread());
        } finally {
            LauncherPrefs.set(UiLayout.PREF, was);
            LauncherPrefs.set(UiLayout.BEFORE, "");
        }
    }

    /** 23.12.2026: встановлений у Класиці інтерфейс діставав у Liquid Glass кнопки попереднього поверх нового фону. */
    @Test
    public void installedLookReplacesOtherLooks() {
        String build = "take-other-test";
        UiLayout.Look old = new UiLayout.Look(), fresh = new UiLayout.Look();
        old.setStyle("launch", new UiLayout.Style(1.5, 0, -1));
        fresh.setStyle("launch", new UiLayout.Style(2.5, 0, -1));
        UiLayout.save("glass", build, old);
        UiLayout.save("glass#win", build, old);
        UiLayout.save("classic", build, fresh);
        java.util.Map<String, UiLayout.Look> taken = UiLayout.takeOther("classic", build);
        assertEquals(new java.util.HashSet<String>(java.util.Arrays.asList("glass", "glass#win")), taken.keySet());
        assertEquals(2.5, UiLayout.loadMode("glass", build, false, 0.7).styles.get("launch").scale, 1e-6);
        for (java.util.Map.Entry<String, UiLayout.Look> e : taken.entrySet()) UiLayout.save(e.getKey(), build, e.getValue());
        assertEquals(1.5, UiLayout.loadMode("glass", build, false, 0.7).styles.get("launch").scale, 1e-6);
        assertTrue(UiLayout.isMode("glass#win", true));
        assertEquals("glass", UiLayout.plainLook("glass#win"));
        for (String k : new String[]{"glass", "glass#win", "classic"}) UiLayout.forget(k, build);
    }
}
