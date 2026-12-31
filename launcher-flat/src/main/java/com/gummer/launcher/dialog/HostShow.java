package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.util.Collections;
import java.util.Locale;

/**
 * 30.12.2026: «Мій сервер» для тих, хто сервера ще не має: що вміє ГК хост, тарифи і «Повідомити про відкриття».
 *
 * <p>Тексти, ціни і те, чи вже можна орендувати, приходять із сервісу ({@code show.json}), тому міняються без релізу лаунчера.
 * Дивитись можна без акаунта. Кому сервер вже відкрито, той замість цього бачить {@link HostWindow}.</p>
 */
final class HostShow {
    /** Нік, з яким гравець натиснув «Повідомити про відкриття»: лише за нього і питаємо під час запуску лаунчера. */
    private static final String WAITING = "host.waiting";
    private static HostShow now;

    final JDialog d;
    private final JPanel body = new ProfileWindow.Body();
    private final JScrollPane scroll = DockView.quickScroll(body);
    private JsonNode page;
    private boolean sending;
    /** Плашка новинки після оновлення ({@link HostNews}) або null. */
    private HostNews.Banner news;
    /** Обраний тариф і його вид, наприклад «mods hard»; порожньо: ще не обрав. */
    private String picked = "";

    /** «Мій сервер» звідки завгодно: своя панель або, якщо сервера ще немає, ця сторінка. */
    static void openAny(Window owner) {
        boolean talk = ServerMaker.open() && HostTalk.unread() > 0;
        if (talk || ServerMaker.mine() || !ServerMaker.slots().isEmpty()) HostWindow.open(owner, null, talk ? HostWindow.CHAT : null);
        else open(owner);
    }

    /**
     * 30.12.2026 (гаммер: «куди ще варто помістити кнопку "мій сервер"?»): рядок з кнопкою «Мій сервер» у «Грати з другом» і
     * «Крамничці». null: сервер уже є, або йде гра (поверх неї ця сторінка не відкривається).
     */
    static JComponent teaser(String text, final Runnable go) {
        if (ServerMaker.mine() && !XmasGift.preview("host") || com.gummer.launcher.util.RunningGame.any()) return null;
        DockUi.Box b = new DockUi.Box(com.gummer.launcher.swing.Mig.of("insets 8 12 8 8, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[center]"),
                com.gummer.launcher.look.LookTheme.palette().surface2, 14, null);
        b.add(FunIcon.label(FunIcon.Kind.COMPUTER, 26));
        b.add(KidUi.text(text, 13.5f, false), "wmin 0");
        JButton open = LookUi.secondary(new JButton(HostWindow.tr("title")));
        open.addActionListener(e -> go.run());
        b.add(open, "h 32!");
        return b;
    }

    /** 31.12.2026: подія від сервісу. Сервер могли щойно видати: тоді замість цієї сторінки він. */
    static void news() {
        final HostShow s = now;
        if (s == null || !s.d.isDisplayable()) return;
        CommunityDock.background(() -> HostWindow.any(me()), yes -> {
            if (yes && s == now && s.d.isDisplayable()) s.swap();
        }, e -> {
            // без мережі побачить, коли відкриє сторінку знову
        });
    }

    private void swap() {
        Window owner = d.getOwner();
        d.dispose();
        HostWindow.open(owner, null, null);
    }

    static void open(Window owner) {
        if (now != null && now.d.isDisplayable() && DockUi.away(now.d, owner)) now.d.dispose();
        if (now != null && now.d.isDisplayable()) {
            now.d.setVisible(true);
            now.d.toFront();
            return;
        }
        now = new HostShow(owner);
        now.load();
        now.d.setVisible(true);
    }

