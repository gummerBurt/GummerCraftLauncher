/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * 19.12.2026 (гаммер: «роби всі»): перехід чи рух великого компонента з усім, що на ньому (фон вікна з кнопками, вікно зі
 * склом), двома готовими картинками {@link Still}: «як було» і «як буде». Кадр це картинка «було» і поверх неї
 * картинка «буде» з прозорістю; усе, що лежить над фоном, в обох однакове, тож результат той самий, що і наживо.
 *
 * <p>Що рухається інакше (логотип, напис біля нього) і що змінилось уже під час переходу (наведення миші, пульс
 * кнопок), малюється наживо своїм прямокутником поверх картинки. Змінилась велика частина (готовий якісний
 * фон): обидві картинки знімаються ще раз, не більше трьох разів, далі наживо, як раніше.</p>
 *
 * <p>Картинки діють лише в кадрах, які малює сам перехід ({@link #frame}); звичайне перемальовування Swing завжди
 * йде наживо. Усе в потоці Swing.</p>
 */
public final class Stills {
    private static final Logger log = Logger.getLogger(Stills.class.getName());
    private static final String KEY = "gc.stills";
    private static final boolean PROBE = Boolean.getBoolean("gc.probeShot"), LOG = Boolean.getBoolean("gc.paceLog");

    private static int frames;

    /** Кадр переходу чи руху: лише тут компоненти беруть картинки замість малювання. */
    public static void frame(Runnable paint) {
        frames++;
        try {
            paint.run();
        } finally {
            frames--;
        }
    }

    public static boolean inFrame() {
        return frames > 0;
    }

    /** Панель поверх вікна (чат), що міняє скло разом з фоном: теж перетікає картинками. */
    public interface Guest {
        /** Зняти себе: after = false, поки вікно «як було», true, коли воно «як буде». */
        void take(boolean after);

        /** Перехід скінчився чи його перервано. */
        void end();
    }

    private static java.lang.ref.WeakReference<Guest> guest;
    private static float guestAlpha;

    public static void setGuest(Guest g) {
        guest = new java.lang.ref.WeakReference<Guest>(g);
    }

    private static Guest guest() {
        return guest == null ? null : guest.get();
    }

    /** Частка переходу фону для гостя: 0 «як було», 1 «як буде». */
    public static float guestAlpha() {
        return guestAlpha;
    }

    private final JComponent c;
    private final Still.Real real;
    private Still a = new Still();
    private final Still b = new Still();
    private final List<Rectangle> live = new ArrayList<Rectangle>();
    private boolean on, taking, stale, hosts;
    private double[] liveFrac;
    private Point liveAt;

    /** Картинка з часткою пікселя живого малювання, якщо компонент відтоді не зрушив. */
    private Still fresh(Still s, Point at) {
        if (liveFrac != null && at.equals(liveAt)) s.fraction(liveFrac[0], liveFrac[1]);
        else s.fraction(Double.NaN, Double.NaN);
        return s;
    }
    /** 24.12.2026: знімок вікна, готовий ще до кліку. */
    private final Ahead ahead;

    private Point place() {
        return Within.point(c, 0, 0, SwingUtilities.getRootPane(c));
    }

    private Ahead ahead() {
        return new Ahead(c) {
            @Override
            protected boolean take(Still s) {
                long t0 = System.nanoTime();
                taking = true;
                try {
                    return fresh(s, place()).take(c, place(), real);
                } finally {
                    taking = false;
                    if (LOG) log.info("Motion picture of " + c.getClass().getSimpleName() + " ahead in " + (System.nanoTime() - t0) / 1000000L + " ms");
                }
            }

            @Override
            protected boolean patch(Still s, Rectangle r) {
                taking = true;
                try {
                    return s.patch(c, place(), real, r);
                } finally {
                    taking = false;
                }
            }

            @Override
            protected void check(Still s) {
                if (!PROBE) return;
                taking = true;
                try {
                    log.info("Ahead probe: " + Still.compare(c, place(), real, g -> s.draw(g, c, 1f), java.util.Collections.<Rectangle>emptyList()));
                } finally {
                    taking = false;
                }
            }

            @Override
            protected Object key() {
                return place() + " " + (liveFrac == null ? "" : liveFrac[0] + " " + liveFrac[1]);
            }

            @Override
            protected boolean calm() {
                return !on && !frozen && !taking && !expecting();
            }
        };
    }

    private int retakes;
    private float alpha;
    private Runnable before, after, restore;
    /** На екрані тримається знімок «як було», нового вигляду ще немає ({@link #freeze}). */
    private boolean frozen;
    /** Перехід зі знімком, зробленим до зміни сторінки: усе вікно йде картинками від початку до кінця. */
    private boolean swap;
    /** Одна картинка під рухом чогось над компонентом ({@link #hold}). */
    private boolean holding;
    private Timer thaw;
    private static int aside;

    /** Поки працює r, компоненти малюються справжніми, а не картинками (знімок вікна для скла). */
    public static void real(Runnable r) {
        aside++;
        try {
            r.run();
        } finally {
            aside--;
        }
    }

    /** Вікно зараз малюється у знімок для скла, а не на екран. */
    static boolean isAside() {
        return aside > 0;
    }

    /** real: {@code super.paint} компонента; сам компонент у своєму paint спершу питає {@link #paint}. */
    public Stills(JComponent c, Still.Real real) {
        this.c = c;
        this.real = real;
        ahead = ahead();
        c.putClientProperty(KEY, this);
        final Timer settled = new Timer(350, e -> Still.prepare(c));
        settled.setRepeats(false);
        c.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                settled.restart(); // розмір устоявся: буфери переходу наперед
            }
        });
    }

    /** Почалась гра: готові знімки вікон прибрати. */
    static void forget() {
        for (Window w : Window.getWindows()) {
            Stills s = w instanceof RootPaneContainer ? of(((RootPaneContainer) w).getContentPane()) : null;
            if (s != null) s.ahead.drop();
        }
    }

    /** Картинки першого компонента з ними всередині root, або null. */
    public static Stills of(Component root) {
        if (root instanceof JComponent) {
            Object s = ((JComponent) root).getClientProperty(KEY);
            if (s instanceof Stills) return (Stills) s;
        }
        if (root instanceof Container) for (Component k : ((Container) root).getComponents()) {
            Stills s = of(k);
            if (s != null) return s;
        }
        return null;
    }

    public boolean on() {
        return on;
    }

    public JComponent component() {
        return c;
    }

    /** Зараз знімаються картинки (компонент може запам'ятати, де в нього рухоме: {@link #live}). */
    public boolean taking() {
        return taking && after != null && !swap; // під рухом панелі логотип стоїть, він у картинці
    }

    /**
     * 19.12.2026 (тест 1.46, гаммер: «бачу як робочий стіл на фоні переміщається на середину екрану і потім зникає»):
     * змінюється ціла сторінка вікна (збірка, «Робочий стіл», Modrinth). Знімок «як було» робиться тут, ДО будь-яких
     * змін, і стоїть на екрані, доки готується новий вигляд; наступний {@link #begin} перетікає з нього. Раніше стару
     * сторінку показували ще раз заради картинки вже в новій розкладці (вона з'їжджала вниз), а поки готувався якісний
     * фон, на екрані вже стояла нова сторінка.
     */
    public boolean freeze() {
        if (frozen) return true;
        if (LookTheme.LITE || !c.isShowing() || c.getWidth() <= 0 || c.getHeight() <= 0) return false;
        Point at = Within.point(c, 0, 0, SwingUtilities.getRootPane(c));
        Still now = new Still();
        boolean ok;
        if (on && !holding) { // посеред переходу: те, що зараз на екрані
            ok = fresh(now, at).take(c, at, g -> frame(() -> {
                boolean all = swap;
                if (!paint(g)) whole(g);
                else if (!all && above != null) above.paint(g);
            }));
        } else {
            ok = ahead.give(now);
            taking = true;
            try {
                if (!ok) ok = fresh(now, at).take(c, at, this::whole);
                else if (above != null) ok = now.patch(c, at, above, new Rectangle(0, 0, c.getWidth(), c.getHeight()));
            } finally {
                taking = false;
            }
        }
        end();
        if (!ok) {
            now.drop();
            return false;
        }
        a = now;
        frozen = true;
        expectAt = System.nanoTime();
        // перехід так і не почався: не лишати вікно зі старою картинкою
        thaw = new Timer(700, e -> {
            if (!frozen) return;
            end();
            c.repaint();
        });
        thaw.setRepeats(false);
        thaw.start();
        return true;
    }

    private Still.Real above;

    /** Шари, що лежать над компонентом (кнопки редактора інтерфейсу, look.UiPlace): у переході сторінки вони в картинках. */
    public void setAbove(Still.Real above) {
        this.above = above;
    }

    private void whole(Graphics g) {
        real.paint(g);
        if (above != null) above.paint(g);
    }

    /** Шари над компонентом зараз у картинці: самим їм малюватись не треба. */
    public boolean covers() {
        return !taking && aside == 0 && swapping();
    }

    public boolean frozen() {
        return frozen;
    }

    /** Увесь компонент іде картинками (змінилась сторінка), а не лише його фон. */
    public boolean swapping() {
        return frozen || on && swap;
    }

    /** Буде новий перехід: попередній прибрати; перехід сторінки продовжити з того, що на екрані. */
    public void next() {
        if (frozen) return;
        holdTaken = true; // ті, хто чекає (afterTaken), чекають уже на новий перехід
        try {
            if (on && swap) freeze();
            else end();
        } finally {
            holdTaken = false;
        }
        expectAt = System.nanoTime(); // за мить почнеться перехід фону
    }

    /** end() усередині next() і begin(): чергу afterTaken не запускати, перехід ось-ось почнеться. */
    private boolean holdTaken;

    /** Компонент саме малюється у знімок, а не на екран. */
    public boolean drawing() {
        return taking;
    }

    /**
     * Почати перехід: before ставить компонент у стан «як було», after у стан «як буде», restore повертає стан переходу.
     *
     * @param hosts разом з ним перетікає панель поверх вікна ({@link Guest})
     */
    public boolean begin(Runnable before, Runnable after, Runnable restore, boolean hosts) {
        boolean page = frozen;
        if (!page) {
            holdTaken = true;
            try {
                end();
            } finally {
                holdTaken = false;
            }
        }
        if (LookTheme.LITE || !c.isShowing() || c.getWidth() <= 0 || c.getHeight() <= 0) {
            end();
            return false;
        }
        swap = page;
        this.before = before;
        this.after = after;
        this.restore = restore;
        this.hosts = hosts;
        retakes = 0;
        live.clear();
        // усе, що вже чекає на малювання (вибраний рядок, нові кнопки), спершу на екран: інакше воно прийшло б після знімка
        // і картинки довелось би знімати ще раз
        flush();
        boolean ok = takeBoth();
        frozen = false;
        if (thaw != null) thaw.stop();
        expectAt = 0;
        begunAt = System.nanoTime();
        clean = 0;
        if (!ok) runTaken();
        return ok;
    }

    /*
     * 20.12.2026 (гаммер: «якщо відкрити боковий чат і перейти на робочий стіл, боковий чат закривається в 3 фпс»).
     * Клік по рядку столу і згортав панель, і міняв сторінку (чи фон збірки). Перехід знімав вікно в картинки (проба:
     * 25-60 мс) і на перших кадрах ще раз (сторінка столу домальовує плитки: 14-43 мс), а це вже посеред руху панелі, і
     * її кадри стояли. Тепер те, що має рухатись разом з переходом, чекає ({@link #afterTaken}), доки картинки знято і
     * два кадри поспіль (не раніше ніж за 60 мс) обійшлись без повторного знімка: одна пауза до руху, а не ривки в ньому.
     */
    private final List<Runnable> taken = new ArrayList<Runnable>();
    /** Перехід оголошено ({@link #next}, {@link #freeze}), картинок ще немає; 0: ні. */
    private long expectAt;
    private long begunAt;
    private int clean;

    /** Перехід оголошено, але ще не почато (не довше 300 мс: далі вважаємо, що його не буде). */
    private boolean expecting() {
        return expectAt != 0 && System.nanoTime() - expectAt < 300_000_000L;
    }

    /** 23.12.2026: перехід ось-ось почнеться і сам зніме нове скло гостя ({@link Guest#take}): окремо його не знімати. */
    public boolean coming() {
        return expecting();
    }

    /** r одразу, якщо переходу немає, інакше коли картинки переходу знято і вони не перезнімаються. */
    public void afterTaken(Runnable r) {
        if (!frozen && !expecting() && !(on && !holding)) r.run();
        else taken.add(r);
    }

    private void runTaken() {
        if (taken.isEmpty()) return;
        List<Runnable> l = new ArrayList<Runnable>(taken);
        taken.clear();
        for (Runnable r : l) r.run();
    }

    private void flush() {
        RepaintManager rm = RepaintManager.currentManager(c);
        rm.validateInvalidComponents();
        rm.paintDirtyRegions();
    }

    /** Одна картинка: компонент стоїть, рухається щось поверх нього. Змінився сам: {@link #refresh}, далі {@link #alpha}. */
    public boolean hold() {
        if (on || frozen || LookTheme.LITE || !c.isShowing()) return false;
        before = after = restore = null;
        swap = false;
        holding = true;
        hosts = false;
        retakes = 0;
        live.clear();
        return takeBoth();
    }

    /** Це картинка під рухом ({@link #hold}), а не перехід. */
    public boolean holding() {
        return on && holding;
    }

    private boolean takeBoth() {
        long t0 = System.nanoTime();
        Point at = Within.point(c, 0, 0, SwingUtilities.getRootPane(c));
        boolean ok, given = holding && ahead.give(a);
        taking = true;
        try {
            if (before != null) before.run();
            ok = given || (swap ? a.ready() : fresh(a, at).take(c, at, real));
            if (hosts && guest() != null && !(swap && retakes > 0)) guest().take(false);
            if (after != null && ok) {
                after.run();
                ok = fresh(b, at).take(c, at, swap ? this::whole : real);
                if (hosts && guest() != null) guest().take(true);
            }
        } finally {
            if (restore != null) restore.run();
            taking = false;
        }
        stale = false;
        on = ok;
        if (!ok) {
            a.drop();
            b.drop();
        }
        if (LOG) log.info("Motion picture of " + c.getClass().getSimpleName() + (given ? " (ready)" : "") + (swap ? " (page)" : "") + ": " + ok + " in " + (System.nanoTime() - t0) / 1000000L
                + " ms" + (retakes > 0 ? ", again " + retakes : "") + ", live " + live);
        return ok;
    }

    /** Ділянка, яку в кадрах малювати наживо. */
    public void live(Rectangle r) {
        if (r == null || r.isEmpty() || swap) return; // сторінка змінюється вся: наживо видно було б уже нову
        for (Rectangle k : live) if (k.contains(r)) return;
        r = new Rectangle(r);
        // сусідні ділянки (плашки в ряд) одним прямокутником: кожна окрема це ще один прохід по всіх кнопках вікна
        for (int i = live.size() - 1; i >= 0; i--) {
            Rectangle k = live.get(i), u = k.union(r);
            if ((long) u.width * u.height <= 2L * ((long) k.width * k.height + (long) r.width * r.height)) {
                live.remove(i);
                r = u;
                i = live.size();
            }
        }
        live.add(r);
        if (live.size() > 16) {
            Rectangle u = new Rectangle(live.get(0));
            for (Rectangle k : live) u.add(k);
            live.clear();
            live.add(u);
        }
    }

    /** Частка переходу (та сама, з якою наживо лягає новий фон). Кличеться перед кожним кадром. */
    public void alpha(float f) {
        alpha = f;
        if (hosts) guestAlpha = f;
        boolean retook = false;
        if (on && stale) {
            if (retakes++ < 3) {
                flush();
                live.clear();
                takeBoth();
                retook = true;
            } else if (swap) {
                stale = false; // решту видно після переходу: обрив показав би нову сторінку одразу
            } else {
                end();
            }
        }
        if (on && !holding && !taken.isEmpty()) { // afterTaken: картинки встоялись?
            clean = retook ? 0 : clean + 1;
            if (clean >= 2 && System.nanoTime() - begunAt >= 60_000_000L) runTaken();
        }
        if (PROBE && on && !swap && b.ready() && f > 0.35f && !probed) {
            probed = true;
            log.info("Stills probe " + c.getClass().getSimpleName() + " at " + f + ": "
                    + Still.compare(c, Within.point(c, 0, 0, SwingUtilities.getRootPane(c)), real, g -> frame(() -> paint(g)), live) + ", live " + live.size());
        }
    }

    private boolean probed;

    /** Картинки застаріли (компонент сам знає, що змінив): зняти ще раз перед наступним кадром. */
    public void refresh() {
        if (on && !taking) stale = true;
    }

    /**
     * Те саме для одної картинки ({@link #hold}), коли змінилась лише ділянка r: перемалювати тільки її (і те, що Swing
     * уже малював сам). 19.12.2026 (гаммер: «шторка з чатом знов стала мати менше фпс»): плашки акаунта і скінів
     * ховаються посеред виїзду, і через них картинка всього вікна знімалась наново: один кадр 9-18 мс, видимий ривок.
     */
    public void refresh(Rectangle r) {
        if (!on || taking) return;
        if (b.ready() || r == null) {
            stale = true;
            return;
        }
        flush();
        if (stale) return;
        live(r);
        Point at = Within.point(c, 0, 0, SwingUtilities.getRootPane(c));
        taking = true;
        try {
            for (Rectangle k : live) if (!a.patch(c, at, real, k)) stale = true;
        } finally {
            taking = false;
        }
        live.clear();
    }

    public void end() {
        boolean was = on || a.ready() || b.ready();
        on = frozen = swap = holding = false;
        if (thaw != null) thaw.stop();
        stale = false;
        if (was) ahead.back(a);
        a.drop();
        b.drop();
        before = after = restore = null;
        if (was && hosts && guest() != null) guest().end();
        hosts = false;
        if (holdTaken) return;
        expectAt = 0;
        runTaken(); // перехід так і не почався чи перерваний: панель не чекає вічно
    }

    /** Намалювати кадр з картинок; false: компонент малює себе сам. */
    public boolean paint(Graphics g) {
        // 20.12.2026: частка пікселя живого малювання, для картинок (Still.fraction). 28.12.2026: не зі знімка вікна під
        // скло (Backdrop): він малюється з цілого пікселя, і картинка переходу лягала на піксель убік від живого вікна
        if (!taking && aside == 0) {
            double[] f = Still.fractionOf(g);
            if (f != null) {
                liveFrac = f;
                liveAt = Within.point(c, 0, 0, SwingUtilities.getRootPane(c));
            }
        }
        if (taking || aside > 0) return false;
        if (!on && !frozen) {
            ahead.painted(g);
            return false;
        }
        if (frozen) {
            if (a.draw(g, c, 1f)) return true;
            end();
            return false;
        }
        if (!on) return false;
        if (frames == 0) {
            touched(g.getClipBounds());
            if (!swap) return false;
        }
        if (!a.drawWith(b, g, c, alpha)) {
            end(); // відеопам'ять забрали: решта наживо
            return false;
        }
        for (Rectangle r : live) {
            if (!g.hitClip(r.x, r.y, r.width, r.height)) continue;
            Graphics k = g.create();
            try {
                k.clipRect(r.x, r.y, r.width, r.height);
                real.paint(k);
            } finally {
                k.dispose();
            }
        }
        return true;
    }

    /** Swing перемалював щось сам: у картинках цього немає. */
    private void touched(Rectangle r) {
        if (r == null || (long) r.width * r.height * 4 > (long) c.getWidth() * c.getHeight()) stale = true;
        else live(r);
    }
}
