/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import java.awt.*;
import java.awt.geom.*;

/** 23.12.2026: іконки значків за досягнення для {@link FunIcon}: той самий квадрат 0..1, прості форми, щоб читались і в 14 px. */
final class AwardIcons {

    private AwardIcons() {
    }

    private static Path2D path(double... xy) {
        Path2D p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        p.closePath();
        return p;
    }

    private static void line(Graphics2D g, float w) {
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    /** Два зчеплені кільця: «Нерозлучні». */
    static void rings(Graphics2D g) {
        line(g, .13f);
        g.setColor(new Color(0xFFB300));
        g.draw(new Ellipse2D.Double(.1, .27, .46, .46)); // edge-ok: лінія малюнка, не рамка
        g.setColor(new Color(0x3D8BFD));
        g.draw(new Ellipse2D.Double(.44, .27, .46, .46)); // edge-ok: лінія малюнка, не рамка
        g.setColor(new Color(0xFFB300)); // перше кільце згори над другим: видно, що вони зчеплені
        g.draw(new Arc2D.Double(.1, .27, .46, .46, 5, 50, Arc2D.OPEN));
    }

    /** Місяць і зірка: «Вечір удався». */
    static void moon(Graphics2D g) {
        Area m = new Area(new Ellipse2D.Double(.08, .1, .8, .8));
        m.subtract(new Area(new Ellipse2D.Double(.34, .02, .7, .7)));
        g.setColor(new Color(0xFFD23F));
        g.fill(m);
        g.setColor(new Color(0x9B5DE5));
        g.fill(star(.72, .34, .2, .08, 4));
    }

    private static Path2D star(double cx, double cy, double out, double in, int points) {
        double[] xy = new double[points * 4];
        for (int i = 0; i < points * 2; i++) {
            double a = -Math.PI / 2 + Math.PI / points * i, r = i % 2 == 0 ? out : in;
            xy[i * 2] = cx + Math.cos(a) * r;
            xy[i * 2 + 1] = cy + Math.sin(a) * r;
        }
        return path(xy);
    }

    /** Кубок: «Народний збирач». */
    static void trophy(Graphics2D g) {
        g.setColor(new Color(0xE8960C));
        line(g, .08f);
        g.draw(new Arc2D.Double(.07, .14, .3, .32, 90, 180, Arc2D.OPEN));
        g.draw(new Arc2D.Double(.63, .14, .3, .32, -90, 180, Arc2D.OPEN));
        g.fill(new Rectangle2D.Double(.44, .56, .12, .2));
        g.fill(new RoundRectangle2D.Double(.26, .76, .48, .15, .06, .06));
        Path2D cup = new Path2D.Double();
        cup.moveTo(.22, .08);
        cup.lineTo(.78, .08);
        cup.curveTo(.78, .42, .7, .62, .5, .62);
        cup.curveTo(.3, .62, .22, .42, .22, .08);
        cup.closePath();
        g.setColor(new Color(0xFFC928));
        g.fill(cup);
        g.setColor(new Color(0xFFF0B0));
        g.fill(new RoundRectangle2D.Double(.31, .16, .09, .24, .08, .08));
    }

    /** Рятувальний круг: «Рятівник». */
    static void buoy(Graphics2D g) {
        Shape ring = ring(.5, .5, .45, .19);
        g.setColor(Color.WHITE);
        g.fill(ring);
        Shape was = g.getClip();
        g.clip(ring);
        g.setColor(new Color(0xE63946));
        for (int i = 0; i < 4; i++) g.fill(new Arc2D.Double(-.1, -.1, 1.2, 1.2, 22.5 + i * 90, 45, Arc2D.PIE));
        g.setClip(was);
        g.setColor(new Color(0xB9252F));
        line(g, .035f);
        g.draw(new Ellipse2D.Double(.05, .05, .9, .9)); // edge-ok: лінія малюнка, не рамка
        g.draw(new Ellipse2D.Double(.31, .31, .38, .38)); // edge-ok: лінія малюнка, не рамка
    }

    private static Area ring(double cx, double cy, double out, double in) {
        Area a = new Area(new Ellipse2D.Double(cx - out, cy - out, out * 2, out * 2));
        a.subtract(new Area(new Ellipse2D.Double(cx - in, cy - in, in * 2, in * 2)));
        return a;
    }

    /** Голова дракона Енду спереду: чорна, фіолетові очі, роги. */
    static void dragon(Graphics2D g) {
        g.setColor(new Color(0x8E8A99));
        g.fill(path(.2, .3, .16, .04, .36, .26));
        g.fill(path(.8, .3, .84, .04, .64, .26));
        g.setColor(new Color(0x2B2733));
        g.fill(new RoundRectangle2D.Double(.12, .22, .76, .46, .14, .14));
        g.setColor(new Color(0x3D3748));
        g.fill(new RoundRectangle2D.Double(.24, .52, .52, .4, .12, .12));
        g.setColor(new Color(0xD65BFF));
        g.fill(path(.2, .38, .43, .46, .43, .55, .22, .51));
        g.fill(path(.8, .38, .57, .46, .57, .55, .78, .51));
        g.setColor(new Color(0x17141C));
        g.fill(new Ellipse2D.Double(.34, .66, .09, .08));
        g.fill(new Ellipse2D.Double(.57, .66, .09, .08));
    }

    /** Три голови візера: «Повелитель візерів». */
    static void wither(Graphics2D g) {
        skull(g, .02, .36, .34);
        skull(g, .64, .36, .34);
        skull(g, .24, .1, .52);
        g.setColor(new Color(0x2F2F33));
        g.fill(new RoundRectangle2D.Double(.44, .62, .12, .32, .04, .04));
        g.fill(new RoundRectangle2D.Double(.28, .72, .44, .08, .04, .04));
        g.fill(new RoundRectangle2D.Double(.34, .84, .32, .07, .04, .04));
    }

    private static void skull(Graphics2D g, double x, double y, double s) {
        g.setColor(new Color(0x3B3B41));
        g.fill(new RoundRectangle2D.Double(x, y, s, s, s * .2, s * .2));
        g.setColor(new Color(0xBFE6FF));
        g.fill(new Rectangle2D.Double(x + s * .14, y + s * .36, s * .26, s * .18));
        g.fill(new Rectangle2D.Double(x + s * .6, y + s * .36, s * .26, s * .18));
        g.fill(new Rectangle2D.Double(x + s * .24, y + s * .7, s * .52, s * .11));
    }

    /** Медаль на стрічці: «Ветеран збірки». */
    static void medal(Graphics2D g) {
        g.setColor(new Color(0x3D8BFD));
        g.fill(path(.2, .04, .42, .04, .6, .48, .42, .52));
        g.setColor(new Color(0x2467C9));
        g.fill(path(.8, .04, .58, .04, .4, .48, .58, .52));
        g.setColor(new Color(0xE8960C));
        g.fill(new Ellipse2D.Double(.22, .38, .56, .56));
        g.setColor(new Color(0xFFC928));
        g.fill(new Ellipse2D.Double(.28, .44, .44, .44));
        g.setColor(new Color(0xFFF6D6));
        g.fill(star(.5, .67, .17, .07, 5));
    }

    /** Компас: «Мандрівник». */
    static void compass(Graphics2D g) {
        g.setColor(new Color(0x7D8798));
        g.fill(new Ellipse2D.Double(.04, .04, .92, .92));
        g.setColor(new Color(0xF3F6FA));
        g.fill(new Ellipse2D.Double(.14, .14, .72, .72));
        g.setColor(new Color(0xE63946));
        g.fill(path(.74, .26, .58, .58, .42, .42));
        g.setColor(new Color(0x4A5568));
        g.fill(path(.26, .74, .42, .42, .58, .58));
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(.45, .45, .1, .1));
    }

