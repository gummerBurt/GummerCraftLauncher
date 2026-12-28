/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.ModPanel;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «Зроби для модераторів "сторінку адміна", де буде журнал правопорушників (хто матюкався забагато),
 * історія мютів банів та інших покарань загалом, список замючених забанених в лаунчері та інший потрібний адміністрації
 * інструментарій. само собою бачити і користуватись ним мають лише адміни. ... Кнопку "Сторінка модератора" винеси кудись
 * де вона не заважатиме»).
 *
 * Окреме вікно з вкладками: «Порушники» (хто скільки матюкався), «Покарані зараз», «Історія» (усі дії модераторів),
 * «Скарги» (з чату, профілів, форуму і публікацій), «Гравець» (усе про одного), «Скін» ({@link ModSkinTab}). Відкривається лише модератору: клік по
 * своїй аватарці в шапці спільноти і пункт «Сторінка модератора», або з картки гравця. Сервер теж перевіряє
 * ({@code mod_panel}, 403 not_mod). Подвійний клік по рядку: вкладка «Гравець» на ньому; правий клік: дії.
 */
final class ModPage {

    private static final int[] DAYS = {1, 7, 30, 0};
    private static final String[] DAY_KEYS = {"community.modpage.day", "community.modpage.week", "community.modpage.month", "community.modpage.all"};
    private static JDialog open;
    private static ModPage page;

    private final JDialog d;
    private final JTabbedPane tabs = new JTabbedPane();
    private final Table swears, active, log, reports;
    private final JComboBox<String> swearDays = new JComboBox<String>(), reportDays = new JComboBox<String>();
    private final JTextField logNick = AccountUi.field(new JTextField(), tr("community.modpage.nick")), who = AccountUi.field(new JTextField(), tr("community.modpage.nick"));
    private final JButton logMore = LookUi.secondary(new JButton(tr("community.modpage.more")));
    private final JPanel player = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, fillx", "[grow,fill]", ""));
    /** 25.12.2026: підказки ніків, як у «Додати друга». */
    private final NickHints whoHints = new NickHints(who, com.gummer.launcher.account.Community::search, n -> {
        if (!n.isEmpty()) showPlayer(n);
    }), logHints = new NickHints(logNick, com.gummer.launcher.account.Community::search, n -> {
        logBefore = 0;
        loadLog();
    });
    private final ModSkinTab skin;
    private long logBefore;
    private String shown;

    /** 28.12.2026: одразу вкладка «Скін» на гравці. */
    static void openSkin(Component parent, String nick) {
        open(parent, nick, true);
    }

    /** Відкрити (або вивести наперед) і, якщо {@code nick} не порожній, одразу вкладку «Гравець» на ньому. */
    static void open(Component parent, String nick) {
        open(parent, nick, false);
    }

    private static void open(Component parent, String nick, boolean skin) {
        if (!PlayerCard.isMod()) return;
        if (open != null && open.isDisplayable()) {
            open.toFront();
            if (skin) page.showSkin(nick);
            else if (nick != null && !nick.isEmpty()) page.showPlayer(nick);
            return;
        }
        Window owner = parent instanceof Window ? (Window) parent : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        page = new ModPage(owner);
        open = page.d;
        if (skin) page.showSkin(nick);
        else if (nick != null && !nick.isEmpty()) page.showPlayer(nick);
        else page.loadSwears();
        open.setVisible(true);
    }

