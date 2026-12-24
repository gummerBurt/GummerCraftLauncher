/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * 16.12.2026 (тестер: «із кількості користувачів можна зробити пасхальну кнопку ... 3 рази вилітали феєрверки»):
 * пасхалка. Клік по «Користувачів: N» запускає три ракети з плашки: куля, жовто-синє кільце і морда кріпера. Іскри
 * квадратні, як у Minecraft. Нічим себе не видає (ні курсору-руки, ні підказки), кліків не перехоплює, триває ~4 с.
 *
 * <p>24.12.2026 (гаммер: «з фпс біда»): перемальовувався прямокутник навколо всіх іскор, а з салютом по всьому вікну це
 * весь лаунчер на кожен кадр. Тепер кожен вибух має своє місце, а вікно під ним береться зі знімка {@link Still}, тож кадр
 * це копія кількох шматків картинки та іскри. Змінилось щось у самому вікні (наведення, чат, інша сторінка):
 * Swing малює те місце наживо, а знімок там оновлюється до наступного кадру.</p>
 */
public final class Fireworks extends JComponent {

    private static final String[] CREEPER = {"XX..XX", "XX..XX", "..XX..", ".XXXX.", ".XXXX.", ".X..X."};
    private static final String[] HEART = {".XX.XX.", "XXXXXXX", "XXXXXXX", ".XXXXX.", "..XXX..", "...X..."};
    private static final Color[][] COLORS = {
            {new Color(0xFF5A4F), new Color(0xFFB13D), new Color(0xFFF2C2)},
            {new Color(0x2F8BFF), new Color(0xFFD500)},
            {new Color(0x5FE04A), new Color(0x3CA82D)},
            {new Color(0xFF4F6D), new Color(0xFF86B0)},
            {new Color(0xB06BFF), new Color(0x5CE8FF), new Color(0xF3E6FF)}};
    private static final double FLY = 0.75, GAP = 0.65, LIFE = 1.7;

    private static final class Spark {
        double x, y, vx, vy, age;
        Color color;
    }

    /** Ракета і те, на що вона розлетілась: звідки, куди, коли злітає, чим вибухає. */
    private static final class Rocket {
        double x0, y0, x, y, start;
        int kind;
        boolean burst;
        final List<Spark> sparks = new ArrayList<Spark>();
        /** Де це намальовано зараз на екрані. */
        Rectangle at;
    }

    private static Fireworks running;

    private final Random rnd = new Random();
    private final List<Rocket> rockets = new ArrayList<Rocket>();
    private Beat beat;
    private double time, next;
    private long last = System.nanoTime();
    /** Вікно під салютом. {@code stale}: що в ньому змінилось після знімка; {@code moving}: до цього часу рухається велика частина вікна. */
    private final Still under = new Still();
    private final List<Rectangle> stale = new ArrayList<Rectangle>();
    private boolean own, known;
    private long moving;
    /** До якого часу (мс) злітають нові ракети; 0: лише ті, що вже є. */
    private long until;
    private boolean left;

    /** Салют по всьому вікну на кілька секунд. */
    public static void party(JFrame frame) {
        party(frame, 5000);
    }

    /**
     * 24.12.2026 (гаммер: «Колись 10000 нехай салюти вилітають по лаунчеру»): ракети одна за одною по всьому вікну ще
     * {@code ms} мілісекунд. Салют уже йде: міняється лише час його кінця.
     */
    public static void party(JFrame frame, int ms) {
        long until = System.currentTimeMillis() + ms;
        if (running != null && running.isShowing()) {
            running.until = until;
            return;
        }
        JLayeredPane lp = frame.getRootPane().getLayeredPane();
        Fireworks f = new Fireworks();
        f.until = until;
        start(f, lp);
    }

    private Fireworks() {
    }

    private void rocket(double x0, double y0, double x, double y, double start, int kind) {
        Rocket r = new Rocket();
        r.x0 = x0;
        r.y0 = y0;
        r.x = x;
        r.y = y;
        r.start = start;
        r.kind = kind;
        rockets.add(r);
    }

