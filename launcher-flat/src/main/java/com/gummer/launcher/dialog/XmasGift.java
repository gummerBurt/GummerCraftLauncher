/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.Beat;
import com.gummer.launcher.look.Fireworks;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.Pacer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

import com.skcraft.launcher.util.SharedLocale;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (гаммер: «25 грудня (на Різдво) в гравців в куточку лаунчера має з'явитись "подарунок", вони на нього
 * клацнуть, відкриють, їх привітають з Різдвом і їм подарують рандомний предмет кастомізації "Прикраси"»): ялинка з
 * пакунком у снігу внизу вікна і вікно, де пакунок відкривається.
 *
 * <p>Чи чекає подарунок і що в ньому, вирішує сервер ({@link Cosmetics.Mine#gift}, {@link Cosmetics#openGift}), один на
 * акаунт на рік. Хто не ввійшов в акаунт, бачить пакунок за годинником свого комп'ютера, а вікно попросить увійти:
 * подарунок записується на акаунт.</p>
 *
 * <p>24.12.2026 (гаммер: «нехай ялинка та сніг не зникає ... Зникне ... коли лаунчер закриється (не на очах гравця)»):
 * ялинка зі снігом стоїть усе свято незалежно від подарунка, а з'явившись, уже не зникає до закриття лаунчера
 * ({@link #stays}). Того ж дня (гаммер: «Коли подарунок відкриють, просто прибери подарунок та постав сніговичка»): на
 * місці відкритого подарунка стоїть сніговичок. Гірлянди та решта оздоби: {@link XmasDecor}.</p>
 *
 * <p>Тестовий лаунчер: {@code -Dgc.preview=party,gift} у {@code GummerCraft.l4j.ini} показує привітання з 10 000 гравців
 * і подарунок будь-якого дня. Такий подарунок випадає в самому лаунчері, сервер про нього не знає і нічого не дає.</p>
 */
public final class XmasGift extends JComponent {

    static boolean preview(String what) {
        return Arrays.asList(System.getProperty("gc.preview", "").split(",")).contains(what);
    }

    /**
     * Свято: з 24 грудня до кінця 3 січня за Києвом. 26.12.2026 (гаммер: «Потримай ялинку до числа 3 січня, щоб через
     * свята вона там була. І подарунки тим хто ще не отримав нехай роздає»); спершу було до 21:00 27 грудня. Ті самі
     * межі на сервері: {@code LC_XMAS_FROM}, {@code LC_XMAS_TO}.
     */
    static boolean season(long ms) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Europe/Kyiv".equals(TimeZone.getTimeZone("Europe/Kyiv").getID()) ? "Europe/Kyiv" : "Europe/Kiev"));
        c.setTimeInMillis(ms);
        int d = c.get(Calendar.DAY_OF_MONTH);
        return c.get(Calendar.MONTH) == Calendar.DECEMBER && d >= 24 || c.get(Calendar.MONTH) == Calendar.JANUARY && d <= 3;
    }

    /** Лаунчер прикрашено: від початку свята до закриття лаунчера, щоб нічого не зникало на очах. */
    static boolean decorated() {
        return stays && !plain();
    }

    private static final String PLAIN = "xmasPlain";

    /**
     * 24.12.2026 (гаммер: «закинь в налаштування перемикач "Зняти різдвяні прикраси", мало шо, може в когось епілепсія»):
     * гравець зняв оздобу: немає ні блимання, ні снігу, ні ялинки, а подарунок відкривається без салюту. Сам подарунок
     * тоді чекає в налаштуваннях поряд з перемикачем ({@link #waits}).
     */
    static boolean plain() {
        return com.gummer.launcher.prefs.LauncherPrefs.getBoolean(PLAIN, false);
    }

    static void plain(boolean on) {
        if (on == plain()) return;
        com.gummer.launcher.prefs.LauncherPrefs.set(PLAIN, on);
        check();
        for (Window w : Window.getWindows()) if (w.isShowing()) w.repaint(); // шапка на наклейці, банер знижок
    }

    /** Свято вже почалось у цьому запуску лаунчера: перемикач є що вимикати. */
    static boolean offered() {
        return stays;
    }

    /** Невідкритий подарунок чекає. */
    static boolean waits() {
        return box == WAITS;
    }

    /** Чи показувати пакунок. {@code mine}: мій гардероб або null, якщо сервер ще не відповів чи акаунта немає. */
    static boolean due(boolean signedIn, Cosmetics.Mine mine, boolean season) {
        return signedIn ? mine != null && mine.gift : season;
    }

    /** Що під ялинкою: нічого (сервер ще не відповів), подарунок чекає, сніговичок замість подарунка. */
    static final int NONE = 0, WAITS = 1, MAN = 2;

    /** {@code was}: що там уже стоїть. Свято скінчилось, а подарунок не відкрито: його місце теж займає сніговичок. */
    static int box(boolean signedIn, Cosmetics.Mine mine, boolean season, boolean opened, int was) {
        if (opened) return MAN;
        if (due(signedIn, mine, season)) return WAITS;
        if (season && signedIn && mine == null && was != NONE) return was; // сервер ще не відповів: стоїть те, що минулого разу
        return was != NONE || season && signedIn && mine != null ? MAN : NONE;
    }

    private static final String KNOWN = "xmasBox";

    /**
     * 30.12.2026 (гаммер: «Різдвяні прикраси лаунчера з'являються на очах ... зроби щоб все відкривалось одразу»): що
     * стояло під ялинкою минулого разу, доки сервер ще не відповів. {@code saved}: «нік:зима:що».
     */
    static int known(String saved, String nick, int winter) {
        String start = nick.toLowerCase(java.util.Locale.ROOT) + ":" + winter + ":";
        if (saved.equals(start + WAITS)) return WAITS;
        return saved.equals(start + MAN) ? MAN : NONE;
    }

    /** Рік, коли почалась ця зима: у грудні і січні однаковий. */
    static int winter(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms - 100L * 24 * 3600000);
        return c.get(Calendar.YEAR);
    }

    /** Видно у своєму вікні, навіть коли саме вікно ще не показано. */
    static boolean there(Component c) {
        for (Component x = c; x != null; x = x.getParent()) {
            if (x instanceof Window) return true;
            if (!x.isVisible()) return false;
        }
        return false;
    }

    /** Уся оздоба стає на місце, доки вікно ще сховане: перший кадр уже з нею. Потік Swing. */
    public static void prepare(Window w) {
        if (corner == null || corner.frame != w) return;
        try {
            check();
        } catch (RuntimeException e) {
            java.util.logging.Logger.getLogger(XmasGift.class.getName()).log(java.util.logging.Level.FINE, "Xmas not prepared", e); // стане на місце після показу
        }
    }

    // ------------------------------------------------------------------ куточок головного вікна

    /** Ялинка з пакунком перед нею (плашка над ними не масштабується: {@link #TAG}). */
    private static final int W = 178, H = 186, BX = 128, TAG = 34;

    private static XmasGift corner;
    private static boolean listening, asked, opened, sale;
    /** Ялинка вже з'являлась: стоїть до закриття лаунчера. */
    private static boolean stays;
    private static int box;

    private final JFrame frame;
    private final JComponent anchor;
    private final BooleanSupplier busy;
    private final XmasDecor decor;
    /** Підскік пакунка: 0 стоїть, 0..1 летить. */
    private double hop;
    private boolean hover;
    private double k = 1;
    private final Timer hops;

    /** Кожен вигляд кличе раз. {@code anchor}: кнопка запуску чи сусід, з якою ялинка з'являється і ховається; {@code play}: сама кнопка запуску (на ній снігова шапка); {@code busy}: зараз ялинка заважає (редактор інтерфейсу). */
    static void watch(JFrame frame, JComponent anchor, AbstractButton play, BooleanSupplier busy) {
        if (corner != null) corner.drop();
        corner = new XmasGift(frame, anchor, play, busy);
        if (!listening) {
            listening = true;
            Cosmetics.addListener(() -> SwingUtilities.invokeLater(XmasGift::check));
            ServerAccount.addAccountListener(() -> SwingUtilities.invokeLater(() -> {
                asked = opened = false; // в іншого акаунта свій подарунок
                box = NONE;
                check();
            }));
            // лаунчер часто відкритий цілу добу: ялинка з'явиться опівночі; коли свято скінчиться, зникне лише невідкритий подарунок
            new Timer(60000, e -> {
                Cosmetics.Mine m = Cosmetics.mineNow();
                if (!season(System.currentTimeMillis())) {
                    if (m != null && m.gift) asked = false; // свято скінчилось або на комп'ютері інша дата: вирішить сервер
                }
                // знижка скінчилась, доки лаунчер відкритий: звичайні ціни одразу, а не після перезапуску
                if (m != null && m.off > 0 && !m.onSale()) CommunityDock.background(Cosmetics::mine, x -> {
                }, ex -> {
                });
                check();
            }).start();
        }
        SwingUtilities.invokeLater(XmasGift::check);
    }

    private static void check() {
        if (sale != Sale.on()) { // наліпка на «Крамничці»
            sale = !sale;
            CommunityDock.badgesChanged();
        }
        if (corner == null) return;
        boolean season = season(System.currentTimeMillis()), in = ServerAccount.saved() != null, was0 = stays;
        Cosmetics.Mine m = Cosmetics.mineNow();
        if (in && !asked && !preview("gift") && (season ? m == null || !m.gift : m != null && m.gift)) {
            asked = true;
            CommunityDock.background(Cosmetics::mine, x -> check(), ex -> asked = false);
        }
        long now = System.currentTimeMillis();
        String nick = in ? ServerAccount.saved().nick : null;
        if (box == NONE && in && m == null && season) box = known(com.gummer.launcher.prefs.LauncherPrefs.getString(KNOWN, ""), nick, winter(now));
        int was = box;
        box = preview("gift") ? opened ? MAN : WAITS : box(in, m, season, opened, was);
        if (box != was) {
            corner.hover = false;
            corner.repaint();
        }
        if (in && (m != null || opened) && box != NONE && !preview("gift")) {
            String know = nick.toLowerCase(java.util.Locale.ROOT) + ":" + winter(now) + ":" + box;
            if (!know.equals(com.gummer.launcher.prefs.LauncherPrefs.getString(KNOWN, ""))) com.gummer.launcher.prefs.LauncherPrefs.set(KNOWN, know);
        }
        stays |= season || box != NONE;
        corner.place(decorated());
        if (stays && !was0) corner.frame.repaint(); // шапка на наклейці
    }

    private XmasGift(JFrame frame, JComponent anchor, AbstractButton play, BooleanSupplier busy) {
        this.frame = frame;
        this.anchor = anchor;
        this.busy = busy;
        decor = new XmasDecor(frame, play);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText(tr("xmas.corner"));
        setFocusable(false);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                jump();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) open(frame);
            }
        });
        hops = new Timer(4200, e -> {
            if (!frame.isShowing()) return;
            again(); // інша збірка має іншу назву, і вільне місце внизу стає іншим
            jump();
        });
        hops.setInitialDelay(1500);
        anchor.addHierarchyListener(e -> SwingUtilities.invokeLater(XmasGift::check));
        anchor.addHierarchyBoundsListener(new HierarchyBoundsAdapter() {
            @Override
            public void ancestorResized(HierarchyEvent e) {
                again();
            }

            @Override
            public void ancestorMoved(HierarchyEvent e) {
                if (e.getChanged() != frame) again();
            }
        });
        anchor.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                again();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                again();
            }
        });
    }

    @Override
    public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
            };
            accessibleContext.setAccessibleName(tr("xmas.corner"));
        }
        return accessibleContext;
    }

    private void drop() {
        hops.stop();
        decor.drop();
        Container p = getParent();
        if (p == null) return;
        p.remove(this);
        p.remove(ground);
    }

    private void again() {
        if (getParent() != null) place(true);
    }

    /**
     * Унизу вікна, у снігу. 24.12.2026 (гаммер: «Нехай ялинка "лежить" на низу лаунчера, а не літає над кнопкою, наче
     * сніг "покрив" низ лаунчера»). Стає в найширше вільне місце між кнопками нижнього рядка; під панеллю «Спільнота».
     */
    private void place(boolean on) {
        JLayeredPane lp = frame.getLayeredPane();
        if (!on || !there(anchor) || busy.getAsBoolean()) {
            hops.stop();
            // гірлянда вгорі залишається на кожній сторінці, решта лише поряд з кнопкою запуску
            if (on && !busy.getAsBoolean()) decor.place(null);
            else decor.hide();
            if (on) { // інша сторінка чи редактор: повернеться разом з кнопкою запуску
                setVisible(false);
                ground.setVisible(false);
            } else if (getParent() != null) {
                drop();
                lp.repaint();
            }
            return;
        }
        if (getParent() != lp) {
            lp.add(this, Integer.valueOf(JLayeredPane.DEFAULT_LAYER + 2));
            lp.add(ground, Integer.valueOf(JLayeredPane.DEFAULT_LAYER + 1));
        }
        int lw = lp.getWidth(), lh = lp.getHeight();
        Component area = anchor;
        while (area.getParent() != null && area.getParent() != lp && area.getWidth() < lw * .5) area = area.getParent();
        Rectangle in = SwingUtilities.convertRectangle(area.getParent(), area.getBounds(), lp);
        int from = Math.max(0, in.x), to = Math.min(in.x + in.width, SwingUtilities.convertPoint(anchor, anchor.getWidth(), 0, lp).x + 12);
        double big = Math.min(1, lh / 800.0);
        int[] gap = gap(lp, from, to, (int) (lh - 96 * big));
        if (gap != null && anchor instanceof AbstractButton && gap[1] - gap[0] < 118) gap = null; // вужче за ялинку: лягла б на кнопки
        // місця немає зовсім («Бібліотека»: внизу полиця збірок): правий край
        k = gap == null ? Math.min(big, .72) : Math.max(.72, Math.min(big, (gap[1] - gap[0] - 10) / (double) W));
        int w = (int) Math.round(W * k), h = (int) Math.round(H * k) + TAG, tag = tagWidth() + 4;
        // плашка буває ширша за ялинку: тоді ширший і компонент, кліки поза малюнком він не бере
        int x = Math.max(from, (gap == null ? to : gap[1] - 5) - w), wide = Math.max(w, tag);
        shift = Math.max(0, Math.min(wide - w, (wide - w) / 2));
        if (x - shift + wide > to) shift = x + wide - to;
        // 26.12.2026 (#690): унизу все зайнято кнопками: ялинка стає на кнопку запуску зверху, а не перед нею
        int floor = gap == null && anchor instanceof AbstractButton ? SwingUtilities.convertPoint(anchor, 0, 0, lp).y + 4 : lh;
        Rectangle r = new Rectangle(x - shift, floor - h, wide, h);
        if (!r.equals(getBounds())) setBounds(r);
        Rectangle s = new Rectangle(0, lh - GROUND, lw, GROUND);
        if (!s.equals(ground.getBounds())) ground.setBounds(s);
        CommunityDock dock = CommunityDock.main();
        JComponent strip = dock == null ? null : dock.strip();
        int calm = strip == null || !there(strip) ? lw : SwingUtilities.convertPoint(strip, 0, 0, lp).x;
        if (ground.low != from || ground.calm != calm) {
            ground.low = from;
            ground.calm = calm;
            ground.repaint();
        }
        ground.setVisible(true);
        decor.place(new Rectangle(in.x, 0, in.width, lh - GROUND / 2));
        setVisible(true);
        if (!hops.isRunning()) hops.start();
    }

    /** Найширше місце без кнопок і написів у нижній смузі вікна від {@code top}, між {@code from} і {@code to}; вужче за 70: null. */
    private int[] gap(JLayeredPane lp, int from, int to, int top) {
        List<int[]> busy = new ArrayList<int[]>();
        taken(frame.getContentPane(), lp, new Rectangle(from, top, Math.max(1, to - from), lp.getHeight() - top), busy);
        if (busy.isEmpty()) return null; // внизу один суцільний список
        int[] best = widest(busy, from, to);
        if (best != null) return best;
        // довга назва збірки забрала все місце: ялинка стає перед кнопками, поверх кінця назви, а не на кнопку запуску
        List<int[]> buttons = new ArrayList<int[]>();
        for (int[] b : busy) if (b[2] == 1) buttons.add(b);
        return widest(buttons, from, to);
    }

    /** Найширший проміжок між зайнятими {початок, кінець, ...}; вужчі за 70: null. */
    static int[] widest(List<int[]> taken, int from, int to) {
        List<int[]> busy = new ArrayList<int[]>(taken);
        busy.sort((a, b) -> Integer.compare(a[0], b[0]));
        busy.add(new int[]{to, to});
        int[] best = null;
        int free = from;
        for (int[] b : busy) {
            if (b[0] - free >= 70 && (best == null || b[0] - free > best[1] - best[0])) best = new int[]{free, b[0]};
            free = Math.max(free, b[1]);
        }
        return best;
    }

    static void taken(Container c, JLayeredPane lp, Rectangle band, List<int[]> out) {
        for (Component x : c.getComponents()) {
            if (!x.isVisible() || x instanceof Box.Filler) continue;
            Rectangle r = SwingUtilities.convertRectangle(c, x.getBounds(), lp);
            if (!r.intersects(band)) continue;
            if (x instanceof JComboBox) { // 26.12.2026 (#690): всередині лише стрілка, і ялинка ставала на список версій
                out.add(new int[]{r.x, r.x + r.width, 1});
                continue;
            }
            if (!(x instanceof AbstractButton) && x instanceof Container && ((Container) x).getComponentCount() > 0) {
                taken((Container) x, lp, band, out);
                continue;
            }
            if (x instanceof JPanel) continue; // порожнє тло
            if (x instanceof JLabel) r.width = Math.min(r.width, x.getPreferredSize().width); // напис коротший за своє місце
            if (r.width < band.width * .6) out.add(new int[]{r.x, r.x + r.width, x instanceof AbstractButton ? 1 : 0});
        }
    }

    private static final int GROUND = 24;

    /** Сніг уздовж усього низу вікна. Кліків не перехоплює. */
    private static final class Ground extends JComponent {
        /** Лівіше бокова панель: там сніг нижчий, бо внизу посилання. */
        int low;
        /** 31.12.2026: правіше смуга «Спільноти», і сніг закривав підпис «Вийти» (низ літер за 11 px від низу): там 6 px. */
        int calm = Integer.MAX_VALUE;

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Rectangle c = g.getClipBounds();
            int u = 3, h = getHeight();
            for (int i = Math.max(0, c.x / u - 1); i * u < c.x + c.width; i++) {
                double wave = 1.3 * Math.sin(i / 17.0) + .9 * Math.sin(i / 6.3 + 2) + .5 * Math.sin(i / 2.7);
                int top = h - u * (int) Math.max(2, (i + 1) * u > calm ? 2 : i * u < low ? Math.min(3, Math.round(2.2 + wave * .5)) : Math.round(3.2 + wave));
                g.setColor(new Color(0xF4FAFF));
                g.fillRect(i * u, top, u, h - top);
                g.setColor(new Color(0xCFE3F5));
                g.fillRect(i * u, h - u, u, u);
            }
        }
    }

    private final Ground ground = new Ground();

    private int skip;

    /** Пакунок підскакує, щоб його помітили. */
    private void jump() {
        if (box != WAITS || hop > 0 || !isShowing() || Glide.any() || com.gummer.launcher.look.Scrolling.elsewhere(this) || LookTheme.LITE || !com.gummer.launcher.util.RunningGame.list().isEmpty() || (frame.getExtendedState() & Frame.ICONIFIED) != 0) return;
        final long from = System.nanoTime();
        hop = .001;
        Pacer.start("xmas-hop", this, () -> {
            double t = com.gummer.launcher.look.Scrolling.elsewhere(this) ? 1 : (System.nanoTime() - from) / 1e9 / 1.1; // гортають інше вікно: пакунок стає на місце
            hop = t >= 1 ? 0 : t;
            if (t < 1 && Glide.any() && (++skip & 3) != 0) Pacer.same(); // у цьому ж вікні щось гортають: кожен четвертий кадр
            return t < 1;
        }, () -> new Rectangle(shift + (int) (66 * k), TAG, (int) Math.ceil(112 * k) + 2, getHeight() - TAG));
    }

    /** Зсув ялинки від лівого краю компонента: плашка ширша за неї. */
    private int shift;

    private int tagWidth() {
        return getFontMetrics(tagFont()).stringWidth(tr("xmas.corner")) + 20;
    }

    private static Font tagFont() {
        return Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 12f);
    }

    @Override
    public boolean contains(int x, int y) {
        if (box != WAITS) return false; // сама ялинка кліків не бере
        if (y < 24) return y >= 0 && x >= 0 && x < getWidth();
        double a = (x - shift) / k, b = (y - TAG) / k;
        if (b < 0 || b > H - 4) return false;
        // лише ялинка і пакунок: поряд кнопки лаунчера
        return b > 88 && a > BX - 48 && a < BX + 48 || Math.abs(a - 69) < 8 + b * .36;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D full = DockUi.smooth(g0), g = (Graphics2D) full.create();
        double t = Alive.now() / 1000.0;
        g.translate(shift, TAG);
        g.scale(k, k);
        XmasArt.glow(g, 80, 118, 100, new Color(0xFFE9B0), 60); // тепле світло, щоб ялинку було видно на темному фоні
        XmasArt.tree(g, 2, 2, 5.4, t);
        XmasArt.drift(g, -6, H, W + 12, 22, 4);
        // два підскоки з нахилом: другий нижчий
        double up = hop <= 0 ? 0 : hop < .55 ? Math.sin(Math.PI * hop / .55) * 20 : Math.sin(Math.PI * (hop - .55) / .45) * 8;
        double turn = hop <= 0 ? 0 : Math.sin(hop * Math.PI * 6) * .09 * (1 - hop);
        double by = H - 9 - up;
        if (box == WAITS) {
            g.setColor(new Color(20, 40, 70, 70));
            g.fill(new java.awt.geom.Ellipse2D.Double(BX - 44 + up, H - 14, 88 - 2 * up, 9));
        }
        if (box == WAITS) XmasArt.glow(g, BX, by - 36, hover ? 78 : 62, new Color(0xFFD86B), hover ? 170 : 90 + 40 * Math.sin(t * 2));
        Graphics2D b = (Graphics2D) g.create();
        b.rotate(turn, BX, by);
        if (box == WAITS) XmasArt.box(b, BX, by, 5, hover ? .6 : 0, hover ? -.05 : 0, 1);
        b.dispose();
        if (box == MAN) XmasArt.snowman(g, BX + 2, H - 7, 3.9, t);
        XmasArt.snow(g, W, H, 22, t, 7, .9);
        g.dispose();
        if (box == WAITS) tag(full, tr("xmas.corner"), getWidth() / 2.0, 2 + 1.5 * Math.sin(t * 2.4), getWidth() + 2, new Color(0xC92F2B));
        Alive.ask(this, 0, 0, getWidth(), getHeight());
        full.dispose();
    }

    /** Плашка з хвостиком униз, на {@code x}; праворуч не далі {@code right}. */
    static void tag(Graphics2D g, String s, double x, double top, double right, Color color) {
        g.setFont(tagFont());
        FontMetrics fm = g.getFontMetrics();
        double w = fm.stringWidth(s) + 18, h = 22, left = Math.min(right - 2 - w, x - w / 2);
        g.setColor(color);
        g.fill(new java.awt.geom.RoundRectangle2D.Double(left, top, w, h, 22, 22));
        java.awt.geom.Path2D.Double tail = new java.awt.geom.Path2D.Double();
        tail.moveTo(x - 6, top + h - 1);
        tail.lineTo(x + 6, top + h - 1);
        tail.lineTo(x, top + h + 6);
        tail.closePath();
        g.fill(tail);
        g.setColor(Color.WHITE);
        float base = (float) (top + (22 + fm.getAscent() - fm.getDescent()) / 2.0);
        g.drawString(s, (float) left + 9, base);
    }

    // ------------------------------------------------------------------ вікно

    private static final int SW = 540, SH = 330;

    static void open(final JFrame owner) {
        final boolean test = preview("gift");
        final ServerAccount.Login me = ServerAccount.saved();
        final JDialog d = DockUi.dialog(owner, tr("xmas.title"), true);
        final Stage stage = new Stage(me == null ? "" : me.nick);
        final CardLayout cards = new CardLayout();
        final JPanel text = new JPanel(cards), root = new JPanel(Mig.of("insets 16 18 16 18, wrap 1, gap 0 12", "[" + SW + "!,fill]", ""));
        text.setOpaque(false);

        // до відкриття
        final boolean login = me == null && !test;
        JPanel before = page(tr("xmas.title"), tr("xmas.text") + (login ? "\n" + tr("xmas.login") : ""));
        final JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr(login ? "serverAccount.login" : "xmas.open"))), login ? FunIcon.Kind.UNLOCK : FunIcon.Kind.HEART);
        before.add(go, "h 40!, wmin 200, gaptop 6");
        text.add(before, "before");
        root.add(stage, "h " + SH + "!");
        root.add(text, "hmin 140");

        final Runnable unpack = () -> {
            if (login) {
                d.dispose();
                ServerAccountDialog.openMine();
                return;
            }
            if (!go.isEnabled()) return;
            go.setEnabled(false);
            stage.shake();
            Callable<String> ask = test ? XmasGift::anything : Cosmetics::openGift;
            CommunityDock.background(ask, id -> {
                opened = true;
                check();
                stage.reveal(id, () -> {
                    if (!d.isShowing()) return;
                    text.add(after(d, id, test), "after");
                    cards.show(text, "after");
                    if (text.getPreferredSize().height > text.getHeight()) d.pack(); // довгий текст: кнопки не обрізаються
                    if (!plain()) Fireworks.party(owner);
                });
            }, ex -> {
                stage.calm();
                go.setEnabled(true);
                boolean gone = ex instanceof ServerAccount.AccountException && ("gift_taken".equals(((ServerAccount.AccountException) ex).code) || "gift_over".equals(((ServerAccount.AccountException) ex).code));
                if (gone) {
                    opened = true;
                    check();
                    d.dispose();
                }
                CommunityDock.toastError(ex);
            });
        };
        go.addActionListener(e -> unpack.run());
        stage.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && stage.onBox(e.getPoint())) unpack.run();
            }
        });
        d.getRootPane().setDefaultButton(go);
        DockUi.show(d, root, owner);
        stage.stop();
    }

    private static JPanel page(String title, String say) {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, fill", "[grow,center]", "push[]" + "[]push[]"));
        p.setOpaque(false);
        p.add(title(title));
        p.add(center(say, SW - 40));
        return p;
    }

    /** Заголовок по середині: довгий спершу дрібніший, а якщо і так не вміщається, у два рядки. */
    private static JComponent title(String s) {
        int wide = com.formdev.flatlaf.util.UIScale.scale(SW);
        JLabel l = LookUi.title(s, 22f);
        for (float f = 21f; f >= 18f && l.getPreferredSize().width > wide; f--) l = LookUi.title(s, f);
        l.setHorizontalAlignment(SwingConstants.CENTER);
        if (l.getPreferredSize().width <= wide) return l;
        JTextPane a = center(s, SW - 20);
        a.setFont(l.getFont());
        javax.swing.text.SimpleAttributeSet big = new javax.swing.text.SimpleAttributeSet();
        javax.swing.text.StyleConstants.setFontFamily(big, l.getFont().getFamily());
        javax.swing.text.StyleConstants.setFontSize(big, l.getFont().getSize());
        javax.swing.text.StyleConstants.setBold(big, l.getFont().isBold());
        javax.swing.text.StyleConstants.setForeground(big, l.getForeground());
        a.getStyledDocument().setCharacterAttributes(0, a.getDocument().getLength(), big, false);
        int w = a.getPreferredSize().width;
        a.setPreferredSize(null);
        a.setSize(w, Short.MAX_VALUE);
        a.setPreferredSize(new Dimension(w, a.getPreferredSize().height));
        return a;
    }

    /**
     * 24.12.2026 (гаммер: «Назву пише в одному рядку, а що це - в наступному»): назва прикраси разом з тим, що це:
     * «Лаймовий колір ніку», «Плащ „Кріпер“». Власний {@code cos.full.<id>} мають лише ті, де зразок типу не звучить.
     */
    static String full(String id, String slot) {
        String own = SharedLocale.trOr("cos.full." + id, "");
        return !own.isEmpty() ? own : tr("cos.full." + (Scenes.has(id) ? Wardrobe.WIDE : slot), tr("cos.item." + id));
    }

    /** Текст з переносом по середині: JTextArea так не вміє. */
    static JTextPane center(String say, int width) {
        JTextArea like = KidUi.dialogText(say, width);
        JTextPane a = Emoji.view(say, like.getFont(), like.getForeground());
        a.setFocusable(false);
        a.setBorder(null);
        javax.swing.text.SimpleAttributeSet s = new javax.swing.text.SimpleAttributeSet();
        javax.swing.text.StyleConstants.setAlignment(s, javax.swing.text.StyleConstants.ALIGN_CENTER);
        a.getStyledDocument().setParagraphAttributes(0, a.getDocument().getLength(), s, false);
        int w = com.formdev.flatlaf.util.UIScale.scale(width);
        a.setSize(w, Short.MAX_VALUE);
        a.setPreferredSize(new Dimension(w, a.getPreferredSize().height));
        return a;
    }

    private static JPanel after(final JDialog d, final String id, final boolean test) {
        final String slot = slot(id);
        JPanel p = page(tr("xmas.got", full(id, slot)), tr("xmas.gotText"));
        final JButton wear = KidUi.iconButton(LookUi.primary(new JButton(tr("xmas.wear"))), FunIcon.Kind.STAR);
        JButton ok = LookUi.secondary(new JButton(tr("xmas.ok")));
        ok.addActionListener(e -> d.dispose());
        wear.addActionListener(e -> {
            if (test) { // у пробі прикраси в акаунті немає, вдягати нічого
                d.dispose();
                return;
            }
            wear.setEnabled(false);
            CommunityDock.background(() -> Cosmetics.wear(slot, id), m -> {
                d.dispose();
                ServerAccount.Login me = ServerAccount.saved();
                if (me != null) ProfileWindow.open(CommunityDock.mainWindow(), me.nick); // одразу видно, як це виглядає
            }, ex -> {
                wear.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        JPanel row = new JPanel(Mig.of("insets 0, gap 10 0", "", "[40!,fill]"));
        row.setOpaque(false);
        row.add(ok, "wmin 120");
        row.add(wear, "wmin 160");
        p.add(row, "gaptop 6");
        return p;
    }

    /** Проба: будь-яка прикраса, яку вміє малювати лаунчер. */
    private static String anything() throws InterruptedException {
        Thread.sleep(300);
        List<String> l = Trinkets.all();
        return l.get(new Random().nextInt(l.size()));
    }

    static String slot(String id) {
        Cosmetics.Mine m = Cosmetics.mineNow();
        if (m != null) for (Cosmetics.Item i : m.items) if (i.id.equals(id)) return i.slot;
        return Trinkets.slot(id);
    }

    // ------------------------------------------------------------------ сцена

    /** Галявина з двома ялинками і великим пакунком. */
    private static final class Stage extends JComponent {

        private static final class Bit {
            double x, y, vx, vy, age, life, turn;
            int size;
            Color color;
        }

        private static final Color[] PARTY = {new Color(0xFF4B45), new Color(0xFFD23F), new Color(0x4AA8FF), new Color(0x7DFF7A), new Color(0xFF7BD0), Color.WHITE};
        private static final double BX = SW / 2.0, BY = SH - 26, U = 7.5;
        /** Найменше стільки пакунок трясеться, навіть якщо сервер відповів одразу. */
        private static final double SHAKE = 1.5;

        private final String nick;
        private final List<Bit> bits = new ArrayList<Bit>();
        private final Random rnd = new Random();
        private Runnable beat;
        private BufferedImage back;
        private double backScale;
        private long last = System.nanoTime();
        /** Час сцени; коли почав трястись і коли відкрився (-1: ще ні). */
        private double t, shaking = -1, burst = -1;
        private String item;
        private Runnable done;
        private boolean told;

        Stage(String nick) {
            this.nick = nick;
            setCursor(Cursor.getDefaultCursor());
            addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    setCursor(Cursor.getPredefinedCursor(onBox(e.getPoint()) ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                }
            });
        }

        @Override
        public void addNotify() {
            super.addNotify();
            stop();
            last = System.nanoTime();
            beat = Beat.run("gift", this, this::tick);
        }

        @Override
        public void removeNotify() {
            stop();
            super.removeNotify();
        }

        boolean onBox(Point p) {
            return burst < 0 && shaking < 0 && Math.abs(p.x - BX) < XmasArt.BOX_W * U / 2 && p.y > BY - (XmasArt.BOX_H + XmasArt.BOW_H) * U && p.y < BY;
        }

        void shake() {
            shaking = t;
            setCursor(Cursor.getDefaultCursor());
        }

        void calm() {
            shaking = -1;
        }

        void reveal(String id, Runnable then) {
            item = id;
            done = then;
        }

        void stop() {
            if (beat != null) beat.run();
            beat = null;
        }

        private void tick() {
            long now = System.nanoTime();
            double dt = Math.min(.05, (now - last) / 1e9);
            last = now;
            t += dt;
            if (item != null && burst < 0 && t - shaking > SHAKE) {
                burst = t;
                for (int i = 0; i < (LookTheme.LITE ? 70 : 150); i++) bit();
            }
            if (burst >= 0 && !told && t - burst > 1.1) {
                told = true;
                done.run();
            }
            for (Iterator<Bit> i = bits.iterator(); i.hasNext(); ) {
                Bit b = i.next();
                b.age += dt;
                if (b.age > b.life || b.y > SH + 10) {
                    i.remove();
                    continue;
                }
                double drag = Math.pow(.25, dt);
                b.vx *= drag;
                b.vy = b.vy * drag + 330 * dt;
                b.x += b.vx * dt;
                b.y += b.vy * dt;
            }
        }

        private void bit() {
            Bit b = new Bit();
            double a = -Math.PI / 2 + (rnd.nextDouble() - .5) * 2.1, v = 190 + rnd.nextDouble() * 420;
            b.x = BX + (rnd.nextDouble() - .5) * 90;
            b.y = BY - XmasArt.BOX_H * U + 20;
            b.vx = Math.cos(a) * v;
            b.vy = Math.sin(a) * v;
            b.life = 1.6 + rnd.nextDouble() * 1.8;
            b.turn = rnd.nextDouble() * 6;
            b.size = 4 + rnd.nextInt(4);
            b.color = PARTY[rnd.nextInt(PARTY.length)];
            bits.add(b);
        }

        private static double clamp(double v) {
            return Math.max(0, Math.min(1, v));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 20, 20));
            double k = Math.max(1, g.getTransform().getScaleX());
            if (back == null || backScale != k) back = XmasArt.night(SW, SH, backScale = k);
            Graphics2D b = (Graphics2D) g.create();
            b.scale(1 / k, 1 / k);
            b.drawImage(back, 0, 0, null);
            b.dispose();
            XmasArt.snow(g, SW, SH, 46, t * .7, 3, .55); // далекий
            XmasArt.tree(g, 6, SH - 24 - XmasArt.TREE_H * 7.4, 7.4, t);
            XmasArt.tree(g, SW - 6 - XmasArt.TREE_W * 6.4, SH - 34 - XmasArt.TREE_H * 6.4, 6.4, t + 1.7);

            double on = burst < 0 ? 0 : t - burst;
            double tense = shaking < 0 || burst >= 0 ? 0 : Math.min(1, (t - shaking) / SHAKE);
            // поки чекає, пакунок раз на 2,6 с підстрибує; далі трясеться дедалі сильніше
            double c = (t % 2.6) / .7, up = shaking < 0 && burst < 0 && c < 1 ? Math.sin(Math.PI * c) * 14 : 0;
            double turn = tense > 0 ? Math.sin(t * 46) * (.025 + .07 * tense) : c < 1 && burst < 0 ? Math.sin(c * Math.PI * 4) * .04 : 0;
            double x = BX + (tense > 0 ? Math.sin(t * 61) * 4 * tense : 0), y = BY - up;
            g.setColor(new Color(20, 40, 70, 90));
            g.fill(new java.awt.geom.Ellipse2D.Double(BX - 74 + up, BY - 7, 148 - 2 * up, 14));
            XmasArt.glow(g, BX, BY - 60, 150, new Color(0xFFD86B), 80 + 110 * tense + (burst >= 0 ? 60 : 0));
            double mouth = BY - (XmasArt.BOX_H - 4) * U, rise = burst < 0 ? 0 : 1 - Math.pow(1 - clamp(on / .9), 3), iy = mouth + (112 - mouth) * rise;
            if (burst >= 0) {
                XmasArt.rays(g, BX, iy, 230, t, 150 * clamp(on * 2));
                XmasArt.glow(g, BX, iy, 130, new Color(0xFFF3C8), 170 * clamp(on * 3));
                show(g, iy, .25 + .75 * rise);
            }
            Graphics2D q = (Graphics2D) g.create();
            q.rotate(turn, x, y);
            // кришка підстрибує від тряски, потім відлітає вбік
            double lift = burst < 0 ? tense * (.5 + .7 * Math.abs(Math.sin(t * 23))) : on * 46 - on * on * 16;
            if (burst >= 0) q.translate(on * 120, 0);
            double gone = burst < 0 ? 1 : 1 - clamp((on - .55) / .5);
            if (burst < 0) {
                XmasArt.box(q, x, y, U, lift, tense > 0 ? Math.sin(t * 38) * .05 * tense : 0, 1);
            } else {
                Graphics2D body = (Graphics2D) g.create();
                XmasArt.box(body, BX, BY, U, 9, 0, 0);
                body.dispose();
                lid(q, lift, on * 2.6, gone);
            }
            q.dispose();
            for (Bit z : bits) {
                double left = 1 - z.age / z.life, flat = Math.abs(Math.cos(z.turn + z.age * 9));
                g.setColor(DockUi.alpha(z.color, (int) (255 * Math.min(1, left * 2.5))));
                g.fill(new java.awt.geom.Rectangle2D.Double(z.x - z.size / 2.0, z.y - z.size * flat / 2, z.size, Math.max(1.5, z.size * flat)));
            }
            if (burst >= 0 && on < .22) { // спалах
                g.setColor(new Color(255, 250, 225, (int) (210 * (1 - on / .22))));
                g.fillRect(0, 0, SW, SH);
            }
            XmasArt.snow(g, SW, SH, 34, t, 11, 1); // близький
            g.dispose();
        }

        /** Сама кришка: та сама коробка, обрізана під кришкою. */
        private void lid(Graphics2D g, double lift, double turn, double see) {
            if (see <= 0) return;
            int w = (int) (XmasArt.BOX_W * U) + 4, h = (int) ((XmasArt.BOW_H + 4) * U) + 2;
            Graphics2D q = (Graphics2D) g.create();
            double cy = BY - (XmasArt.BOX_H + lift - 2) * U;
            q.rotate(turn, BX, cy);
            q.clip(new java.awt.geom.Rectangle2D.Double(BX - w / 2.0, cy - h + 2 * U, w, h));
            XmasArt.box(q, BX, BY - lift * U, U, 0, 0, see);
            q.dispose();
        }

        /** Прикраса на картці, що виринає з пакунка. {@code y}: середина. */
        private void show(Graphics2D g, double y, double size) {
            String slot = slot(item);
            double w = 176 * size, h = 134 * size;
            LookTheme.Palette p = LookTheme.palette();
            Graphics2D q = (Graphics2D) g.create();
            q.translate(BX - w / 2, y - h / 2);
            q.scale(size, size);
            com.gummer.launcher.look.Edge.pill(q, 0, 0, 176, 134, 26, DockUi.alpha(new Color(p.surface2.getRGB()), 245), new Color(0xFFD23F), 3);
            double z = 2.2;
            q.scale(z, z);
            Wardrobe.picture(q, slot, item, nick, (int) Math.round(88 / z), (int) Math.round((134 / z - 48) / 2), (int) (176 / z), this);
            q.dispose();
        }
    }
}