    /** Літери «GC» з іконки лаунчера, клітинка 5 на 5 на літеру. */
    private static final String[][] GC = {{"01111", "11000", "11011", "11001", "01111"}, {"01111", "11000", "11000", "11000", "01111"}};

    /**
     * «Гравець ГК»: зелена плитка з «GC», як на іконці лаунчера. 23.12.2026: була біла «Г» на блоці трави з коричневим
     * низом, і гаммер прочитав її як зовсім інше слово, тому тут без коричневого і без самої «Г».
     */
    static void gc(Graphics2D g) {
        g.setColor(new Color(0x7DF442));
        g.fill(new RoundRectangle2D.Double(.02, .02, .96, .96, .2, .2));
        g.setColor(new Color(0x14602A));
        g.fill(new RoundRectangle2D.Double(.09, .09, .82, .82, .1, .1));
        double w = .066, h = w * 1.35, x = .5 - 5.5 * w, y = .5 - 2.5 * h;
        Area letters = new Area(); // одна фігура: між клітинками не видно швів згладжування
        for (int l = 0; l < 2; l++) {
            for (int r = 0; r < 5; r++) {
                for (int c = 0; c < 5; c++) {
                    if (GC[l][r].charAt(c) == '1') letters.add(new Area(new Rectangle2D.Double(x + (l * 6 + c) * w, y + r * h, w * 1.02, h * 1.02)));
                }
            }
        }
        g.setColor(Color.WHITE);
        g.fill(letters);
    }
}