    private ModPage(Window owner) {
        d = DockUi.dialog(owner, tr("community.modpage.title"), false);
        swears = new Table(new String[]{tr("community.modpage.col.player"), tr("community.modpage.col.swears"), tr("community.modpage.col.msgs"),
                tr("community.modpage.col.lastAt"), tr("community.modpage.col.last"), tr("community.modpage.col.state")}, 0, new int[]{130, 60, 60, 110, 330, 150});
        active = new Table(new String[]{tr("community.modpage.col.player"), tr("community.modpage.col.kind"), tr("community.modpage.col.until"),
                tr("community.modpage.col.by"), tr("community.modpage.col.at"), tr("community.modpage.col.reason")}, 0, new int[]{130, 70, 150, 110, 110, 270});
        log = new Table(new String[]{tr("community.modpage.col.at"), tr("community.modpage.col.by"), tr("community.modpage.col.action"),
                tr("community.modpage.col.player"), tr("community.modpage.col.details")}, 3, new int[]{110, 110, 200, 130, 290});
        reports = new Table(new String[]{tr("community.modpage.col.at"), tr("community.modpage.col.where"), tr("community.modpage.col.reporter"),
                tr("community.modpage.col.player"), tr("community.modpage.col.reason"), tr("community.modpage.col.text"), tr("community.modpage.col.content")},
                3, new int[]{105, 90, 100, 110, 150, 250, 95});
        reports.more = (menu, row) -> {
            if (removable(row)) DockUi.item(menu, FunIcon.Kind.TRASH, tr("community.mod.removeReported"), () -> removeReported(row));
        };
        final JButton remove = LookUi.danger(KidUi.iconButton(new JButton(tr("community.mod.removeReported")), FunIcon.Kind.TRASH));
        remove.setEnabled(false);
        remove.addActionListener(e -> removeReported(reports.row()));
        reports.table.getSelectionModel().addListSelectionListener(e -> remove.setEnabled(removable(reports.row())));

        for (String k : DAY_KEYS) swearDays.addItem(tr(k));
        swearDays.setSelectedIndex(1);
        swearDays.addActionListener(e -> loadSwears());
        reportDays.addItem(tr("community.modpage.week"));
        reportDays.addItem(tr("community.modpage.month"));
        reportDays.addActionListener(e -> loadReports());

        tabs.addTab(tr("community.modpage.tab.swears"), new FunIcon(FunIcon.Kind.CONFUSED, 18),
                tab(tr("community.modpage.hint.swears"), swears, swearDays, refresh(this::loadSwears)));
        tabs.addTab(tr("community.modpage.tab.active"), new FunIcon(FunIcon.Kind.MIC, 18),
                tab(tr("community.modpage.hint.active"), active, refresh(this::loadActive)));
        JButton find = LookUi.primary(new JButton(tr("community.modpage.show")));
        find.addActionListener(e -> logHints.go());
        logMore.addActionListener(e -> loadLog());
        logMore.setVisible(false);
        tabs.addTab(tr("community.modpage.tab.log"), new FunIcon(FunIcon.Kind.PENCIL, 18), tab(tr("community.modpage.hint.log"), log, logNick, find, logMore));
        tabs.addTab(tr("community.modpage.tab.reports"), new FunIcon(FunIcon.Kind.FLAG, 18),
                tab(tr("community.modpage.hint.reports"), reports, remove, reportDays, refresh(this::loadReports)));
        JButton go = LookUi.primary(new JButton(tr("community.modpage.find")));
        go.addActionListener(e -> whoHints.go());
        JPanel top = new JPanel(Mig.of("insets 0, gap 8 0", "[220!][]", ""));
        top.setOpaque(false);
        top.add(who, "growx, h 34!");
        top.add(go, "h 34!");
        player.setOpaque(false);
        JPanel pp = new JPanel(new BorderLayout(0, 10));
        pp.setOpaque(false);
        pp.setBorder(new EmptyBorder(12, 12, 12, 12));
        pp.add(top, BorderLayout.NORTH);
        JScrollPane ps = new JScrollPane(player);
        ps.setBorder(null);
        ps.getVerticalScrollBar().setUnitIncrement(16);
        pp.add(ps, BorderLayout.CENTER);
        tabs.addTab(tr("community.modpage.tab.player"), new FunIcon(FunIcon.Kind.FRIENDS, 18), pp);
        skin = new ModSkinTab(d);
        tabs.addTab(tr("community.modpage.tab.skin"), new FunIcon(FunIcon.Kind.SKIN, 18), skin);
        tabs.addChangeListener(e -> {
            int i = tabs.getSelectedIndex();
            if (i == 0 && swears.model.getRowCount() == 0) loadSwears();
            if (i == 1) loadActive();
            if (i == 2 && log.model.getRowCount() == 0) loadLog();
            if (i == 3 && reports.model.getRowCount() == 0) loadReports();
        });

        JPanel c = new JPanel(new BorderLayout());
        c.add(tabs, BorderLayout.CENTER);
        d.setContentPane(c);
        LookUi.decorate(d, owner);
        d.setSize(1000, 640);
        d.setMinimumSize(new Dimension(760, 460));
        d.setResizable(true);
        LookUi.center(d, owner);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (open == d) {
                    open = null;
                    page = null;
                }
            }
        });
    }

    private JButton refresh(Runnable r) {
        JButton b = LookUi.secondary(new JButton(tr("community.modpage.refresh")));
        b.addActionListener(e -> r.run());
        return b;
    }

    private JPanel tab(String hint, Table t, JComponent... tools) {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        JPanel top = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[grow,fill]" + repeat(tools.length), ""));
        top.setOpaque(false);
        top.add(KidUi.text(hint, 12.5f, true), "wmin 0");
        for (JComponent c : tools) top.add(c, c instanceof JTextField ? "w 200!, h 34!" : "h 34!");
        p.add(top, BorderLayout.NORTH);
        JScrollPane s = new JScrollPane(t.table);
        s.getVerticalScrollBar().setUnitIncrement(16);
        p.add(s, BorderLayout.CENTER);
        return p;
    }

    private static String repeat(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append("[]");
        return b.toString();
    }

    // ------------------------------------------------------------------ завантаження

    private void loadSwears() {
        final int days = DAYS[Math.max(0, swearDays.getSelectedIndex())];
        CommunityDock.background(() -> ModPanel.swearers(days), rows -> {
            swears.clear();
            for (ModPanel.Swearer r : rows) {
                String state = !r.muted ? "" : tr(r.banned ? "community.modpage.kind.ban" : "community.modpage.kind.mute") + " " + ModTools.until(r.until, false);
                swears.add(r.nick, r.n, r.msgs, when(r.lastAt), r.last, state);
            }
            swears.empty(tr("community.modpage.none.swears"));
        }, this::fail);
    }

    private void loadActive() {
        CommunityDock.background(ModPanel::active, rows -> {
            active.clear();
            for (ModPanel.Punish r : rows) {
                active.add(r.nick, tr(r.ban() ? "community.modpage.kind.ban" : "community.modpage.kind.mute"), ModTools.until(r.until, r.forever), r.by, when(r.at), r.reason);
            }
            active.empty(tr("community.modpage.none.active"));
            tabs.setTitleAt(1, tr("community.modpage.tab.active") + (rows.isEmpty() ? "" : " (" + rows.size() + ")"));
        }, this::fail);
    }

    private void loadLog() {
        final String nick = logNick.getText().trim();
        final long before = logBefore;
        CommunityDock.background(() -> ModPanel.log(nick, before), rows -> {
            if (before == 0) log.clear();
            for (ModPanel.Entry r : rows) {
                log.add(when(r.at), r.mod, op(r.op, r.minutes), r.target, said(r.op, r.text));
                logBefore = r.id;
            }
            logMore.setVisible(rows.size() >= 100);
            if (before == 0) log.empty(tr("community.modpage.none.log"));
        }, this::fail);
    }

    private void loadReports() {
        final int days = reportDays.getSelectedIndex() == 1 ? 30 : 7;
        CommunityDock.background(() -> ModPanel.reports(days), rows -> {
            reports.clear();
            reported = rows;
            for (ModPanel.Report r : rows) reports.add(when(r.at), where(r.kind), r.reporter, r.target, r.reason, r.text, r.gone ? tr("community.modpage.gone") : "");
            reports.empty(tr("community.modpage.none.reports"));
        }, this::fail);
    }

    /** Скарги в тому ж порядку, що і рядки моделі таблиці. */
    private List<ModPanel.Report> reported = new ArrayList<ModPanel.Report>();

    /** Скарга на щось одне, і воно ще є (скарга на гравця загалом: видаляти нічого). */
    private boolean removable(int row) {
        return row >= 0 && row < reported.size() && !reported.get(row).del.isEmpty() && !reported.get(row).gone;
    }

    /** 22.12.2026: видалити те, на що скаржаться, прямо зі списку скарг. */
    private void removeReported(int row) {
        if (!removable(row)) return;
        ModPanel.Report r = reported.get(row);
        ModTools.remove(d, r.del, r.id, tr("community.mod.removeReported"), tr("community.mod.removeReportedAsk", r.target), r.text, this::loadReports);
    }

    private void showSkin(String nick) {
        tabs.setSelectedIndex(5);
        skin.show(nick);
    }

    private void showPlayer(final String nick) {
        tabs.setSelectedIndex(4);
        whoHints.set(nick);
        shown = nick;
        player.removeAll();
        player.add(new DockUi.Dots(tr("community.modpage.loading")));
        player.revalidate();
        player.repaint();
        CommunityDock.background(() -> ModPanel.player(nick), this::fillPlayer, ex -> {
            player.removeAll();
            player.add(KidUi.text(CommunityDock.errorText(ex), 13f, false));
            player.revalidate();
            player.repaint();
        });
    }

    private void fillPlayer(final ModPanel.Player x) {
        if (!x.nick.equalsIgnoreCase(shown)) shown = x.nick;
        player.removeAll();
        LookTheme.Palette p = LookTheme.palette();
        player.add(LookUi.title(x.nick + (x.mod ? "  · " + tr("community.mod.section") : ""), 18f));
        List<String> facts = new ArrayList<String>();
        if (x.registered > 0) facts.add(tr("community.modpage.registered", day(x.registered)));
        if (x.seen > 0) facts.add(tr("community.modpage.seen", when(x.seen)));
        facts.add(tr("community.modpage.swearsSum", x.swears7, x.swears30, x.swearsAll));
        facts.add(x.punish == null ? tr("community.modpage.clean")
                : tr(x.punish.ban() ? "community.modpage.kind.ban" : "community.modpage.kind.mute") + " " + ModTools.until(x.punish.until, x.punish.forever)
                + (x.punish.by.isEmpty() ? "" : ", " + tr("community.modpage.byWho", x.punish.by)) + (x.punish.reason.isEmpty() ? "" : ": " + x.punish.reason));
        player.add(KidUi.text(String.join("\n", facts), 13f, false));
        JPanel bs = new JPanel(Mig.of("insets 0, gap 8 0", "", ""));
        bs.setOpaque(false);
        Runnable again = () -> showPlayer(x.nick);
        if (!x.mod) {
            JButton punish = LookUi.danger(KidUi.iconButton(new JButton(tr("community.mod.punish")), FunIcon.Kind.MIC));
            punish.addActionListener(e -> ModTools.punish(d, x.nick, again));
            bs.add(punish, "h 34!");
        }
        if (x.punish != null) {
            JButton un = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.mod.unpunish")), FunIcon.Kind.CHECK));
            un.addActionListener(e -> ModTools.unpunish(x.nick, again));
            bs.add(un, "h 34!");
        }
        JButton card = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.modpage.card")), FunIcon.Kind.FRIENDS));
        card.addActionListener(e -> PlayerCard.open(d, x.nick));
        bs.add(card, "h 34!");
        JButton sk = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.modpage.tab.skin")), FunIcon.Kind.SKIN));
        sk.addActionListener(e -> showSkin(x.nick));
        bs.add(sk, "h 34!");
        JButton hist = LookUi.secondary(new JButton(tr("community.modpage.fullLog")));
        hist.addActionListener(e -> {
            logHints.set(x.nick);
            logBefore = 0;
            tabs.setSelectedIndex(2);
            loadLog();
        });
        bs.add(hist, "h 34!");
        if (x.grant) {
            JButton give = LookUi.primary(KidUi.iconButton(new JButton(tr("cos.grant.button")), FunIcon.Kind.STAR));
            give.addActionListener(e -> GrantDialog.open(d, x.nick, again));
            bs.add(give, "h 34!");
        }
        player.add(bs, "gapbottom 6");

        section(tr("community.modpage.sec.swears", x.swears.size()));
        for (ModPanel.Swear s : x.swears) line(when(s.at) + "  ·  " + where(s.src) + "  ·  " + s.n, s.text, p);
        section(tr("community.modpage.sec.log", x.log.size()));
        for (ModPanel.Entry e : x.log) line(when(e.at) + "  ·  " + e.mod, op(e.op, e.minutes) + (e.text.isEmpty() ? "" : ": " + said(e.op, e.text)), p);
        section(tr("community.modpage.sec.reports", x.reports.size()));
        for (ModPanel.Report r : x.reports) line(when(r.at) + "  ·  " + where(r.kind) + "  ·  " + r.reporter, r.reason + (r.text.isEmpty() ? "" : "\n«" + r.text + "»"), r.img, p);
        section(tr("community.modpage.sec.chat", x.chat.size()));
        for (ModPanel.Line l : x.chat) line(when(l.at) + (l.hidden ? "  ·  " + tr("community.modpage.hidden") : ""), l.text, l.img, p);
        player.revalidate();
        player.repaint();
    }

    private void section(String text) {
        JLabel h = new JLabel(text);
        h.setFont(Fonts.derive(h.getFont(), Font.BOLD, 13f));
        h.setForeground(LookTheme.palette().text3);
        player.add(h, "gaptop 8");
    }

    private void line(String head, String text, LookTheme.Palette p) {
        line(head, text, "", p);
    }

    /** {@code img}: картинка з загального чату (модератору сервер віддає і сховану) або порожньо. */
    private void line(String head, String text, String img, LookTheme.Palette p) {
        JPanel r = new JPanel(Mig.of("insets 6 10 6 10, wrap 1, gap 0 2, fillx", "[grow,fill]", ""));
        r.setBackground(p.surface2);
        JLabel h = new JLabel(head);
        h.setFont(h.getFont().deriveFont(11.5f));
        h.setForeground(p.text3);
        r.add(h);
        if (!text.isEmpty() || img.isEmpty()) r.add(KidUi.text(text, 12.5f, false), "wmin 0");
        if (!img.isEmpty()) r.add(ChatPics.pic(img), "growx 0");
        player.add(r);
    }

    private void fail(Throwable ex) {
        CommunityDock.toastError(ex);
    }

    // ------------------------------------------------------------------ підписи

    private static String when(long at) {
        return at <= 0 ? "" : new SimpleDateFormat("dd.MM.yy HH:mm").format(new Date(at * 1000));
    }

    private static String day(long at) {
        return new SimpleDateFormat("dd.MM.yyyy").format(new Date(at * 1000));
    }

    /** Текст дії: у видачі прикрас назви предметів, решта як є. */
    private static String said(String op, String text) {
        return op.startsWith("cos_") ? GrantDialog.names(text) : text;
    }

    /** Назва дії модератора з lang; незнайома: як є. */
    static String op(String op, int minutes) {
        String k = "community.modpage.op." + op, s = tr(k);
        if (s == null || s.equals(k) || s.startsWith("${")) s = op;
        if (minutes > 0) s += " " + tr("community.modpage.forMin", term(minutes));
        return s;
    }

    private static String term(int minutes) {
        if (minutes % 10080 == 0) return tr("community.modpage.nWeeks", minutes / 10080);
        if (minutes % 1440 == 0) return tr("community.modpage.nDays", minutes / 1440);
        if (minutes % 60 == 0) return tr("community.modpage.nHours", minutes / 60);
        return tr("community.modpage.nMin", minutes);
    }

    /** Де це було: розділ скарги чи дія сервера, на якій піймано мат (chat_send, forum_reply, pub_comment ...). */
    private static String where(String kind) {
        String g = kind.startsWith("chat") ? "chat" : kind.startsWith("forum") ? "forum" : kind.startsWith("pub") ? "pub"
                : kind.startsWith("party") ? "party" : kind.startsWith("feed") ? "feed"
                : kind.startsWith("prof") || kind.startsWith("shot") ? "profile" : kind;
        String k = "community.modpage.where." + g, s = tr(k);
        return s == null || s.equals(k) || s.startsWith("${") ? kind : s;
    }

    // ------------------------------------------------------------------ таблиця

    /** Таблиця лише для читання; {@code nickCol}: стовпець з ніком гравця (подвійний клік і правий клік). */
    private final class Table {
        final DefaultTableModel model;
        final JTable table;
        final int nickCol;
        /** Ще пункти в меню правої кнопки: номер рядка в моделі. */
        java.util.function.BiConsumer<JPopupMenu, Integer> more;

        /** Обраний рядок моделі, -1: немає. */
        int row() {
            int r = table.getSelectedRow();
            return r < 0 ? -1 : table.convertRowIndexToModel(r);
        }

        Table(String[] cols, int nickCol, int[] widths) {
            this.nickCol = nickCol;
            model = new DefaultTableModel(cols, 0) {
                @Override
                public boolean isCellEditable(int r, int c) {
                    return false;
                }
            };
            table = new JTable(model);
            // 24.12.2026: довгий текст скорочується за справжньою шириною на екрані (на 125-150% його кінець різав край)
            table.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                    super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                    Insets in = getInsets();
                    int w = t.getColumnModel().getColumn(col).getWidth() - t.getIntercellSpacing().width - in.left - in.right - 2;
                    setText(com.gummer.launcher.ui2.Ui.fit(getText().replaceAll("\\s+", " "), DockUi.metrics(getFont()), w));
                    return this;
                }
            });
            table.setRowHeight(28);
            table.setAutoCreateRowSorter(true);
            table.setFillsViewportHeight(true);
            table.getTableHeader().setReorderingAllowed(false);
            for (int i = 0; i < widths.length && i < cols.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                        String n = nickAt(e);
                        if (n != null) showPlayer(n);
                    }
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    pop(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    pop(e);
                }

                private void pop(MouseEvent e) {
                    if (!e.isPopupTrigger()) return;
                    final String n = nickAt(e);
                    if (n == null) return;
                    JPopupMenu m = DockUi.menu();
                    if (more != null && row() >= 0) {
                        more.accept(m, row());
                        if (m.getComponentCount() > 0) DockUi.separator(m);
                    }
                    DockUi.item(m, FunIcon.Kind.FRIENDS, tr("community.modpage.openOn", DockUi.shortNick(n)), () -> showPlayer(n));
                    DockUi.item(m, FunIcon.Kind.SKIN, tr("community.modskin.menu", DockUi.shortNick(n)), () -> showSkin(n));
                    DockUi.item(m, FunIcon.Kind.MIC, tr("community.mod.punishMenu", DockUi.shortNick(n)), () -> ModTools.punish(d, n, ModPage.this::reloadLists));
                    DockUi.item(m, FunIcon.Kind.CHECK, tr("community.mod.unpunish"), () -> ModTools.unpunish(n, ModPage.this::reloadLists));
                    m.show(table, e.getX(), e.getY());
                }
            });
        }

        String nickAt(MouseEvent e) {
            int r = table.rowAtPoint(e.getPoint());
            if (r < 0) return null;
            table.setRowSelectionInterval(r, r);
            Object v = model.getValueAt(table.convertRowIndexToModel(r), nickCol);
            String n = v == null ? "" : v.toString().trim();
            return n.isEmpty() || n.startsWith("discord:") || n.contains(" ") ? null : n;
        }

        void clear() {
            model.setRowCount(0);
        }

        void add(Object... row) {
            model.addRow(row);
        }

        void empty(String text) {
            if (model.getRowCount() > 0) return;
            Object[] row = new Object[model.getColumnCount()];
            int at = nickCol == 0 ? 1 : 0; // найширший стовпець, крім ніка: у вузькому видно лише «За цей час ...»
            for (int i = 0; i < row.length && i < table.getColumnModel().getColumnCount(); i++)
                if (i != nickCol && table.getColumnModel().getColumn(i).getPreferredWidth() > table.getColumnModel().getColumn(at).getPreferredWidth()) at = i;
            row[at] = text;
            model.addRow(row);
        }
    }

    private void reloadLists() {
        loadActive();
        if (swears.model.getRowCount() > 0) loadSwears();
        if (shown != null && tabs.getSelectedIndex() == 4) showPlayer(shown);
    }
}
