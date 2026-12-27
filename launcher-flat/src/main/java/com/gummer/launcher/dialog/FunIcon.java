/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;

/**
 * 28.11.2026 (власник: «"грати з другом" ... більш інтерактивним для дітей, з виразнішим текстом, іконками-емодзі»):
 * кольорові іконки в стилі емодзі, намальовані кодом. Справжні емодзі Java малює лише чорно-білим контуром (перевірено
 * 28.11 на Java лаунчера 17.0.21: шрифти Dialog, Segoe UI Emoji, Segoe UI Symbol), а {@link com.gummer.launcher.look.LookUi#body}
 * їх ще й вирізає. Малюється у квадраті 0..1, тож будь-який розмір і масштаб Windows без розмиття; файлів і ліцензій немає.
 */
public final class FunIcon implements Icon {

    public enum Kind {
        HOUSE, GLOBE, FRIENDS, MIC, PARTY, SHIELD, SEND, COPY, HAND, CONFUSED, PLAY, ESC, CHAT, LOCK, UNLOCK, BOX, CHECK, NUMBER, BACK,
        /** 28.11.2026: опитувальники імпорту, наборів модів і нової збірки */
        ROCKET, MAP, SUN, MUSIC, WRENCH, FOLDER, GRASS,
        /** 28.11.2026: редизайн налаштувань (ФПС, видалення, поділитися, копія) */
        TRASH, BALANCE, STAR, COMPUTER, PALETTE,
        /** 16.12.2026: «Слабкий ПК» (гаммер: ракета вже є на плитці «Потужна») */
        BOLT,
        /** 16.12.2026: значки папок збірок */
        SWORD, PICKAXE, HEART,
        /** 18.12.2026: «Спільнота» (листи, меню повідомлення) */
        MAIL, REPLY, PIN, EYE, FLAG, PENCIL,
        /** 20.12.2026: «Скріншоти спільноти» */
        CAMERA,
        /** 21.12.2026: «Популярні» (раніше те саме серце, що у «Вподобаних») і «Обговорення» (раніше стрілка «відповісти») */
        FLAME, FORUM,
        /** 22.12.2026: лічильник переглядів (гаммер: «Іконка "око" як в телеграмі»), сіре око без перекреслення */
        VIEWS,
        /** 22.12.2026: порожнє серце (ще не вподобано), наліпка, посилання, час, гра */
        HEART_LINE, STICKER, LINK, CLOCK, GAMEPAD,
        /** 22.12.2026: лоббі (будиночок тепер у «Головної») */
        DOOR,
        /** 22.12.2026: схематика у «Спільноті»: креслення */
        BLUEPRINT,
        /** 23.12.2026: значки за досягнення ({@link AwardIcons}) */
        RINGS, MOON, TROPHY, BUOY, DRAGON, WITHER, MEDAL, COMPASS, GC,
        /** 23.12.2026: «Крамничка»: ятка зі смугастим дашком */
        SHOP,
        /** 27.12.2026: скін гравця і «Скачати» */
        SKIN, DOWNLOAD
    }

    private final Kind kind;
    private final int size;
    private final int number;

    public FunIcon(Kind kind, int size) {
        this(kind, size, 0);
    }

    private FunIcon(Kind kind, int size, int number) {
        this.kind = kind;
        this.size = size;
        this.number = number;
    }

    /** Кругла зелена цифра кроку (28.11.2026, власник: «всі числа зробити одним кольором (зеленим)»). */
    public static FunIcon number(int n, int size) {
        return new FunIcon(Kind.NUMBER, size, n);
    }

    public static JLabel label(Kind kind, int size) {
        return new JLabel(new FunIcon(kind, size));
    }

    @Override
    public int getIconWidth() {
        return size;
    }

    @Override
    public int getIconHeight() {
        return size;
    }

    private static final Color SKIN = new Color(0xFFC983), SKIN_D = new Color(0xE0A15E), WHITE = Color.WHITE;
    /** Колір цифри кроку: один зелений для всіх (до 28.11.2026 по колу зелений, синій, помаранчевий, фіолетовий, рожевий). */
    static final Color NUM = new Color(0x2EB872);