    /** Зробити компонент пасхалкою. */
    public static void egg(final JComponent c) {
        c.setRequestFocusEnabled(false); // геймпад (PadNav) не зупиняється на ній
        c.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && c.contains(e.getPoint())) launch(c);
            }
        });
    }

    static void launch(JComponent c) {
        JRootPane root = SwingUtilities.getRootPane(c);
        if (root == null || running != null && running.isShowing()) return; // поки летять, нових не треба
        JLayeredPane lp = root.getLayeredPane();
        Point p = SwingUtilities.convertPoint(c, c.getWidth() / 2, 0, lp);
        int w = lp.getWidth(), h = lp.getHeight();
        Fireworks f = new Fireworks();
        f.rocket(p.x, p.y, w * 0.42, h * 0.36, 0, 0);
        f.rocket(p.x, p.y, w * 0.78, h * 0.30, GAP, 1);
        f.rocket(p.x, p.y, w * 0.60, h * 0.40, 2 * GAP, 2);
        start(f, lp);
    }

    private static void start(Fireworks f, JLayeredPane lp) {
        f.setBounds(0, 0, lp.getWidth(), lp.getHeight());
        // 19.12.2026 (тест 160: «Поки летів салют підказок не було видно»): салют був у DRAG_LAYER, над підказками і
        // сповіщеннями (POPUP_LAYER). Тепер одразу під ними: над вікном і панеллю чату, але підказка лишається зверху
        lp.add(f, Integer.valueOf(JLayeredPane.POPUP_LAYER - 1));
        running = f;
        f.beat = Beat.start("salute", f, f::tick);
    }

    @Override
    public boolean contains(int x, int y) {
        return false;
    }

    /** Під час власного кадру непрозорий: Swing не малює все вікно під ним, його дає знімок. */
    @Override
    public boolean isOpaque() {
        return own;
    }

    private boolean tick() {
        Container home = getParent();
        if (home != null && (home.getWidth() != getWidth() || home.getHeight() != getHeight())) {
            known = false; // розгорнуте вікно стоїть на іншій частці пікселя
            setSize(home.getSize());
        }
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - last) / 1e9);
        last = now;
        time += dt;
        if (until > 0 && !com.gummer.launcher.util.RunningGame.list().isEmpty()) until = 0; // почалась гра: лаунчер не заважає
        if (System.currentTimeMillis() < until && time >= next) {
            // по черзі ліва і права половина, щоб салют був усюди, а не купою
            double w = getWidth(), h = getHeight(), x = w * (left ? .04 : .5) + rnd.nextDouble() * w * .46;
            left = !left;
            rocket(x + (rnd.nextDouble() - .5) * w * .16, h, x, h * (.1 + .5 * rnd.nextDouble()), time, rnd.nextInt(COLORS.length));
            next = time + (LookTheme.LITE ? .7 : .28) + rnd.nextDouble() * .25;
        }
        List<Rectangle> areas = new ArrayList<Rectangle>();
        double drag = Math.pow(0.12, dt); // швидко розлітаються і зависають, далі повільно падають
        for (Iterator<Rocket> it = rockets.iterator(); it.hasNext(); ) {
            Rocket r = it.next();
            if (!r.burst && time >= r.start + FLY) {
                r.burst = true;
                explode(r);
            }
            for (Iterator<Spark> i = r.sparks.iterator(); i.hasNext(); ) {
                Spark s = i.next();
                s.age += dt;
                if (s.age > LIFE) {
                    i.remove();
                    continue;
                }
                s.vx *= drag;
                s.vy = s.vy * drag + 38 * dt;
                s.x += s.vx * dt;
                s.y += s.vy * dt;
            }
            Rectangle was = r.at;
            r.at = area(r);
            Rectangle a = was == null ? r.at : r.at == null ? was : was.union(r.at);
            if (a != null) join(areas, a);
            if (r.burst && r.sparks.isEmpty()) it.remove();
        }
        if (!isShowing() || rockets.isEmpty() && System.currentTimeMillis() >= until) {
            running = null;
            under.drop();
            Container p = getParent();
            if (p != null) {
                p.remove(this);
                p.repaint();
            }
            return false;
        }
        final boolean[] fresh = new boolean[1];
        Ahead.over(this, () -> fresh[0] = ready());
        own = fresh[0];
        try {
            OnePaint all = new OnePaint();
            for (Rectangle a : areas) all.add(this, a);
            all.paint();
        } finally {
            own = false;
        }
        return true;
    }

    /** Додати місце; ті, що майже накривають одне одного, малюються разом. */
    private static void join(List<Rectangle> l, Rectangle a) {
        for (int i = 0; i < l.size(); i++) {
            Rectangle b = l.get(i), u = a.union(b);
            if ((long) u.width * u.height > ((long) a.width * a.height + (long) b.width * b.height) * 11 / 10) continue;
            l.remove(i);
            join(l, u);
            return;
        }
        l.add(new Rectangle(a));
    }

    /** Знімок вікна свіжий, кадр можна малювати з нього; false: наживо. */
    private boolean ready() {
        if (!known || getWidth() <= 0 || getHeight() <= 0) return false; // частку пікселя дасть перше живе малювання
        long now = System.nanoTime(), sum = 0;
        for (Rectangle r : stale) sum += (long) r.width * r.height;
        // їде панель чи перетікає сторінка: знімок довелось би робити щокадру, тож поки що наживо
        if (under.fits(this) && sum * 4 > (long) getWidth() * getHeight()) {
            moving = now + 150000000L;
            under.drop();
            stale.clear();
        }
        Stills page = Stills.of(getParent());
        if (page != null && (page.on() || page.swapping())) moving = now + 150000000L;
        if (now < moving) return false;
        Point at = SwingUtilities.convertPoint(this, 0, 0, SwingUtilities.getRootPane(this));
        if (!under.fits(this)) {
            stale.clear();
            return under.take(this, at, this::below);
        }
        for (Rectangle r : stale) {
            if (under.patch(this, at, this::below, r)) continue;
            under.drop();
            break;
        }
        stale.clear();
        return under.ready();
    }

    /** Усе у вікні, що лежить під салютом. */
    private void below(Graphics g) {
        Container p = getParent();
        Rectangle clip = g.getClipBounds();
        for (int i = p.getComponentCount() - 1; i >= 0; i--) {
            Component c = p.getComponent(i);
            if (c == this) return;
            if (!c.isVisible() || clip != null && !clip.intersects(c.getBounds())) continue;
            Graphics q = g.create(c.getX(), c.getY(), c.getWidth(), c.getHeight());
            c.paint(q);
            q.dispose();
        }
    }

    private static double[] at(Rocket r, double t) {
        double k = (t - r.start) / FLY;
        if (k < 0 || k > 1) return null;
        double e = 1 - (1 - k) * (1 - k);
        return new double[]{r.x0 + (r.x - r.x0) * k, r.y0 + (r.y - r.y0) * e};
    }

    private Rectangle area(Rocket q) {
        Rectangle r = null;
        if (!q.burst) {
            for (int k = 0; k < 6; k++) {
                double[] p = at(q, time - k * 0.022);
                if (p != null) r = add(r, p[0], p[1]);
            }
        }
        for (Spark s : q.sparks) r = add(r, s.x, s.y);
        if (r != null) r.grow(8, 8);
        return r == null ? null : r.intersection(new Rectangle(0, 0, getWidth(), getHeight()));
    }

    private static Rectangle add(Rectangle r, double x, double y) {
        if (r == null) return new Rectangle((int) x, (int) y, 1, 1);
        r.add((int) x, (int) y);
        return r;
    }

    private void explode(Rocket r) {
        double cx = r.x, cy = r.y;
        int kind = r.kind;
        if (kind == 2 || kind == 3) {
            String[] art = kind == 2 ? CREEPER : HEART;
            double mid = (art[0].length() - 1) / 2.0 + .33;
            for (int y = 0; y < art.length; y++) {
                for (int x = 0; x < art[y].length(); x++) {
                    if (art[y].charAt(x) != 'X') continue;
                    // по 9 іскор на клітинку, без розкиду: морду має бути видно
                    for (int k = 0; k < 9; k++) {
                        spark(cx, cy, (x + (k % 3) / 3.0 - mid) * 62, (y + (k / 3) / 3.0 - 2.83) * 62, r);
                    }
                }
            }
            return;
        }
        int n = LookTheme.LITE ? 70 : 120;
        for (int k = 0; k < n; k++) {
            double a = 2 * Math.PI * k / n;
            double v = kind == 0 || kind == 4 ? 240 * Math.sqrt(rnd.nextDouble()) : k % 3 == 0 ? 110 : 220 + rnd.nextInt(12);
            spark(cx, cy, Math.cos(a) * v, Math.sin(a) * v, r);
        }
    }

    private void spark(double x, double y, double vx, double vy, Rocket r) {
        Spark s = new Spark();
        s.x = x;
        s.y = y;
        s.vx = vx;
        s.vy = vy;
        s.color = COLORS[r.kind][rnd.nextInt(COLORS[r.kind].length)];
        r.sparks.add(s);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Rectangle clip = g.getClipBounds();
        if (clip == null) clip = new Rectangle(0, 0, getWidth(), getHeight());
        if (own) {
            if (!under.draw(g, this, 1f)) { // відеопам'ять забрали посеред кадру
                under.drop();
                moving = System.nanoTime() + 150000000L;
                repaint();
            }
        } else if (!Still.rendering) {
            double[] f = Still.fractionOf(g);
            if (f != null && !known && !Stills.isAside()) {
                under.fraction(f[0], f[1]);
                known = true;
                under.drop();
            }
            if (under.ready()) join(stale, clip); // це місце вікна щойно намальовано заново
        }
        for (Rocket q : rockets) {
            if (q.at == null || !q.at.intersects(clip)) continue;
            for (int k = 0; !q.burst && k < 6; k++) { // ракета з хвостом
                double[] p = at(q, time - k * 0.022);
                if (p == null) continue;
                Color c = k == 0 ? Color.WHITE : COLORS[q.kind][0];
                g.setColor(LookTheme.alpha(c, 255 - k * 40));
                int s = k == 0 ? 6 : 4;
                g.fillRect((int) p[0] - s / 2, (int) p[1] - s / 2, s, s);
            }
            for (Spark s : q.sparks) {
                double left = 1 - s.age / LIFE;
                g.setColor(LookTheme.alpha(s.age < 0.08 ? Color.WHITE : s.color, (int) (255 * Math.min(1, left * 1.8))));
                int z = left > 0.35 ? 5 : 3;
                g.fillRect((int) s.x - z / 2, (int) s.y - z / 2, z, z);
            }
        }
    }
}
