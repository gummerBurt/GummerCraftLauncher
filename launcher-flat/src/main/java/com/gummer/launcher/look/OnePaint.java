/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 24.12.2026 (гаммер: «Анімація "10000" залагала», «головна знову в 3 фпс»): багато дрібних місць одного вікна за одне
 * виведення на екран.
 *
 * <p>З Direct3D кожен {@code paintImmediately} чекає, поки окремий потік Java ({@code D3DScreenUpdateManager}) покаже ВСЕ
 * вікно. 42 сніжинки по черзі: 12 мс замість 0,5, двадцять разів на секунду, і стільки ж кадрів губили сцени поверх. Без
 * Direct3D такого немає, тож проба без нього цього не бачила. Тут усі місця малюються в готову картинку вікна у
 * відеопам'яті, а на екран лягають разом.</p>
 */
public final class OnePaint {
    /** Коренева панель, що знає, з якою часткою пікселя Swing малює її на екрані (null: ще не малював). */
    interface Live {
        double[] fraction();
    }

    /** Частка пікселя з живого малювання root; was: відома досі. Знімки з іншим масштабом не рахуються. */
    static double[] fraction(JRootPane root, Graphics g, double[] was) {
        double[] f = Still.fractionOf(g);
        GraphicsConfiguration gc = root.getGraphicsConfiguration();
        return f != null && gc != null && ((Graphics2D) g).getTransform().getScaleX() == gc.getDefaultTransform().getScaleX() ? f : was;
    }

    /** Коренева панель вікон-діалогів («Крамничка», «Прикраси», сторінка гравця). */
    static final class Root extends JRootPane implements Live {
        private double[] live;

        @Override
        public void paint(Graphics g) {
            live = OnePaint.fraction(this, g, live);
            super.paint(g);
        }

        @Override
        public double[] fraction() {
            return live;
        }
    }

    /** Проба: малювати через картинку і без Direct3D. */
    private static final boolean ALWAYS = Boolean.getBoolean("gc.onePaint");
    private static final int KEEP_MS = 3000;
    private static final Map<JRootPane, Still> PICS = new WeakHashMap<JRootPane, Still>();
    /** Нічого не рухається: відеопам'ять віддати. */
    private static final Timer IDLE = new Timer(KEEP_MS, e -> drop());

    static {
        IDLE.setRepeats(false);
    }

    private final Map<JComponent, List<Rectangle>> spots = new LinkedHashMap<JComponent, List<Rectangle>>();

    /** Перемалювати ділянку r компонента c. */
    public OnePaint add(JComponent c, Rectangle r) {
        List<Rectangle> l = spots.get(c);
        if (l == null) spots.put(c, l = new ArrayList<Rectangle>());
        l.add(r);
        return this;
    }

    /** Намалювати все додане зараз. Потік Swing. */
    public void paint() {
        Map<JRootPane, List<JComponent>> by = new LinkedHashMap<JRootPane, List<JComponent>>();
        for (JComponent c : spots.keySet()) {
            JRootPane root = SwingUtilities.getRootPane(c);
            if (root == null || !c.isShowing()) continue;
            List<JComponent> l = by.get(root);
            if (l == null) by.put(root, l = new ArrayList<JComponent>());
            l.add(c);
        }
        for (Map.Entry<JRootPane, List<JComponent>> e : by.entrySet()) {
            if (!together(e.getKey(), e.getValue())) for (JComponent c : e.getValue()) apart(c);
        }
    }