    /*
     * 23.12.2026 (гаммер: «скрол в "Головній" йде в 3 фпс»): згладжені фігури відеокарта (Direct3D) отримує маскою шматок за
     * шматком. Заміряно: 24 значки 30x30 фігурами 4,7 мс на кадр, готовими картинками 0,27 мс. Тому значок малюється раз
     * на розмір і масштаб екрана, а далі копіюється.
     */
    private static final int LARGEST = 96, PAD = 2;
    private static final java.util.Map<java.util.List<Object>, java.awt.image.BufferedImage> MADE =
            new java.util.LinkedHashMap<java.util.List<Object>, java.awt.image.BufferedImage>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<java.util.List<Object>, java.awt.image.BufferedImage> e) {
                    return size() > 400;
                }
            };

    @Override
    public void paintIcon(Component c, Graphics g0, int x, int y) {
        java.awt.geom.AffineTransform at = ((Graphics2D) g0).getTransform();
        double sc = at.getScaleX();
        if (size > LARGEST || !com.gummer.launcher.look.DevicePixels.plain(at) || Math.abs(at.getScaleY() - sc) > 1e-6 || sc > 4) {
            shapes(g0, x, y);
            return;
        }
        LookTheme.Palette p = LookTheme.palette();
        java.util.List<Object> key = java.util.Arrays.<Object>asList(kind, size, number, sc, p.text2, p.text3);
        java.awt.image.BufferedImage img;
        synchronized (MADE) {
            img = MADE.get(key);
            if (img == null) {
                int d = (int) Math.ceil(size * sc) + 2 * PAD;
                img = new java.awt.image.BufferedImage(d, d, java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D g = img.createGraphics();
                g.translate(PAD, PAD);
                g.scale(sc, sc);
                shapes(g, 0, 0);
                g.dispose();
                MADE.put(key, img);
            }
        }
        Graphics2D g = (Graphics2D) g0.create();
        g.setTransform(java.awt.geom.AffineTransform.getTranslateInstance(
                Math.round(at.getTranslateX() + x * sc) - PAD, Math.round(at.getTranslateY() + y * sc) - PAD));
        g.drawImage(img, 0, 0, null);
        g.dispose();
    }

    private void shapes(Graphics g0, int x, int y) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.translate(x, y);
        g.scale(size, size);
        switch (kind) {
            case HOUSE: house(g); break;
            case GLOBE: globe(g); break;
            case FRIENDS: friends(g); break;
            case MIC: mic(g); break;
            case PARTY: party(g); break;
            case SHIELD: shield(g); break;
            case SEND: send(g); break;
            case COPY: copy(g); break;
            case HAND: hand(g); break;
            case CONFUSED: confused(g); break;
            case PLAY: play(g); break;
            case ESC: esc(g); break;
            case CHAT: chat(g); break;
            case LOCK: lock(g); break;
            case UNLOCK: unlock(g); break;
            case BOX: box(g); break;
            case CHECK: check(g); break;
            case NUMBER: num(g); break;
            case BACK: back(g); break;
            case ROCKET: rocket(g); break;
            case MAP: map(g); break;
            case SUN: sun(g); break;
            case MUSIC: music(g); break;
            case WRENCH: wrench(g); break;
            case FOLDER: folder(g); break;
            case GRASS: grass(g); break;
            case TRASH: trash(g); break;
            case BALANCE: balance(g); break;
            case STAR: star(g); break;
            case COMPUTER: computer(g); break;
            case PALETTE: palette(g); break;
            case BLUEPRINT: blueprint(g); break;
            case BOLT: bolt(g); break;
            case SWORD: sword(g); break;
            case PICKAXE: pickaxe(g); break;
            case HEART: heart(g); break;
            case MAIL: mail(g); break;
            case REPLY: reply(g); break;
            case FLAME: flame(g); break;
            case FORUM: forum(g); break;
            case PIN: pin(g); break;
            case EYE: eye(g); break;
            case VIEWS: views(g); break;
            case HEART_LINE: heartLine(g); break;
            case STICKER: sticker(g); break;
            case LINK: link(g); break;
            case CLOCK: clock(g); break;
            case GAMEPAD: gamepad(g); break;
            case DOOR: door(g); break;
            case FLAG: flag(g); break;
            case PENCIL: pencil(g); break;
            case CAMERA: camera(g); break;
            case RINGS: AwardIcons.rings(g); break;
            case MOON: AwardIcons.moon(g); break;
            case TROPHY: AwardIcons.trophy(g); break;
            case BUOY: AwardIcons.buoy(g); break;
            case DRAGON: AwardIcons.dragon(g); break;
            case WITHER: AwardIcons.wither(g); break;
            case MEDAL: AwardIcons.medal(g); break;
            case COMPASS: AwardIcons.compass(g); break;
            case GC: AwardIcons.gc(g); break;
            case SHOP: shop(g); break;
            case SKIN: skin(g); break;
            case DOWNLOAD: download(g); break;
        }
        g.dispose();
    }

    private static void stroke(Graphics2D g, float w) {
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    /** Фігурка гравця: волосся, обличчя, футболка, штани. */
    private static void skin(Graphics2D g) {
        g.setColor(new Color(0x2E4C9B));
        g.fill(new Rectangle2D.Double(.32, .66, .36, .28));
        g.setColor(new Color(0x25407F));
        g.fill(new Rectangle2D.Double(.49, .66, .02, .28));
        g.setColor(new Color(0x23A6A0));
        g.fill(new Rectangle2D.Double(.16, .38, .68, .14));
        g.fill(new Rectangle2D.Double(.32, .38, .36, .29));
        g.setColor(new Color(0xE0A57F));
        g.fill(new Rectangle2D.Double(.16, .52, .14, .14));
        g.fill(new Rectangle2D.Double(.7, .52, .14, .14));
        g.fill(new Rectangle2D.Double(.33, .06, .34, .31));
        g.setColor(new Color(0x5A3A22));
        g.fill(new Rectangle2D.Double(.33, .06, .34, .1));
        g.fill(new Rectangle2D.Double(.33, .06, .05, .17));
        g.fill(new Rectangle2D.Double(.62, .06, .05, .17));
        g.setColor(new Color(0x2B2B3A));
        g.fill(new Rectangle2D.Double(.41, .22, .05, .06));
        g.fill(new Rectangle2D.Double(.54, .22, .05, .06));
    }

    /** Стрілка вниз у лоток. */
    private static void download(Graphics2D g) {
        g.setColor(new Color(0x3FA7F0));
        Path2D a = new Path2D.Double();
        a.moveTo(.4, .08); a.lineTo(.6, .08); a.lineTo(.6, .38); a.lineTo(.78, .38); a.lineTo(.5, .68); a.lineTo(.22, .38); a.lineTo(.4, .38);
        a.closePath();
        g.fill(a);
        g.setColor(new Color(0x9FB4C7));
        stroke(g, .1f);
        Path2D t = new Path2D.Double();
        t.moveTo(.12, .66); t.lineTo(.12, .9); t.lineTo(.88, .9); t.lineTo(.88, .66);
        g.draw(t);
    }

    /** Ятка: прилавок і дашок у червоно-білу смугу. */
    private static void shop(Graphics2D g) {
        g.setColor(new Color(0x8A5A34));
        g.fill(new Rectangle2D.Double(.12, .4, .08, .52));
        g.fill(new Rectangle2D.Double(.8, .4, .08, .52));
        g.setColor(new Color(0xB97B47));
        g.fill(new RoundRectangle2D.Double(.08, .62, .84, .3, .08, .08));
        g.setColor(new Color(0xD69A5F));
        g.fill(new RoundRectangle2D.Double(.05, .57, .9, .12, .08, .08));
        g.setColor(new Color(0xFFD23F));
        g.fill(new Ellipse2D.Double(.41, .7, .18, .18));
        Color[] c = {new Color(0xE63946), new Color(0xF7F7F7)};
        for (int i = 0; i < 5; i++) {
            double x = .04 + i * .184;
            g.setColor(c[i % 2]);
            g.fill(new Rectangle2D.Double(x, .1, .185, .25));
            g.fill(new Ellipse2D.Double(x, .26, .184, .18));
        }
        g.setColor(new Color(0, 0, 0, 40));
        g.fill(new Rectangle2D.Double(.04, .1, .92, .05));
    }

    /** Конверт. */
    private static void mail(Graphics2D g) {
        g.setColor(new Color(0xF7C948));
        g.fill(new RoundRectangle2D.Double(.05, .18, .9, .64, .14, .14));
        Path2D v = new Path2D.Double();
        v.moveTo(.1, .26); v.lineTo(.5, .58); v.lineTo(.9, .26);
        g.setColor(new Color(0xB7791F));
        stroke(g, .075f);
        g.draw(v);
    }

    /** Вогник: «Популярні». */
    private static void flame(Graphics2D g) {
        Path2D p = new Path2D.Double();
        p.moveTo(.54, .04);
        p.curveTo(.58, .24, .84, .36, .84, .63);
        p.curveTo(.84, .83, .69, .96, .5, .96);
        p.curveTo(.31, .96, .16, .83, .16, .63);
        p.curveTo(.16, .49, .23, .39, .31, .3);
        p.curveTo(.33, .4, .37, .45, .43, .47);
        p.curveTo(.4, .31, .42, .16, .54, .04);
        p.closePath();
        g.setColor(new Color(0xF4511E));
        g.fill(p);
        Path2D in = new Path2D.Double();
        in.moveTo(.52, .48);
        in.curveTo(.55, .58, .68, .62, .68, .76);
        in.curveTo(.68, .87, .6, .93, .5, .93);
        in.curveTo(.4, .93, .32, .87, .32, .76);
        in.curveTo(.32, .66, .45, .62, .52, .48);
        in.closePath();
        g.setColor(new Color(0xFFC93C));
        g.fill(in);
    }

    /** Дві репліки, одна відповідає іншій: «Обговорення». */
    private static void forum(Graphics2D g) {
        g.setColor(new Color(0x3D8BFD));
        g.fill(new RoundRectangle2D.Double(.04, .08, .68, .48, .2, .2));
        Path2D a = new Path2D.Double();
        a.moveTo(.16, .5); a.lineTo(.16, .74); a.lineTo(.38, .54); a.closePath();
        g.fill(a);
        g.setColor(new Color(0x22B07D));
        g.fill(new RoundRectangle2D.Double(.34, .42, .62, .4, .2, .2));
        Path2D b = new Path2D.Double();
        b.moveTo(.84, .76); b.lineTo(.84, .97); b.lineTo(.64, .8); b.closePath();
        g.fill(b);
        g.setColor(WHITE);
        g.fill(new RoundRectangle2D.Double(.16, .2, .42, .07, .07, .07));
        g.fill(new RoundRectangle2D.Double(.46, .54, .38, .07, .07, .07));
        g.fill(new RoundRectangle2D.Double(.46, .66, .26, .07, .07, .07));
    }

    /** Стрілка «відповісти». */
    private static void reply(Graphics2D g) {
        g.setColor(new Color(0x3D8BFD));
        Path2D h = new Path2D.Double();
        h.moveTo(.06, .44); h.lineTo(.44, .12); h.lineTo(.44, .76); h.closePath();
        g.fill(h);
        stroke(g, .15f);
        Path2D t = new Path2D.Double();
        t.moveTo(.42, .44); t.curveTo(.72, .42, .88, .58, .87, .84);
        g.draw(t);
    }

    /** Шпилька. */
    private static void pin(Graphics2D g) {
        Graphics2D r = (Graphics2D) g.create();
        r.rotate(Math.PI / 5, .5, .5);
        stroke(r, .07f);
        r.setColor(new Color(0xB8C2CC));
        r.draw(new Line2D.Double(.5, .6, .5, .96));
        r.setColor(new Color(0xE63946));
        r.fill(new RoundRectangle2D.Double(.3, .04, .4, .13, .1, .1));
        r.fill(new Rectangle2D.Double(.38, .12, .24, .34));
        r.setColor(new Color(0xFF6B6B));
        r.fill(new RoundRectangle2D.Double(.22, .44, .56, .17, .14, .14));
        r.dispose();
    }

    /** Закреслене око: «приховати». */
    private static void eye(Graphics2D g) {
        Path2D e = new Path2D.Double();
        e.moveTo(.04, .5); e.quadTo(.5, -.02, .96, .5); e.quadTo(.5, 1.02, .04, .5); e.closePath();
        g.setColor(new Color(0xE8EDF2));
        g.fill(e);
        g.setColor(new Color(0x3D8BFD));
        g.fill(new Ellipse2D.Double(.34, .34, .32, .32));
        g.setColor(new Color(0x1B2A41));
        g.fill(new Ellipse2D.Double(.43, .43, .14, .14));
        g.setColor(new Color(0xE63946));
        stroke(g, .1f);
        g.draw(new Line2D.Double(.16, .88, .84, .12));
    }

    /**
     * Перегляди, як у Telegram (22.12.2026, скрін гаммера): суцільне око, у ньому прозоре кільце і зіниця. Колір той
     * самий, що в числа поряд.
     */
    private static void views(Graphics2D g) {
        Path2D e = new Path2D.Double();
        e.moveTo(0, .5);
        e.curveTo(.13, .27, .3, .15, .5, .15); e.curveTo(.7, .15, .87, .27, 1, .5);
        e.curveTo(.87, .73, .7, .85, .5, .85); e.curveTo(.3, .85, .13, .73, 0, .5);
        e.closePath();
        Area eye = new Area(e);
        eye.subtract(new Area(new Ellipse2D.Double(.265, .265, .47, .47)));
        eye.add(new Area(new Ellipse2D.Double(.365, .365, .27, .27)));
        g.setColor(LookTheme.palette().text3);
        g.fill(eye);
    }

    /** Фотоапарат: «Скріншоти спільноти». */
    private static void camera(Graphics2D g) {
        g.setColor(new Color(0x4A5568));
        g.fill(new RoundRectangle2D.Double(.3, .14, .4, .2, .08, .08));
        g.setColor(new Color(0x2D3748));
        g.fill(new RoundRectangle2D.Double(.04, .26, .92, .62, .16, .16));
        g.setColor(new Color(0xE8EDF2));
        g.fill(new Ellipse2D.Double(.29, .35, .42, .42));
        g.setColor(new Color(0x3D8BFD));
        g.fill(new Ellipse2D.Double(.37, .43, .26, .26));
        g.setColor(WHITE);
        g.fill(new Ellipse2D.Double(.43, .48, .08, .08));
        g.setColor(new Color(0xF7C948));
        g.fill(new Ellipse2D.Double(.78, .33, .1, .1));
    }

    /** Прапорець: «поскаржитись». */
    private static void flag(Graphics2D g) {
        g.setColor(new Color(0x9AA5B1));
        stroke(g, .09f);
        g.draw(new Line2D.Double(.22, .08, .22, .94));
        Path2D f = new Path2D.Double();
        f.moveTo(.26, .1); f.lineTo(.9, .16); f.lineTo(.7, .35); f.lineTo(.88, .56); f.lineTo(.26, .56); f.closePath();
        g.setColor(new Color(0xFF8C42));
        g.fill(f);
    }

    /** Олівець: «змінити». */
    private static void pencil(Graphics2D g) {
        Graphics2D r = (Graphics2D) g.create();
        r.rotate(Math.PI / 4, .5, .5);
        r.setColor(new Color(0xF15BB5));
        r.fill(new RoundRectangle2D.Double(.39, -.06, .22, .16, .1, .1));
        r.setColor(new Color(0xFFC83D));
        r.fill(new Rectangle2D.Double(.39, .1, .22, .62));
        Path2D t = new Path2D.Double();
        t.moveTo(.39, .72); t.lineTo(.61, .72); t.lineTo(.5, 1.0); t.closePath();
        r.setColor(new Color(0xFFE0B5));
        r.fill(t);
        Path2D n = new Path2D.Double();
        n.moveTo(.46, .9); n.lineTo(.54, .9); n.lineTo(.5, 1.0); n.closePath();
        r.setColor(new Color(0x3A3F47));
        r.fill(n);
        r.dispose();
    }

    /** Меч навскіс: лезо, гарда, руків'я. */
    private static void sword(Graphics2D g) {
        Graphics2D r = (Graphics2D) g.create();
        r.rotate(Math.PI / 4, .5, .5);
        Path2D blade = new Path2D.Double();
        blade.moveTo(.5, .02); blade.lineTo(.6, .14); blade.lineTo(.6, .64); blade.lineTo(.4, .64); blade.lineTo(.4, .14);
        blade.closePath();
        r.setColor(new Color(0xD9E2EC));
        r.fill(blade);
        r.setColor(new Color(0x9FB3C8));
        r.fill(new Rectangle2D.Double(.5, .12, .1, .52));
        r.setColor(new Color(0xE0A12E));
        r.fill(new RoundRectangle2D.Double(.26, .63, .48, .08, .06, .06));
        r.setColor(new Color(0x7A4A2E));
        r.fill(new RoundRectangle2D.Double(.44, .7, .12, .2, .04, .04));
        r.setColor(new Color(0xFFC94A));
        r.fill(new Ellipse2D.Double(.42, .88, .16, .1));
        r.dispose();
    }

    /** Кірка: дерев'яне руків'я навскіс і бірюзова голова дугою. */
    private static void pickaxe(Graphics2D g) {
        stroke(g, .1f);
        g.setColor(new Color(0x8D5A3B));
        g.draw(new Line2D.Double(.2, .86, .66, .34));
        Path2D head = new Path2D.Double();
        head.moveTo(.18, .3); head.quadTo(.5, .02, .9, .2); head.quadTo(.98, .54, .72, .82);
        head.quadTo(.82, .4, .62, .3); head.quadTo(.42, .2, .18, .3);
        head.closePath();
        g.setColor(new Color(0x2EC4B6));
        g.fill(head);
        g.setColor(new Color(0x1A8C82));
        stroke(g, .03f);
        g.draw(head);
    }

    /** Серце. */
    private static Path2D heartShape() {
        Path2D h = new Path2D.Double();
        h.moveTo(.5, .9);
        h.curveTo(.12, .62, .02, .42, .1, .26);
        h.curveTo(.2, .08, .44, .1, .5, .3);
        h.curveTo(.56, .1, .8, .08, .9, .26);
        h.curveTo(.98, .42, .88, .62, .5, .9);
        h.closePath();
        return h;
    }

    /** Лише контур: так видно, що ще не вподобано. */
    private static void heartLine(Graphics2D g) {
        g.setColor(LookTheme.palette().text2);
        stroke(g, .09f);
        g.draw(heartShape());
    }

    /** Наліпка: усміхнений квадрат із загнутим кутом. */
    private static void sticker(Graphics2D g) {
        Path2D s = new Path2D.Double();
        s.moveTo(.26, .08); s.lineTo(.74, .08); s.quadTo(.92, .08, .92, .26); s.lineTo(.92, .58); s.lineTo(.58, .92); s.lineTo(.26, .92);
        s.quadTo(.08, .92, .08, .74); s.lineTo(.08, .26); s.quadTo(.08, .08, .26, .08); s.closePath();
        g.setColor(new Color(0xFFC53D));
        g.fill(s);
        Path2D f = new Path2D.Double();
        f.moveTo(.92, .58); f.lineTo(.7, .58); f.quadTo(.58, .58, .58, .7); f.lineTo(.58, .92); f.closePath();
        g.setColor(new Color(0xFFE9A8));
        g.fill(f);
        g.setColor(new Color(0x7A4B00));
        g.fill(new Ellipse2D.Double(.28, .3, .11, .14));
        g.fill(new Ellipse2D.Double(.58, .3, .11, .14));
        stroke(g, .07f);
        g.draw(new Arc2D.Double(.28, .36, .3, .28, 200, 130, Arc2D.OPEN));
    }

    /** Дві ланки ланцюжка. */
    private static void link(Graphics2D g) {
        Shape one = new RoundRectangle2D.Double(-.24, -.12, .48, .24, .24, .24);
        g.setColor(new Color(0x3D8BFD));
        stroke(g, .1f);
        for (int i = 0; i < 2; i++) {
            java.awt.geom.AffineTransform t = new java.awt.geom.AffineTransform();
            t.translate(i == 0 ? .36 : .64, i == 0 ? .64 : .36);
            t.rotate(-Math.PI / 4);
            g.draw(t.createTransformedShape(one));
        }
    }

    private static void clock(Graphics2D g) {
        g.setColor(new Color(0xF1F4F8));
        g.fill(new Ellipse2D.Double(.08, .08, .84, .84));
        g.setColor(new Color(0x3D8BFD));
        stroke(g, .09f);
        g.draw(new Ellipse2D.Double(.1, .1, .8, .8)); // edge-ok: малюнок іконки
        g.setColor(new Color(0x1B2A41));
        stroke(g, .08f);
        g.draw(new Line2D.Double(.5, .5, .5, .27));
        g.draw(new Line2D.Double(.5, .5, .66, .6));
    }

    private static void gamepad(Graphics2D g) {
        Path2D b = new Path2D.Double();
        b.moveTo(.28, .26); b.lineTo(.72, .26); b.curveTo(.92, .26, .99, .6, .96, .76); b.curveTo(.92, .9, .78, .84, .7, .68);
        b.lineTo(.3, .68); b.curveTo(.22, .84, .08, .9, .04, .76); b.curveTo(.01, .6, .08, .26, .28, .26); b.closePath();
        g.setColor(new Color(0x5DB436));
        g.fill(b);
        g.setColor(WHITE);
        stroke(g, .08f);
        g.draw(new Line2D.Double(.31, .38, .31, .56));
        g.draw(new Line2D.Double(.22, .47, .4, .47));
        g.fill(new Ellipse2D.Double(.6, .46, .1, .1));
        g.fill(new Ellipse2D.Double(.71, .36, .1, .1));
    }

    private static void heart(Graphics2D g) {
        g.setColor(new Color(0xE63946));
        g.fill(heartShape());
        g.setColor(new Color(0xFF8A94));
        g.fill(new Ellipse2D.Double(.2, .24, .14, .12));
    }

    private static void bolt(Graphics2D g) {
        Path2D p = new Path2D.Double();
        p.moveTo(.60, .06); p.lineTo(.20, .56); p.lineTo(.45, .56); p.lineTo(.38, .94); p.lineTo(.80, .40); p.lineTo(.54, .40);
        p.closePath();
        g.setColor(new Color(0xF59E0B));
        stroke(g, .07f);
        g.draw(p);
        g.setColor(new Color(0xFFD43B));
        g.fill(p);
    }

    /** Прочинені двері, за ними світло: заходь у світ. */
    private static void door(Graphics2D g) {
        g.setColor(new Color(0x7A4A2E));
        g.fill(new RoundRectangle2D.Double(.16, .06, .68, .88, .1, .1));
        g.setColor(new Color(0xFFD65C));
        g.fill(new Rectangle2D.Double(.25, .15, .5, .79));
        g.setColor(new Color(0xFFF1B8));
        g.fill(new Rectangle2D.Double(.56, .15, .19, .79));
        Path2D leaf = new Path2D.Double();
        leaf.moveTo(.25, .15); leaf.lineTo(.58, .24); leaf.lineTo(.58, .97); leaf.lineTo(.25, .94); leaf.closePath();
        g.setColor(new Color(0xB5713F));
        g.fill(leaf);
        g.setColor(new Color(0x9A5C31));
        Path2D top = new Path2D.Double();
        top.moveTo(.31, .27); top.lineTo(.52, .32); top.lineTo(.52, .53); top.lineTo(.31, .51); top.closePath();
        g.fill(top);
        Path2D low = new Path2D.Double();
        low.moveTo(.31, .61); low.lineTo(.52, .63); low.lineTo(.52, .87); low.lineTo(.31, .85); low.closePath();
        g.fill(low);
        g.setColor(new Color(0xFFD65C));
        g.fill(new Ellipse2D.Double(.505, .55, .055, .055));
    }

    private static void house(Graphics2D g) {
        g.setColor(new Color(0xFFE8C2));
        g.fill(new Rectangle2D.Double(.18, .45, .64, .45));
        Path2D roof = new Path2D.Double();
        roof.moveTo(.06, .5); roof.lineTo(.5, .1); roof.lineTo(.94, .5); roof.closePath();
        g.setColor(new Color(0xE63946));
        g.fill(roof);
        g.setColor(new Color(0x8D5A3B));
        g.fill(new RoundRectangle2D.Double(.42, .6, .17, .3, .06, .06));
        g.setColor(new Color(0x6EC1FF));
        g.fill(new RoundRectangle2D.Double(.23, .55, .14, .13, .04, .04));
        g.fill(new RoundRectangle2D.Double(.65, .55, .14, .13, .04, .04));
        g.setColor(new Color(0x7A4A2E));
        g.fill(new Rectangle2D.Double(.68, .18, .09, .2));
    }

    private static void globe(Graphics2D g) {
        g.setColor(new Color(0x3D8BFD));
        g.fill(new Ellipse2D.Double(.06, .06, .88, .88));
        g.setColor(new Color(0x43C463));
        Path2D a = new Path2D.Double();
        a.moveTo(.22, .25); a.curveTo(.35, .15, .5, .22, .47, .35); a.curveTo(.45, .48, .3, .45, .33, .6);
        a.curveTo(.35, .72, .22, .7, .17, .58); a.curveTo(.1, .45, .12, .32, .22, .25);
        g.fill(a);
        Path2D b = new Path2D.Double();
        b.moveTo(.6, .45); b.curveTo(.72, .38, .86, .45, .84, .6); b.curveTo(.82, .75, .66, .86, .6, .75);
        b.curveTo(.55, .66, .5, .52, .6, .45);
        g.fill(b);
        g.fill(new Ellipse2D.Double(.6, .16, .16, .1));
        g.setColor(new Color(255, 255, 255, 80));
        g.fill(new Ellipse2D.Double(.2, .12, .3, .16));
    }

    private static void person(Graphics2D g, double cx, double top, double w, Color shirt) {
        g.setColor(shirt);
        g.fill(new RoundRectangle2D.Double(cx - w / 2, top + w * .78, w, w * 1.05, w * .7, w * .7));
        g.setColor(SKIN);
        g.fill(new Ellipse2D.Double(cx - w * .32, top, w * .64, w * .64));
        g.setColor(new Color(0x5B3A29));
        g.fill(new Arc2D.Double(cx - w * .34, top - w * .03, w * .68, w * .5, 0, 180, Arc2D.CHORD));
    }

    private static void friends(Graphics2D g) {
        person(g, .33, .14, .4, new Color(0x3D8BFD));
        person(g, .68, .2, .38, new Color(0xFF9F1C));
    }

    private static void mic(Graphics2D g) {
        g.setColor(new Color(0x8A94A6));
        stroke(g, .07f);
        g.draw(new Arc2D.Double(.24, .2, .52, .5, 200, 140, Arc2D.OPEN));
        g.draw(new Line2D.Double(.5, .72, .5, .86));
        g.draw(new Line2D.Double(.34, .88, .66, .88));
        g.setColor(new Color(0xF15BB5));
        g.fill(new RoundRectangle2D.Double(.36, .06, .28, .5, .28, .28));
        g.setColor(new Color(0xFFB3DE));
        stroke(g, .03f);
        for (double yy = .18; yy < .5; yy += .09) g.draw(new Line2D.Double(.4, yy, .6, yy));
    }

    private static void party(Graphics2D g) {
        Path2D cone = new Path2D.Double();
        cone.moveTo(.08, .92); cone.lineTo(.3, .32); cone.lineTo(.68, .7); cone.closePath();
        g.setColor(new Color(0xFFC53D));
        g.fill(cone);
        Shape old = g.getClip();
        g.clip(cone);
        g.setColor(new Color(0xF15BB5));
        stroke(g, .07f);
        g.draw(new Line2D.Double(.0, .62, .5, .98));
        g.draw(new Line2D.Double(.12, .42, .62, .82));
        g.setClip(old);
        Color[] cs = {new Color(0x3D8BFD), new Color(0x2EB872), new Color(0xF15BB5), new Color(0xFF9F1C), new Color(0x9B5DE5)};
        double[][] dots = {{.55, .14}, {.78, .3}, {.88, .55}, {.66, .4}, {.45, .22}, {.9, .14}};
        for (int i = 0; i < dots.length; i++) {
            g.setColor(cs[i % cs.length]);
            g.fill(new Ellipse2D.Double(dots[i][0] - .05, dots[i][1] - .05, .1, .1));
        }
        stroke(g, .05f);
        g.setColor(new Color(0x9B5DE5));
        g.draw(new QuadCurve2D.Double(.42, .42, .55, .3, .68, .2));
        g.setColor(new Color(0x2EB872));
        g.draw(new QuadCurve2D.Double(.55, .58, .72, .55, .8, .42));
    }

    private static void shield(Graphics2D g) {
        Path2D s = new Path2D.Double();
        s.moveTo(.5, .05); s.lineTo(.88, .2); s.curveTo(.88, .55, .75, .8, .5, .95);
        s.curveTo(.25, .8, .12, .55, .12, .2); s.closePath();
        g.setColor(new Color(0x3D8BFD));
        g.fill(s);
        g.setColor(new Color(255, 255, 255, 60));
        Path2D h = new Path2D.Double();
        h.moveTo(.5, .05); h.lineTo(.5, .95); h.curveTo(.25, .8, .12, .55, .12, .2); h.closePath();
        g.fill(h);
        g.setColor(WHITE);
        stroke(g, .1f);
        Path2D ck = new Path2D.Double();
        ck.moveTo(.32, .5); ck.lineTo(.46, .64); ck.lineTo(.7, .36);
        g.draw(ck);
    }

    private static void send(Graphics2D g) {
        Path2D p = new Path2D.Double();
        p.moveTo(.06, .45); p.lineTo(.94, .1); p.lineTo(.62, .92); p.lineTo(.46, .58); p.closePath();
        g.setColor(new Color(0x4CC9F0));
        g.fill(p);
        Path2D f = new Path2D.Double();
        f.moveTo(.46, .58); f.lineTo(.94, .1); f.lineTo(.4, .72); f.closePath();
        g.setColor(new Color(0x2B9FCB));
        g.fill(f);
    }

    private static void copy(Graphics2D g) {
        g.setColor(new Color(0xB07D4F));
        g.fill(new RoundRectangle2D.Double(.16, .12, .68, .82, .12, .12));
        g.setColor(WHITE);
        g.fill(new RoundRectangle2D.Double(.24, .22, .52, .64, .06, .06));
        g.setColor(new Color(0x9AA5B1));
        g.fill(new RoundRectangle2D.Double(.34, .05, .32, .16, .08, .08));
        stroke(g, .05f);
        g.setColor(new Color(0xB8C2CC));
        for (double yy = .38; yy < .8; yy += .13) g.draw(new Line2D.Double(.33, yy, .67, yy));
    }

    /**
     * Піднята долоня. 30.11.2026 (власник: «зламаний емодзі»): до того пальці, долоня і великий палець малювались окремими
     * шматками, великий палець стирчав убік обрубком. Тепер одна суцільна фігура (Area) з тонким контуром і лініями між
     * пальцями, як у звичайних емодзі.
     */
    private static void hand(Graphics2D g) {
        Area a = new Area();
        double[][] fingers = {{.24, .17, .14}, {.395, .07, .145}, {.555, .1, .14}, {.705, .21, .13}};
        for (double[] f : fingers) a.add(new Area(new RoundRectangle2D.Double(f[0], f[1], f[2], .6, f[2], f[2])));
        a.add(new Area(new RoundRectangle2D.Double(.24, .4, .595, .55, .36, .36)));
        AffineTransform th = new AffineTransform();
        th.translate(.33, .78);
        th.rotate(-.72);
        a.add(new Area(th.createTransformedShape(new RoundRectangle2D.Double(-.08, -.36, .16, .4, .16, .16))));
        g.setColor(SKIN);
        g.fill(a);
        g.setColor(SKIN_D);
        stroke(g, .035f);
        g.draw(a);
        stroke(g, .03f);
        g.draw(new Line2D.Double(.3875, .4, .3875, .49));
        g.draw(new Line2D.Double(.5475, .4, .5475, .47));
        g.draw(new Line2D.Double(.7, .4, .7, .49));
    }

    private static void confused(Graphics2D g) {
        g.setColor(new Color(0xFFCC33));
        g.fill(new Ellipse2D.Double(.06, .06, .88, .88));
        g.setColor(new Color(0x5B3A29));
        g.fill(new Ellipse2D.Double(.3, .34, .1, .14));
        g.fill(new Ellipse2D.Double(.6, .34, .1, .14));
        stroke(g, .06f);
        Path2D m = new Path2D.Double();
        m.moveTo(.3, .7); m.curveTo(.4, .62, .5, .74, .7, .64);
        g.draw(m);
    }

    private static void roundSquare(Graphics2D g, Color c) {
        g.setColor(c);
        g.fill(new RoundRectangle2D.Double(.06, .06, .88, .88, .3, .3));
    }

    private static void play(Graphics2D g) {
        roundSquare(g, new Color(0x2EB872));
        Path2D p = new Path2D.Double();
        p.moveTo(.38, .27); p.lineTo(.74, .5); p.lineTo(.38, .73); p.closePath();
        g.setColor(WHITE);
        g.fill(p);
    }

    private static void esc(Graphics2D g) {
        g.setColor(new Color(0x5C6B80));
        g.fill(new RoundRectangle2D.Double(.04, .14, .92, .76, .22, .22));
        g.setColor(new Color(0xE9EEF5));
        g.fill(new RoundRectangle2D.Double(.04, .1, .92, .7, .22, .22));
        g.setColor(new Color(0x34405A));
        centerText(g, new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(.4f), "Esc", .5, .45);
    }

    private static void chat(Graphics2D g) {
        Path2D p = new Path2D.Double();
        p.append(new RoundRectangle2D.Double(.06, .1, .88, .62, .3, .3), false);
        p.moveTo(.25, .68); p.lineTo(.2, .92); p.lineTo(.45, .7); p.closePath();
        g.setColor(new Color(0x9B5DE5));
        g.fill(p);
        g.setColor(WHITE);
        g.fill(new Ellipse2D.Double(.24, .35, .12, .12));
        g.fill(new Ellipse2D.Double(.44, .35, .12, .12));
        g.fill(new Ellipse2D.Double(.64, .35, .12, .12));
    }

    /** 24.12.2026: замкнений мод («Не оновлювати цей мод»). */
    private static void lock(Graphics2D g) {
        g.setColor(new Color(0x9AA5B1));
        stroke(g, .1f);
        g.draw(new Arc2D.Double(.28, .07, .44, .5, 0, 180, Arc2D.OPEN));
        g.draw(new Line2D.Double(.28, .32, .28, .44));
        g.draw(new Line2D.Double(.72, .32, .72, .44));
        g.setColor(new Color(0xFFC53D));
        g.fill(new RoundRectangle2D.Double(.15, .41, .7, .52, .14, .14));
        g.setColor(new Color(0xB8860B));
        g.fill(new Ellipse2D.Double(.43, .55, .14, .14));
        g.fill(new Rectangle2D.Double(.465, .63, .07, .17));
    }

    private static void unlock(Graphics2D g) {
        g.setColor(new Color(0x9AA5B1));
        stroke(g, .09f);
        g.draw(new Arc2D.Double(.42, .06, .4, .46, 0, 180, Arc2D.OPEN));
        g.draw(new Line2D.Double(.82, .29, .82, .4));
        g.setColor(new Color(0xFFC53D));
        g.fill(new RoundRectangle2D.Double(.1, .4, .62, .52, .14, .14));
        g.setColor(new Color(0xB8860B));
        g.fill(new Ellipse2D.Double(.35, .56, .12, .12));
        g.fill(new Rectangle2D.Double(.38, .63, .06, .15));
    }

    private static void box(Graphics2D g) {
        Path2D top = new Path2D.Double();
        top.moveTo(.5, .08); top.lineTo(.92, .28); top.lineTo(.5, .48); top.lineTo(.08, .28); top.closePath();
        g.setColor(new Color(0xE2B47C));
        g.fill(top);
        Path2D l = new Path2D.Double();
        l.moveTo(.08, .28); l.lineTo(.5, .48); l.lineTo(.5, .94); l.lineTo(.08, .74); l.closePath();
        g.setColor(new Color(0xC88B4E));
        g.fill(l);
        Path2D r = new Path2D.Double();
        r.moveTo(.92, .28); r.lineTo(.5, .48); r.lineTo(.5, .94); r.lineTo(.92, .74); r.closePath();
        g.setColor(new Color(0xA86F3B));
        g.fill(r);
        g.setColor(new Color(0xF4D9B0));
        Path2D tape = new Path2D.Double();
        tape.moveTo(.29, .18); tape.lineTo(.71, .38); tape.lineTo(.71, .5); tape.lineTo(.29, .3); tape.closePath();
        g.fill(tape);
    }

    private static void check(Graphics2D g) {
        g.setColor(new Color(0x2EB872));
        g.fill(new Ellipse2D.Double(.04, .04, .92, .92));
        g.setColor(WHITE);
        stroke(g, .12f);
        Path2D ck = new Path2D.Double();
        ck.moveTo(.28, .52); ck.lineTo(.44, .68); ck.lineTo(.73, .36);
        g.draw(ck);
    }

    private static void back(Graphics2D g) {
        g.setColor(new Color(0x8A94A6));
        stroke(g, .12f);
        Path2D p = new Path2D.Double();
        p.moveTo(.6, .2); p.lineTo(.3, .5); p.lineTo(.6, .8);
        g.draw(p);
    }

    private void num(Graphics2D g) {
        g.setColor(NUM);
        g.fill(new Ellipse2D.Double(.02, .02, .96, .96));
        g.setColor(WHITE);
        centerText(g, new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(.56f), String.valueOf(number), .5, .5);
    }

    // ------------------------------------------------------------------ 28.11.2026: опитувальники

    /** Ракета: «Більше ФПС». */
    private static void rocket(Graphics2D g) {
        Path2D flame = new Path2D.Double();
        flame.moveTo(.3, .62); flame.lineTo(.38, .7); flame.lineTo(.12, .94); flame.lineTo(.06, .88); flame.closePath();
        g.setColor(new Color(0xFF9F1C));
        g.fill(flame);
        g.setColor(new Color(0xFFD23F));
        Path2D in = new Path2D.Double();
        in.moveTo(.31, .66); in.lineTo(.34, .69); in.lineTo(.18, .86); in.lineTo(.15, .83); in.closePath();
        g.fill(in);
        Path2D body = new Path2D.Double();
        body.moveTo(.94, .06); body.curveTo(.7, .06, .5, .2, .36, .44); body.lineTo(.56, .64); body.curveTo(.8, .5, .94, .3, .94, .06);
        body.closePath();
        g.setColor(new Color(0xE9EEF5));
        g.fill(body);
        g.setColor(new Color(0xE63946));
        Path2D finL = new Path2D.Double();
        finL.moveTo(.36, .44); finL.lineTo(.18, .42); finL.lineTo(.3, .3); finL.lineTo(.46, .32); finL.closePath();
        g.fill(finL);
        Path2D finR = new Path2D.Double();
        finR.moveTo(.56, .64); finR.lineTo(.58, .82); finR.lineTo(.7, .7); finR.lineTo(.68, .54); finR.closePath();
        g.fill(finR);
        Path2D nose = new Path2D.Double();
        nose.moveTo(.94, .06); nose.curveTo(.86, .06, .78, .08, .72, .11); nose.lineTo(.89, .28); nose.curveTo(.92, .22, .94, .14, .94, .06);
        nose.closePath();
        g.fill(nose);
        g.setColor(new Color(0x3D8BFD));
        g.fill(new Ellipse2D.Double(.58, .3, .14, .14));
        g.setColor(WHITE);
        g.fill(new Ellipse2D.Double(.61, .32, .05, .05));
    }

    /** Складена мапа з маршрутом і хрестиком: «Мапа». */
    private static void map(Graphics2D g) {
        double[] xs = {.06, .35, .65, .94};
        Color[] c = {new Color(0xBDE7A6), new Color(0x9ED98A), new Color(0xBDE7A6)};
        for (int i = 0; i < 3; i++) {
            Path2D p = new Path2D.Double();
            double t = i % 2 == 0 ? .14 : .2, b = i % 2 == 0 ? .8 : .86;
            double t2 = i % 2 == 0 ? .2 : .14, b2 = i % 2 == 0 ? .86 : .8;
            p.moveTo(xs[i], t); p.lineTo(xs[i + 1], t2); p.lineTo(xs[i + 1], b2); p.lineTo(xs[i], b); p.closePath();
            g.setColor(c[i]);
            g.fill(p);
        }
        g.setColor(new Color(0x6EC1FF));
        g.fill(new Ellipse2D.Double(.6, .56, .22, .16));
        g.setColor(new Color(0xE63946));
        g.setStroke(new BasicStroke(.045f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{.07f, .06f}, 0f));
        Path2D route = new Path2D.Double();
        route.moveTo(.16, .7); route.curveTo(.3, .5, .4, .72, .5, .5); route.curveTo(.56, .38, .66, .4, .72, .32);
        g.draw(route);
        stroke(g, .06f);
        g.draw(new java.awt.geom.Line2D.Double(.7, .22, .82, .34));
        g.draw(new java.awt.geom.Line2D.Double(.82, .22, .7, .34));
    }

    /** Сонце з променями: «Шейдери». */
    private static void sun(Graphics2D g) {
        g.setColor(new Color(0xFF9F1C));
        stroke(g, .07f);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            g.draw(new java.awt.geom.Line2D.Double(.5 + Math.cos(a) * .33, .5 + Math.sin(a) * .33, .5 + Math.cos(a) * .44, .5 + Math.sin(a) * .44));
        }
        g.setColor(new Color(0xFFD23F));
        g.fill(new Ellipse2D.Double(.24, .24, .52, .52));
        g.setColor(new Color(0xFFE98A));
        g.fill(new Ellipse2D.Double(.32, .3, .2, .16));
    }

    /** Дві ноти: «Атмосфера і звук». */
    private static void music(Graphics2D g) {
        g.setColor(new Color(0x9B5DE5));
        Path2D beam = new Path2D.Double();
        beam.moveTo(.36, .2); beam.lineTo(.86, .08); beam.lineTo(.86, .2); beam.lineTo(.36, .32); beam.closePath();
        g.fill(beam);
        g.fill(new Rectangle2D.Double(.36, .2, .07, .52));
        g.fill(new Rectangle2D.Double(.79, .1, .07, .5));
        g.fill(new Ellipse2D.Double(.14, .64, .29, .22));
        g.fill(new Ellipse2D.Double(.57, .52, .29, .22));
        g.setColor(new Color(0xC9A7F2));
        g.fill(new Ellipse2D.Double(.19, .67, .1, .07));
        g.fill(new Ellipse2D.Double(.62, .55, .1, .07));
    }

    /** Гайковий ключ: «Зручність». */
    private static void wrench(Graphics2D g) {
        java.awt.geom.Area head = new java.awt.geom.Area(new Ellipse2D.Double(.5, .06, .44, .44));
        head.subtract(new java.awt.geom.Area(new Rectangle2D.Double(.64, 0, .16, .3)));
        head = head.createTransformedArea(java.awt.geom.AffineTransform.getRotateInstance(Math.PI / 4, .72, .28));
        Path2D h = new Path2D.Double();
        h.moveTo(.58, .34); h.lineTo(.66, .42); h.lineTo(.24, .9); h.curveTo(.2, .95, .1, .95, .08, .9);
        h.curveTo(.04, .86, .06, .8, .1, .76); h.closePath();
        head.add(new java.awt.geom.Area(h));
        g.setColor(new Color(0x8A94A6));
        g.fill(head);
        g.setColor(new Color(0xC3CAD6));
        g.fill(new Ellipse2D.Double(.12, .8, .07, .07));
    }

    /** Тека: «Вибрати теку вручну». */
    private static void folder(Graphics2D g) {
        g.setColor(new Color(0xE0A12E));
        g.fill(new RoundRectangle2D.Double(.06, .18, .38, .2, .08, .08));
        g.fill(new RoundRectangle2D.Double(.06, .26, .88, .6, .1, .1));
        g.setColor(new Color(0xFFC94A));
        Path2D front = new Path2D.Double();
        front.moveTo(.06, .4); front.lineTo(.94, .4); front.lineTo(.94, .8);
        front.curveTo(.94, .84, .92, .86, .88, .86); front.lineTo(.12, .86); front.curveTo(.08, .86, .06, .84, .06, .8);
        front.closePath();
        g.fill(front);
    }

    /** Блок трави: світи, «просто гра». */
    private static void grass(Graphics2D g) {
        Path2D top = new Path2D.Double();
        top.moveTo(.5, .08); top.lineTo(.92, .28); top.lineTo(.5, .48); top.lineTo(.08, .28); top.closePath();
        g.setColor(new Color(0x6CC24A));
        g.fill(top);
        Path2D l = new Path2D.Double();
        l.moveTo(.08, .28); l.lineTo(.5, .48); l.lineTo(.5, .94); l.lineTo(.08, .74); l.closePath();
        g.setColor(new Color(0x9C6B43));
        g.fill(l);
        Path2D r = new Path2D.Double();
        r.moveTo(.92, .28); r.lineTo(.5, .48); r.lineTo(.5, .94); r.lineTo(.92, .74); r.closePath();
        g.setColor(new Color(0x7E5433));
        g.fill(r);
        // трава звисає на боки
        g.setColor(new Color(0x56A83A));
        Path2D gl = new Path2D.Double();
        gl.moveTo(.08, .28); gl.lineTo(.5, .48); gl.lineTo(.5, .58); gl.lineTo(.4, .52); gl.lineTo(.32, .52); gl.lineTo(.22, .44);
        gl.lineTo(.14, .44); gl.lineTo(.08, .38); gl.closePath();
        g.fill(gl);
        g.setColor(new Color(0x4A9431));
        Path2D gr = new Path2D.Double();
        gr.moveTo(.92, .28); gr.lineTo(.5, .48); gr.lineTo(.5, .56); gr.lineTo(.6, .52); gr.lineTo(.68, .54); gr.lineTo(.78, .44);
        gr.lineTo(.86, .44); gr.lineTo(.92, .36); gr.closePath();
        g.fill(gr);
    }


    // ------------------------------------------------------------------ 28.11.2026: редизайн налаштувань

    /** Кошик: видалення. */
    private static void trash(Graphics2D g) {
        g.setColor(new Color(0xE63946));
        g.fill(new RoundRectangle2D.Double(.38, .06, .24, .12, .06, .06));
        g.fill(new RoundRectangle2D.Double(.12, .14, .76, .12, .06, .06));
        Path2D b = new Path2D.Double();
        b.moveTo(.18, .3); b.lineTo(.82, .3); b.lineTo(.74, .9); b.curveTo(.73, .93, .71, .94, .68, .94);
        b.lineTo(.32, .94); b.curveTo(.29, .94, .27, .93, .26, .9); b.closePath();
        g.setColor(new Color(0xFF6B6B));
        g.fill(b);
        g.setColor(new Color(0xFFD6D6));
        stroke(g, .055f);
        for (double x : new double[]{.37, .5, .63}) g.draw(new Line2D.Double(x, .42, x, .82));
    }

    /** Терези: «Збалансовано». */
    private static void balance(Graphics2D g) {
        g.setColor(new Color(0x8A94A6));
        g.fill(new RoundRectangle2D.Double(.46, .14, .08, .7, .04, .04));
        g.fill(new RoundRectangle2D.Double(.28, .82, .44, .1, .06, .06));
        stroke(g, .05f);
        g.draw(new Line2D.Double(.12, .26, .88, .26));
        g.setColor(new Color(0xFFD23F));
        g.fill(new Ellipse2D.Double(.42, .08, .16, .16));
        g.setColor(new Color(0x6EC1FF));
        g.draw(new Line2D.Double(.14, .27, .05, .55));
        g.draw(new Line2D.Double(.14, .27, .27, .55));
        g.draw(new Line2D.Double(.86, .27, .73, .55));
        g.draw(new Line2D.Double(.86, .27, .95, .55));
        g.setColor(new Color(0x3D8BFD));
        g.fill(new Arc2D.Double(.02, .4, .28, .28, 180, 180, Arc2D.CHORD));
        g.fill(new Arc2D.Double(.7, .4, .28, .28, 180, 180, Arc2D.CHORD));
    }

    /** Зірка з блиском: «Красиво». */
    private static void star(Graphics2D g) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + Math.PI / 5 * i, r = i % 2 == 0 ? .44 : .19;
            double x = .5 + Math.cos(a) * r, y = .54 + Math.sin(a) * r;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        g.setColor(new Color(0xFFD23F));
        g.fill(p);
        g.setColor(new Color(0xFF9F1C));
        stroke(g, .03f);
        g.draw(p);
        g.setColor(new Color(0xFFF4C2));
        g.fill(new Ellipse2D.Double(.42, .38, .1, .1));
        g.setColor(new Color(0x9B5DE5));
        g.fill(new Ellipse2D.Double(.82, .08, .1, .1));
        g.fill(new Ellipse2D.Double(.08, .14, .07, .07));
    }

    /** Монітор: «Інший мій ПК». */
    private static void computer(Graphics2D g) {
        g.setColor(new Color(0x4A5568));
        g.fill(new RoundRectangle2D.Double(.06, .12, .88, .6, .1, .1));
        g.setColor(new Color(0x6EC1FF));
        g.fill(new RoundRectangle2D.Double(.12, .18, .76, .48, .05, .05));
        g.setColor(new Color(0x6CC24A));
        Path2D hill = new Path2D.Double();
        hill.moveTo(.12, .66); hill.curveTo(.3, .44, .46, .5, .56, .58); hill.curveTo(.66, .5, .78, .5, .88, .58); hill.lineTo(.88, .66); hill.closePath();
        g.fill(hill);
        g.setColor(new Color(0xFFD23F));
        g.fill(new Ellipse2D.Double(.66, .24, .12, .12));
        g.setColor(new Color(0x8A94A6));
        g.fill(new Rectangle2D.Double(.44, .72, .12, .12));
        g.fill(new RoundRectangle2D.Double(.28, .82, .44, .08, .06, .06));
    }

    /** Палітра художника: ресурспаки, вигляд. */
    /** Синій аркуш з білим кресленням будинку. */
    private static void blueprint(Graphics2D g) {
        g.setColor(new Color(0x2F6FD6));
        g.fill(new RoundRectangle2D.Double(.08, .1, .84, .8, .14, .14));
        g.setColor(new Color(255, 255, 255, 60));
        g.setStroke(new BasicStroke(.02f));
        for (int i = 1; i < 4; i++) {
            g.draw(new java.awt.geom.Line2D.Double(.08 + i * .21, .12, .08 + i * .21, .88));
            g.draw(new java.awt.geom.Line2D.Double(.1, .1 + i * .2, .9, .1 + i * .2));
        }
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(.06f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D h = new Path2D.Double();
        h.moveTo(.24, .5); h.lineTo(.5, .26); h.lineTo(.76, .5);
        h.moveTo(.3, .48); h.lineTo(.3, .74); h.lineTo(.7, .74); h.lineTo(.7, .48);
        h.moveTo(.44, .74); h.lineTo(.44, .58); h.lineTo(.56, .58); h.lineTo(.56, .74);
        g.draw(h);
    }

    private static void palette(Graphics2D g) {
        java.awt.geom.Area a = new java.awt.geom.Area(new Ellipse2D.Double(.06, .12, .88, .76));
        a.subtract(new java.awt.geom.Area(new Ellipse2D.Double(.56, .56, .2, .18)));
        g.setColor(new Color(0xF1D3A6));
        g.fill(a);
        Color[] c = {new Color(0xE63946), new Color(0xFFD23F), new Color(0x2EB872), new Color(0x3D8BFD), new Color(0x9B5DE5)};
        double[][] xy = {{.2, .4}, {.34, .24}, {.54, .2}, {.72, .3}, {.26, .6}};
        for (int i = 0; i < c.length; i++) {
            g.setColor(c[i]);
            g.fill(new Ellipse2D.Double(xy[i][0], xy[i][1], .14, .14));
        }
    }

    /**
     * Текст точно по центру точки (cx, cy) за межами самих гліфів, а не за метриками шрифту. 28.11.2026 (власник: цифри в кружечках і
     * «Esc» з'їхали вліво): іконка малюється в одиничному квадраті, шрифт там менший за піксель, і {@code stringWidth} округлювався до
     * цілого, тож центр рахувався криво. Контур гліфів не округлюється і заливається як фігура.
     */
    static void centerText(Graphics2D g, Font f, String s, double cx, double cy) {
        java.awt.font.GlyphVector gv = f.createGlyphVector(new java.awt.font.FontRenderContext(null, true, true), s);
        java.awt.geom.Rectangle2D b = gv.getVisualBounds();
        double mid = b.getCenterX();
        // 22.12.2026 (гаммер: «знов баг з цифрою в кружечку»): рамка «1» стояла точно по центру, але носик тягне її
        // вліво, а ніжка (майже вся фарба) була на піксель правіше. Цифри рівняються за масою, як бачить око
        if (!s.isEmpty() && Character.isDigit(s.charAt(0))) mid = massX(gv.getOutline(), mid);
        g.fill(gv.getOutline((float) (cx - mid), (float) (cy - b.getCenterY())));
    }

    /** Центр маси фігури по горизонталі (отвори в «0», «8» віднімаються: їхній контур обходиться в інший бік). */
    static double massX(Shape s, double usual) {
        double area = 0, moment = 0, sx = 0, sy = 0, px = 0, py = 0;
        double[] c = new double[6];
        for (java.awt.geom.PathIterator it = s.getPathIterator(null, .02); !it.isDone(); it.next()) {
            int kind = it.currentSegment(c);
            double x = kind == java.awt.geom.PathIterator.SEG_CLOSE ? sx : c[0], y = kind == java.awt.geom.PathIterator.SEG_CLOSE ? sy : c[1];
            if (kind == java.awt.geom.PathIterator.SEG_MOVETO) {
                sx = x;
                sy = y;
            } else {
                double cross = px * y - x * py;
                area += cross;
                moment += (px + x) * cross;
            }
            px = x;
            py = y;
        }
        return Math.abs(area) < 1e-6 ? usual : moment / (3 * area);
    }
}
