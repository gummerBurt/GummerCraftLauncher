/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 24.12.2026 (гаммер: «Чому не виходить домогтись ефекту "як у айфона"?»): картинка компонента для руху, знята НАПЕРЕД,
 * поки гравець нічого не робить. Логи справжніх ПК: сам рух панелі йшов рівно (кадр 1-2 мс), а між кліком і першим кадром
 * минало 14-26 мс, на ноутбуці 19-53: у цю мить знімалось усе вікно. Тепер на клік домальовується лише те, що змінилось.
 *
 * <p>Що змінилось, видно з самого малювання: усе у вікні йде через корінь ({@code MorphRootPane.isPaintingOrigin}), тож
 * кожна зміна проходить через paint компонента зі своєю ділянкою ({@link #painted}).</p>
 */
public abstract class Ahead {
    private static final int IDLE_MS = 350;
    /** Коли гравець востаннє щось натиснув чи крутив колесо, нс. */
    private static long touched;

    static {
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            int id = e.getID();
            if (id != java.awt.event.MouseEvent.MOUSE_RELEASED && id != java.awt.event.KeyEvent.KEY_RELEASED) touched = System.nanoTime();
        }, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
    }

    private final JComponent c;
    private final Still pic = new Still();
    private final List<Rectangle> dirty = new ArrayList<Rectangle>();
    private boolean all = true;
    private Object key;
    private final Timer idle = new Timer(IDLE_MS, e -> prepare());

    /** Те, що зараз малює само себе в шарі над вікном ({@link #over}). */
    private static JComponent upper;

    /**
     * 24.12.2026 (гаммер: «лаунчер почав трохи лагати після різдвяних прикрас»): Swing малює сніжинку разом з усім, що під
     * нею, і готові знімки вважали вікно зміненим: повне зняття кілька разів на секунду, а на клік знімка однаково не
     * було. Під тим, що рухається в шарі над вікном, нічого не змінилось. {@code run} малює {@code c} одразу
     * (paintImmediately); справжні зміни вікна Swing домалює сам і вже без цієї позначки.
     */
    public static void over(JComponent c, Runnable run) {
        JComponent was = upper;
        upper = c;
        try {
            run.run();
        } finally {
            upper = was;
        }
    }

    protected Ahead(JComponent c) {
        this.c = c;
        idle.setRepeats(false);
    }

    /** Зняти весь компонент у s; false: не вдалось. */
    protected abstract boolean take(Still s);

    /** Проба -Dgc.probeShot=true: чи та сама картинка, що наживо. */
    protected void check(Still s) {
    }

    /** Перемалювати в готовій картинці ділянку r. */
    protected abstract boolean patch(Still s, Rectangle r);

    /** Від чого залежить картинка, крім вмісту: місце у вікні, частка пікселя. */
    protected abstract Object key();

    /** Зараз можна знімати (нічого не рухається). */
    protected abstract boolean calm();

    /** Компонент щойно малювався наживо. */
    public void painted(Graphics g) {
        if (upper != null && upper != c && !SwingUtilities.isDescendingFrom(upper, c)) return;
        Rectangle r = g.getClipBounds();
        Rectangle whole = new Rectangle(0, 0, c.getWidth(), c.getHeight());
        r = r == null ? whole : r.intersection(whole);
        if (r.isEmpty()) return;
        // знімка ще немає, і відлік іде: не починати його знову, інакше напис на логотипі, що весь час рухається, не дав би
        // відліку дійти до кінця
        if (all && idle.isRunning()) return;
        if (!all) {
            add(r);
            long sum = 0;
            for (Rectangle k : dirty) sum += (long) k.width * k.height;
            if (sum * 4 <= (long) whole.width * whole.height) return;
        }
        old();
    }

    private void add(Rectangle r) {
        for (Rectangle k : dirty) if (k.contains(r)) return;
        for (int i = dirty.size() - 1; i >= 0; i--) {
            Rectangle k = dirty.get(i), u = k.union(r);
            if ((long) u.width * u.height <= 2L * ((long) k.width * k.height + (long) r.width * r.height)) {
                dirty.remove(i);
                r = u;
                i = dirty.size();
            }
        }
        dirty.add(r);
        if (dirty.size() > 12) few(dirty);
    }

    /**
     * 24.12.2026: забагато шматків: злити ті два, від яких найменше зайвого. Раніше тринадцятий шматок робив з усіх один
     * спільний прямокутник, і дрібні зміни в різних кутах вікна означали «змінилось усе».
     */
    static void few(List<Rectangle> l) {
        int a = 0, b = 1;
        long best = Long.MAX_VALUE;
        for (int i = 0; i < l.size(); i++) {
            for (int j = i + 1; j < l.size(); j++) {
                Rectangle p = l.get(i), q = l.get(j), u = p.union(q);
                long more = (long) u.width * u.height - (long) p.width * p.height - (long) q.width * q.height;
                if (more >= best) continue;
                best = more;
                a = i;
                b = j;
            }
        }
        Rectangle q = l.remove(b);
        l.set(a, l.get(a).union(q));
    }

    /** Картинка вже не та: зняти наново, коли все стихне. */
    public void old() {
        all = true;
        dirty.clear();
        if (!LookTheme.LITE) idle.restart();
    }

    private void prepare() {
        if (!all || LookTheme.LITE || !c.isShowing()) return;
        Window w = SwingUtilities.getWindowAncestor(c);
        if (w == null || !w.isActive()) { // вікно позаду гри: не працювати дарма, а пам'ять віддати
            pic.drop();
            return; // повернеться: Windows попросить перемалювати, і відлік почнеться знову
        }
        if (!calm() || System.nanoTime() - touched < 300_000_000L) {
            idle.restart();
            return;
        }
        key = key();
        if (!take(pic)) return;
        all = false;
        dirty.clear();
    }

    /** Віддати готову картинку в to; false: її немає чи вона вже не та, знімати як завжди. */
    boolean give(Still to) {
        if (all || !pic.ready() || !pic.fits(c) || !java.util.Objects.equals(key, key())) return false;
        // замовлене, але ще не намальоване: намалювати (і врахувати) зараз
        RepaintManager rm = RepaintManager.currentManager(c);
        rm.validateInvalidComponents();
        rm.paintDirtyRegions();
        if (all) return false;
        for (Rectangle r : dirty) if (!patch(pic, r)) {
            old();
            return false;
        }
        dirty.clear();
        check(pic);
        to.swap(pic);
        old();
        return true;
    }

    /** Картинка, що відслужила в русі: пам'ять під неї ще знадобиться. */
    void back(Still used) {
        if (used.ready()) pic.swap(used);
        old();
    }

    void drop() {
        pic.drop();
        all = true;
        dirty.clear();
    }
}