    /** Новинка після оновлення: та сама сторінка з плашкою вгорі. {@code then}: коли гравець її закриє. false: сторінку вже відкрито. */
    static boolean fresh(Window owner, JsonNode page, final Runnable then) {
        if (now != null && now.d.isDisplayable()) return false;
        now = new HostShow(owner);
        now.page = page;
        now.news = new HostNews.Banner(text(page.path("fresh"), "tag"), text(page.path("fresh"), "text"));
        now.draw();
        now.d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                then.run();
            }
        });
        now.d.setVisible(true);
        return true;
    }

    private HostShow(final Window owner) {
        d = DockUi.dialog(owner, HostWindow.tr("title"), false);
        body.setLayout(Mig.of("insets 16 20 20 16, wrap 1, gap 0 0, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
        scroll.setName("host show");
        d.setContentPane(scroll);
        LookUi.decorate(d, owner);
        Rectangle work = LookUi.work(owner != null ? owner.getGraphicsConfiguration() : d.getGraphicsConfiguration());
        d.setMinimumSize(new Dimension(Math.min(640, work.width), Math.min(480, work.height)));
        d.setSize(Math.min(960, work.width - 20), Math.min(780, work.height - 20));
        LookUi.center(d, owner);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                scroll.requestFocusInWindow();
            }

            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (now == HostShow.this) now = null;
            }
        });
    }

    private void load() {
        only(new DockUi.Dots(HostWindow.tr("loading")), "h 200!");
        CommunityDock.background(() -> {
            // сервер могли видати щойно: тоді одразу відкриваємо його. А могли і забрати, і лаунчер про це ще не знає
            if (HostWindow.any(me())) return null;
            ServerMaker.recheck();
            return HostNews.page(false);
        }, n -> {
            if (!d.isDisplayable()) return;
            if (n == null) {
                swap();
                return;
            }
            page = n;
            draw();
            SwingUtilities.invokeLater(scroll::requestFocusInWindow); // інакше перша ціна обведена, ніби її вже обрано
        }, e -> {
            if (!d.isDisplayable()) return;
            JPanel p = HostPages.flow("[0:0:,grow,fill]");
            p.add(HostPages.words(HostWindow.failText(e), false), "wmin 0, wrap");
            HostSkin.Flow row = new HostSkin.Flow(0, 8, 8);
            row.add(button(HostWindow.tr("again"), HostSkin.Kind.MAIN, this::load));
            row.add(button(HostWindow.tr("site"), HostSkin.Kind.FACE, () -> SwingHelper.openURL(ServerMaker.siteUrl(), d)));
            p.add(row, "gaptop 6");
            only(p, "wmin 0");
        });
    }

    /** Сервери цього акаунта. null: без акаунта або вхід застарів. */
    private static JsonNode me() throws ServerMaker.Refused {
        if (ServerAccount.saved() == null) return null;
        try {
            return HostApi.get("/api/me");
        } catch (ServerMaker.Refused e) {
            if (e.network || e.code >= 500) throw e;
            return null;
        }
    }

    private void only(JComponent c, String how) {
        body.removeAll();
        body.add(c, how);
        body.revalidate();
        body.repaint();
    }

    private static JButton button(String text, HostSkin.Kind kind, final Runnable run) {
        JButton b = new HostSkin.Block(text, kind, true);
        b.addActionListener(e -> run.run());
        return b;
    }

    private static String text(JsonNode n, String key) {
        return n.path(key).asText();
    }

    private void draw() {
        final int at = scroll.getVerticalScrollBar().getValue();
        HostSkin.icons(page.path("icons"));
        body.removeAll();
        final boolean sale = page.path("sale").asBoolean(), noted = page.path("noted").asBoolean();
        if (news != null) body.add(news, "wmin 0, gapbottom 10");
        HostScene.Mood mood = HostScene.mood("day", false);
        body.add(new HostScene(mood, Collections.<String>emptyList(), 24), "h 92!");
        HostSkin.Fill ground = new HostSkin.Fill(Mig.of("insets 8 18 18 18, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""), mood.ground(), null, true);
        JsonNode state = page.path(sale ? "open" : noted ? "wait" : "soon"), names = page.path("buttons");
        JPanel head = new JPanel(Mig.of("insets 0, gap 16 2, fillx", "[0:0:,grow,fill][]", ""));
        head.setOpaque(false);
        head.add(HostSkin.label(text(page, "title"), 20f, true, Color.WHITE), "wmin 0");
        if (!sale) { // коли продаж відкрито, кнопка одна, під тарифами
            JButton act = button(text(names, noted ? "drop" : "note"), noted ? HostSkin.Kind.FACE : HostSkin.Kind.MAIN, () -> note(!noted));
            act.setEnabled(!sending);
            head.add(act, "spany 2, aligny center");
        }
        head.add(HostSkin.text(text(page, "lead"), 13.5f, HostSkin.soft(mood.ground(), 225)), "newline, wmin 0");
        ground.add(head, "wmin 0");
        if (sale) ground.add(HostSkin.text(text(page, "pick"), 13.5f, HostSkin.SUN), "wmin 0, gaptop 8");
        HostSkin.Flow plans = new HostSkin.Flow(195, 10, 10);
        Till till = sale ? new Till() : null;
        ButtonGroup one = new ButtonGroup();
        for (JsonNode p : page.path("plans")) plans.add(plan(p, till, one));
        ground.add(plans, "wmin 0, gaptop " + (sale ? 6 : 10));
        if (sale) ground.add(till, "wmin 0, gaptop 10");
        ground.add(HostSkin.text(text(page, "plansText"), 12.5f, HostSkin.soft(mood.ground(), 215)), "wmin 0, gaptop 8");
        final JsonNode rules = page.path("rules"); // сервіс дає їх, щойно сторінку правил викладено
        if (!text(rules, "url").isEmpty()) {
            HostSkin.Flow row = new HostSkin.Flow(0, 0, 0);
            JButton go = new HostSkin.Block(text(rules, "name"), HostSkin.Kind.LINK, false);
            go.setForeground(Color.WHITE);
            go.setHorizontalAlignment(SwingConstants.LEFT);
            go.addActionListener(e -> browse(text(rules, "url")));
            row.add(go);
            ground.add(row, "wmin 0, gaptop 2");
        }
        body.add(ground);
        HostSkin.Flow kinds = new HostSkin.Flow(250, 10, 10);
        for (JsonNode k : page.path("kinds")) {
            HostSkin.Stack s = new HostSkin.Stack(Kind.of(k).back, 12, 6);
            s.add(kind(k, "title", 14.5f, 16));
            s.add(HostSkin.text(text(k, "text"), 12.5f, HostSkin.INK));
            s.add(Box.createVerticalStrut(0)); // останнє в картці стає внизу, а текст має бути під назвою
            kinds.add(s);
        }
        body.add(kinds, "wmin 0, gaptop 10");

        // тло нейтральне: кольори на цій сторінці означають вид тарифу
        body.add(HostPages.note(HostSkin.CARD, sale || noted ? "check" : "mega", text(state, "title"), text(state, "text"),
                button(text(names, "site"), HostSkin.Kind.FACE, () -> browse(text(page, "url")))), "gaptop 10");

        HostPages.section(body, text(page, "canTitle"));
        HostSkin.Flow can = new HostSkin.Flow(270, 18, 16);
        for (JsonNode c : page.path("can")) {
            HostSkin.Stack s = new HostSkin.Stack(null, 0, 4);
            s.add(HostSkin.picture(text(c, "icon"), 32));
            s.add(HostSkin.bold(text(c, "title"), 14f));
            s.add(HostPages.words(text(c, "text"), true));
            can.add(s);
        }
        body.add(can, "wmin 0, gaptop 10");

        body.revalidate();
        body.repaint();
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(at));
    }

    /** Кольори виду тарифу: той самий біля ціни і в поясненні під цінами. */
    private enum Kind {
        USUAL(HostSkin.GREEN_BG, HostSkin.GREEN_INK), HARD(HostSkin.SUN_BG, HostSkin.SUN), WEEK(new Color(0x1E3A4F), new Color(0x8CCBF5));

        final Color back, ink;

        Kind(Color back, Color ink) {
            this.back = back;
            this.ink = ink;
        }

        static Kind of(JsonNode n) {
            for (Kind k : values()) if (k.name().equalsIgnoreCase(n.path("id").asText())) return k;
            return USUAL;
        }
    }

    /** Назва виду тарифу і його зірочки. */
    private static JPanel kind(JsonNode k, String name, float size, int star) {
        JPanel r = new JPanel(Mig.of("insets 0, gap 2 0", "", "[center]"));
        r.setOpaque(false);
        r.add(HostSkin.label(text(k, name), size, true, Kind.of(k).ink), "gapright 3");
        for (int i = 0; i < k.path("stars").asInt(); i++) r.add(HostSkin.picture("star", star));
        return r;
    }

    /** 30.12.2026 (гаммер: «Забагато кнопок "купити"»): що обрано і одна кнопка на всі тарифи. */
    private final class Till extends HostSkin.Fill {
        private String what;
        private final JTextArea name = HostSkin.bold(text(page.path("buttons"), "none"), 15f);
        private final JLabel sum = HostSkin.label("", 13f, false, HostSkin.SOFT);
        private final JButton buy = button(text(page.path("buttons"), "buy"), HostSkin.Kind.MAIN, () -> order(what));

        Till() {
            super(Mig.of("insets 11 16 11 14, gap 16 0, fillx", "[0:0:,grow,fill][]", "[center,48::]"), HostSkin.CARD, null, false);
            JPanel say = new JPanel(Mig.of("insets 0, wrap 1, gap 0 1, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
            say.setOpaque(false);
            say.add(name, "wmin 0");
            say.add(sum, "wmin 0");
            add(say, "wmin 0, growy 0");
            add(buy, "w 170::");
            sum.setVisible(false);
            buy.setEnabled(false);
        }

        void pick(JsonNode p, JsonNode k, JsonNode o) {
            String title = text(p, "name") + ", " + text(p, "mem") + ", " + text(k, "short").toLowerCase(Locale.ROOT), price = text(o, "sum") + " " + text(o, "per");
            what = "- " + title + ", " + price;
            name.setText(title);
            sum.setText(price);
            sum.setVisible(true);
            buy.setEnabled(true);
            revalidate();
            repaint();
        }
    }

    private JPanel plan(final JsonNode p, final Till till, ButtonGroup one) {
        HostSkin.Stack s = new HostSkin.Stack(HostSkin.CARD, 12, 5);
        s.add(HostSkin.label(text(p, "name"), 16f, true, HostSkin.INK));
        s.add(HostSkin.label(text(p, "mem"), 12.5f, false, HostSkin.SOFT));
        for (JsonNode k : page.path("kinds")) {
            final JsonNode o = p.path("offers").path(text(k, "id"));
            Kind look = Kind.of(k);
            boolean main = look == Kind.USUAL;
            Price box = new Price(look, till != null);
            JPanel sum = new JPanel(Mig.of("insets 0, gap 5 0", "", "[baseline]"));
            sum.setOpaque(false);
            sum.add(HostSkin.label(text(o, "sum"), main ? 21f : 16f, true, HostSkin.INK));
            sum.add(HostSkin.label(text(o, "per"), 12f, false, HostSkin.SOFT));
            box.add(sum, "wmin 0");
            box.add(kind(k, "short", 12f, 12), "wmin 0");
            if (till != null) {
                final String id = text(p, "id") + " " + text(k, "id");
                box.getAccessibleContext().setAccessibleName(text(p, "name") + ", " + text(k, "short") + ", " + text(o, "sum") + " " + text(o, "per"));
                one.add(box);
                box.addActionListener(e -> {
                    picked = id;
                    till.pick(p, k, o);
                });
                if (id.equals(picked)) { // сторінку перемалювали
                    box.setSelected(true);
                    till.pick(p, k, o);
                }
            }
            JPanel wide = new JPanel(new BorderLayout()); // кнопці Stack дає лише її власну ширину
            wide.setOpaque(false);
            wide.add(box);
            s.add(wide);
        }
        s.add(HostPages.words(text(p, "text"), true));
        s.add(Box.createVerticalStrut(0));
        return s;
    }

    /** Ціна одного виду тарифу. Коли сервери вже можна орендувати, її можна обрати: одну на всю сторінку. */
    private static final class Price extends JToggleButton {
        private static final int DOT = 18;
        private final Color back, over, ink;

        Price(Kind look, boolean sale) {
            back = look.back;
            ink = look.ink;
            over = new Color(Math.min(255, back.getRed() + 18), Math.min(255, back.getGreen() + 18), Math.min(255, back.getBlue() + 18));
            setLayout(Mig.of("insets 9 11 10 9, wrap 1, gap 0 1, fillx", "[0:0:,grow,fill]", ""));
            setOpaque(false);
            setContentAreaFilled(false);
            setBorder(null);
            setFocusPainted(false);
            setEnabled(sale);
            setFocusable(sale);
            if (sale) setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        public Dimension getPreferredSize() {
            return getLayout().preferredLayoutSize(this);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            boolean on = isSelected(), ring = on || isFocusOwner();
            if (ring) HostSkin.round(g, 0, 0, getWidth(), getHeight(), 8, on ? ink : HostSkin.RING);
            int in = ring ? 2 : 0;
            HostSkin.round(g, in, in, getWidth() - 2 * in, getHeight() - 2 * in, 8, isEnabled() && (on || getModel().isRollover()) ? over : back);
            if (isEnabled()) { // кружечок показує, що плитку обирають
                int x = getWidth() - DOT - 9, y = 11;
                com.gummer.launcher.look.Edge.pill(g, x, y, DOT, DOT, DOT, on ? ink : null, on ? ink : new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 130), 2);
                if (on) {
                    g.setColor(back);
                    g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawPolyline(new int[]{x + 5, x + 8, x + 13}, new int[]{y + 9, y + 12, y + 6}, 3);
                }
            }
            g.dispose();
        }
    }

    /**
     * Замовлення сервера: звернення в підтримку з готовим текстом, як у «Крамничці» ({@link Shop}). {@code what}: рядок з
     * тарифом. Сервер видають акаунту, тому без входу не замовити.
     */
    private void order(String what) {
        if (!CommunityDock.needLogin()) return;
        UiHooks.Support s = UiHooks.support;
        if (s == null) {
            browse(text(page, "rent"));
            return;
        }
        s.open(GameOverlay.owner(CommunityDock.mainWindow()), "Донат", orderText(page.path("order"), what, ServerAccount.savedNick()));
        SupportDialog.order(() -> {
        }, d, text(page.path("order"), "title"), text(page.path("order"), "intro"), FunIcon.Kind.HOUSE);
    }

    static String orderText(JsonNode t, String what, String nick) {
        return text(t, "hi") + "\n" + what + "\n\n" + text(t, "sign") + " " + nick;
    }

    /** Адреси приходять із сервісу: відкриваємо лише звичайні сторінки. */
    private void browse(String url) {
        SwingHelper.openURL(url.startsWith("https://") ? url : ServerMaker.siteUrl(), d);
    }

    private void note(final boolean on) {
        if (sending || !CommunityDock.needLogin()) return;
        sending = true;
        draw();
        final String nick = ServerAccount.savedNick();
        CommunityDock.background(() -> ServerMaker.showNote(on), n -> {
            sending = false;
            LauncherPrefs.set(WAITING, on ? nick : "");
            if (!d.isDisplayable()) return;
            page = n;
            draw();
        }, e -> {
            sending = false;
            if (!d.isDisplayable()) return;
            draw();
            Toasts.done(FunIcon.Kind.HOUSE, HostWindow.tr("title"), HostWindow.failText(e));
        });
    }

    /** Раз на запуск лаунчера: чи не відкрився хостинг. Питаємо лише за тих, хто про це просив, і кажемо один раз. */
    static void greet() {
        final String nick = ServerAccount.savedNick();
        if (nick.isEmpty() || !nick.equals(LauncherPrefs.getString(WAITING, ""))) return;
        CommunityDock.background(() -> HostNews.page(true), n -> {
            if (!n.path("sale").asBoolean()) return;
            LauncherPrefs.set(WAITING, "");
            JsonNode t = n.path("news");
            Toasts.news(FunIcon.Kind.HOUSE, text(t, "title"), text(t, "text"), "hosting");
        }, e -> {
            // без мережі спитаємо під час наступного запуску
        });
    }
}