    private boolean together(JRootPane root, List<JComponent> l) {
        int n = 0;
        for (JComponent c : l) n += spots.get(c).size();
        double[] f = root instanceof Live ? ((Live) root).fraction() : null;
        if (n < 2 || f == null || !ALWAYS && (ScreenGuard.moving() || !Still.fast(root))) return false;
        List<Rectangle> at = new ArrayList<Rectangle>(n);
        List<JComponent> who = new ArrayList<JComponent>(n);
        for (JComponent c : l) {
            Rectangle seen = c.getVisibleRect();
            for (Rectangle r : spots.get(c)) {
                Rectangle v = r.intersection(seen);
                if (v.isEmpty()) continue;
                at.add(Within.rect(c, v, root));
                who.add(c);
            }
        }
        if (at.isEmpty()) return true;
        inside(root, at, who);
        Still pic = PICS.get(root);
        if (pic == null) PICS.put(root, pic = new Still());
        IDLE.restart();
        return pic.pieces(root, f, at, (i, g) -> as(who.get(i), () -> root.paint(g)));
    }

    /**
     * 29.12.2026: ділянка всередині іншої (рамка аватарки на рухомому фоні сторінки) вже намальована разом з нею, а
     * малювалась двічі. Шарів над вікном це не стосується: {@link Ahead#over} мусить знати про кожен.
     */
    private static void inside(JRootPane root, List<Rectangle> at, List<JComponent> who) {
        for (JComponent c : who) if (!SwingUtilities.isDescendingFrom(c, root.getContentPane())) return;
        for (int i = at.size() - 1; i >= 0; i--) {
            for (int j = 0; j < at.size(); j++) {
                if (i == j || !at.get(j).contains(at.get(i))) continue;
                at.remove(i);
                who.remove(i);
                break;
            }
        }
    }

    private void apart(JComponent c) {
        JRootPane root = SwingUtilities.getRootPane(c);
        GraphicsConfiguration gc = root == null ? null : root.getGraphicsConfiguration();
        double sx = gc == null ? 1 : gc.getDefaultTransform().getScaleX(), sy = gc == null ? 1 : gc.getDefaultTransform().getScaleY();
        as(c, () -> {
            if (sx == Math.rint(sx) && sy == Math.rint(sy)) {
                for (Rectangle r : spots.get(c)) c.paintImmediately(r.x, r.y, r.width, r.height);
                return;
            }
            Rectangle seen = c.getVisibleRect();
            for (Rectangle r : spots.get(c)) {
                Rectangle v = r.intersection(seen);
                if (!v.isEmpty()) root.paintImmediately(even(Within.rect(c, v, root), sx, sy));
            }
        });
    }

    /**
     * 24.12.2026 (тікет #625: сніг лишав за собою білі сліди, NVIDIA без Direct3D, 125%): при дробовому масштабі Swing
     * округлює до пікселя від початку кожної ділянки, тож та сама сніжинка в сусідніх ділянках лягала на піксель
     * інакше, і зайвий рядок уже ніхто не стирав. Ділянка з запасом у піксель починається там, де логічний піксель
     * збігається з пікселем екрана (125%: кожен четвертий), тому округлення скрізь однакове.
     */
    static Rectangle even(Rectangle r, double sx, double sy) {
        int gx = step(sx), gy = step(sy);
        int x = Math.floorDiv(r.x - 1, gx) * gx, y = Math.floorDiv(r.y - 1, gy) * gy;
        int right = -Math.floorDiv(-(r.x + r.width + 1), gx) * gx, low = -Math.floorDiv(-(r.y + r.height + 1), gy) * gy;
        return new Rectangle(x, y, right - x, low - y);
    }

    /** Через скільки логічних пікселів межа знову збігається з пікселем екрана. */
    static int step(double scale) {
        for (int n = 1; n <= 20; n++) if (Math.abs(n * scale - Math.rint(n * scale)) < 1e-4) return n;
        return 1;
    }

    /** Шар над вікном (сніг, салют, ялинка): саме вікно під ним не змінилось ({@link Ahead#over}). */
    private static void as(JComponent c, Runnable run) {
        JRootPane root = SwingUtilities.getRootPane(c);
        if (root != null && !SwingUtilities.isDescendingFrom(c, root.getContentPane())) Ahead.over(c, run);
        else run.run();
    }

    private static void drop() {
        for (Still s : PICS.values()) s.drop();
        PICS.clear();
    }
}
