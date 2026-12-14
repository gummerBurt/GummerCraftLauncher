/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.horizon.Horizon;
import com.gummer.launcher.horizon.HorizonMods;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 14.12.2026 (гаммер: «додавай можливість ставити моди. Загалом так само, але ... між помічником і налаштуваннями
 * збірки додай кнопку "моди"»): вікно «Моди» розділу «Vanilla (Rust)». Каталог Horizon ({@link HorizonMods}) трьома
 * вкладками (моди, шейдери, ресурспаки), пошук, «Встановити» / «Оновити до» / «Видалити» в кожному рядку і «Оновити все».
 * Нове в каталозі з'являється тут само; встановлене оновлюється перед кожним запуском ({@link HorizonMods#beforeLaunch}).
 */
public final class HorizonModsDialog {

    private static final Logger log = Logger.getLogger(HorizonModsDialog.class.getName());
    private static final int ICON = 44;
    /** Рядків за раз: решта з кнопкою «Показати ще» (каталог невеликий, але без кількох сотень карток одразу). */
    private static final int PAGE = 40;
    private static final Map<String, Object> ICONS = new ConcurrentHashMap<String, Object>();
    private static final Object NO_ICON = new Object();

    private final Launcher launcher;
    private final Instance instance;
    private final File game;
    private final String mc;
    private final JDialog d;
    private final JPanel list = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
    /** 14.12.2026 (гаммер: «на ванілу (раст) теж зроби на підгрузку модів "екран завантаження", як в модпаках і модах
     * в інших місцях»): підпис стану з крапками, що біжать (Loading.Dots), як у сторінках Modrinth і CurseForge. */
    private final com.gummer.launcher.look.Loading.Dots status = new com.gummer.launcher.look.Loading.Dots();

    /** Великі крапки посередині списку, поки вантажиться каталог. */
    private com.gummer.launcher.look.Loading.Dots big;

    /** Текст без «...» у кінці: крапки малює Loading.Dots. */
    private static String noDots(String s) {
        return s.replaceAll("[.\u2026]+$", "");
    }
    private final JTextField search = new JTextField();
    private final JButton updateAll = new JButton();
    private final List<JToggleButton> tabs = new ArrayList<JToggleButton>();
    private HorizonMods.Kind kind = HorizonMods.Kind.MOD;
    private HorizonMods.Catalog catalog;
    private Map<String, JsonNode> installed;
    /** Моди, які гра відхилила за останнім запуском (HorizonMods.refused), рахуються раз на кожен новий {@link #installed}. */
    private Map<String, String> refused;
    private Map<String, JsonNode> refusedFor;
    private int shown = PAGE;
    private boolean busy;

    private HorizonModsDialog(Window owner, Launcher launcher, Instance instance) {
        this.launcher = launcher;
        this.instance = instance;
        this.game = instance.getContentDir();
        this.mc = Horizon.minecraft(launcher);
        d = new JDialog(owner, tr("hmods.windowTitle"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        LookTheme.Palette p = LookTheme.palette();

        JPanel root = new JPanel(new MigLayout("insets 20 22 16 22, wrap 1, gap 0 10, fill", "[grow,fill]", "[][][][grow,fill][]"));
        root.setOpaque(false);
        root.add(KidUi.header(FunIcon.Kind.BOX, tr("hmods.title", instance.getTitle()), tr("hmods.sub")), "wmin 0");

        JPanel bar = new JPanel(new MigLayout("insets 0, gap 6, fillx", "[][][]push[240!]", "[32!]"));
        bar.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        String[] keys = {"hmods.tab.mods", "hmods.tab.shaders", "hmods.tab.packs"};
        for (int i = 0; i < 3; i++) {
            final HorizonMods.Kind k = HorizonMods.Kind.values()[i];
            JToggleButton t = hand(new JToggleButton(tr(keys[i]), i == 0));
            t.putClientProperty("JButton.buttonType", "roundRect");
            t.setFocusable(false);
            t.addActionListener(e -> {
                kind = k;
                shown = PAGE;
                fill();
            });
            g.add(t);
            tabs.add(t);
            bar.add(t, "h 32!");
        }
        search.putClientProperty("JTextField.placeholderText", tr("hmods.search"));
        search.putClientProperty("JTextField.showClearButton", true);
        search.getDocument().addDocumentListener(new DocumentListener() {
            private final Timer t = new Timer(200, e -> {
                shown = PAGE;
                fill();
            });

            {
                t.setRepeats(false);
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                t.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                t.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                t.restart();
            }
        });
        bar.add(search, "h 32!, w 240!");
        root.add(bar);

        status.setForeground(p.text3);
        status.setFont(status.getFont().deriveFont(12.5f));
        root.add(status);

        list.setOpaque(false);
        // 14.12.2026 (гаммер: «моди з'їхали (кнопка встановити)»): ширина списку дорівнює ширині видимої частини, інакше
        // довгий рядок під описом (версія, завантаження, підпис) розпирав картку і кнопка йшла за край
        JPanel holder = new TrackWidth(new BorderLayout());
        holder.setOpaque(false);
        holder.add(list, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(holder);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        root.add(scroll, "grow, wmin 0, hmin 200");

        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "[]push[]", "[34!]"));
        buttons.setOpaque(false);
        LookUi.secondary(hand(updateAll));
        updateAll.setVisible(false);
        updateAll.addActionListener(e -> updateAll());
        buttons.add(updateAll);
        JButton done = LookUi.primary(hand(new JButton(tr("hmods.done"))));
        done.addActionListener(e -> d.dispose());
        buttons.add(done);
        root.add(buttons);

        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        Dimension size = LookTheme.fitToScreen(d, 780, 680, 560, 420);
        d.setSize(size);
        d.setLocationRelativeTo(owner);
    }

    /** Відкрити вікно «Моди» для збірки «Vanilla (Rust)». */
    public static void open(Window owner, Launcher launcher, Instance instance) {
        HorizonModsDialog h = new HorizonModsDialog(owner, launcher, instance);
        h.load(false);
        h.d.setVisible(true);
    }

    private void load(boolean force) {
        status.idle(" "); // підпис завантаження один, великий посередині списку
        list.removeAll();
        // поки каталог вантажиться, посередині списку великі крапки з підписом, а не порожнеча
        if (big != null) big.idle(" ");
        big = new com.gummer.launcher.look.Loading.Dots();
        big.setFont(big.getFont().deriveFont(Font.BOLD, 15f));
        big.setForeground(status.getForeground());
        big.busy(noDots(tr("hmods.loading")));
        // Dots малює крапки одразу після тексту, рахуючи від лівого краю, тож по центру ставимо саму мітку, а не текст у ній
        list.add(big, "growx 0, alignx center, gaptop 60, gapbottom 60");
        list.revalidate();
        list.repaint();
        new SwingWorker<HorizonMods.Catalog, Void>() {
            @Override
            protected HorizonMods.Catalog doInBackground() throws Exception {
                return force ? HorizonMods.catalog(launcher.getBaseDir(), true) : HorizonMods.cached(launcher.getBaseDir());
            }

            @Override
            protected void done() {
                // великі крапки прибрати і зупинити (idle прибирає їх з таймера анімації Loading)
                if (big != null) big.idle(" ");
                big = null;
                list.removeAll();
                status.idle(" ");
                try {
                    catalog = get();
                    installed = HorizonMods.installed(game);
                    fill();
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    log.log(Level.INFO, "Horizon mods: catalog", c);
                    status.setText(tr("hmods.failed", c.getMessage()));
                }
            }
        }.execute();
    }

    /** Список під поточну вкладку і пошук: встановлене згори, далі за завантаженнями. */
    private void fill() {
        if (catalog == null) return;
        String q = search.getText().trim().toLowerCase(Locale.ROOT);
        List<HorizonMods.Project> rows = new ArrayList<HorizonMods.Project>();
        int updates = 0;
        for (HorizonMods.Project p : catalog.projects) {
            HorizonMods.State st = HorizonMods.stateOf(catalog, p, installed, mc);
            if (st == HorizonMods.State.UPDATE) updates++;
            if (p.kind != kind) continue;
            if (st == HorizonMods.State.REVOKED && !installed.containsKey(p.id)) continue;
            if (!q.isEmpty()) {
                String hay = (p.name + " " + p.id + " " + p.summary + " " + String.join(" ", p.authors)).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            rows.add(p);
        }
        rows.sort((a, b) -> {
            int ia = installed.containsKey(a.id) ? 0 : 1, ib = installed.containsKey(b.id) ? 0 : 1;
            if (ia != ib) return ia - ib;
            return Long.compare(b.downloads, a.downloads);
        });
        list.removeAll();
        if (rows.isEmpty()) {
            JLabel none = new JLabel(tr("hmods.none"));
            none.setForeground(LookTheme.palette().text3);
            list.add(none, "gaptop 20, center");
        }
        for (int i = 0; i < rows.size() && i < shown; i++) list.add(row(rows.get(i)), "wmin 0");
        if (rows.size() > shown) {
            JButton more = LookUi.secondary(hand(new JButton(tr("hmods.more", rows.size() - shown))));
            more.addActionListener(e -> {
                shown += PAGE;
                fill();
            });
            list.add(more, "center, gaptop 4");
        }
        if (kind == HorizonMods.Kind.MOD && catalog.nativeMods > 0 && q.isEmpty()) {
            JTextArea note = LookUi.body(tr("hmods.native", catalog.nativeMods), true);
            list.add(note, "gaptop 6, wmin 0");
        }
        list.revalidate();
        list.repaint();
        String head = tr("hmods.count", rows.size());
        if (catalog.offline) head += " · " + tr("hmods.offline");
        status.setText(head);
        updateAll.setText(tr("hmods.updateAll", updates));
        updateAll.setVisible(updates > 0);
        updateAll.setEnabled(!busy);
    }

    private JPanel row(HorizonMods.Project p) {
        LookTheme.Palette pal = LookTheme.palette();
        JPanel card = LookUi.card("insets 10 12 10 12, gap 12 2, fillx", "[" + ICON + "!][grow,fill][]", "[]0[]0[]");
        JLabel icon = new JLabel();
        icon.setPreferredSize(new Dimension(ICON, ICON));
        icon.setHorizontalAlignment(SwingConstants.CENTER);
        loadIcon(p.icon, icon);
        card.add(icon, "spany 3, aligny top");

        JLabel name = new JLabel(p.name + (p.authors.isEmpty() ? "" : "  ·  " + String.join(", ", p.authors)));
        name.setFont(name.getFont().deriveFont(Font.BOLD, 14f));
        name.setForeground(pal.text);
        card.add(name, "wmin 0");

        HorizonMods.State st = HorizonMods.stateOf(catalog, p, installed, mc);
        JButton action = hand(new JButton());
        action.setFocusable(false);
        HorizonMods.Version v = p.newest(mc);
        switch (st) {
            case INSTALL:
                action.setText(tr("hmods.install"));
                LookUi.primary(action);
                action.addActionListener(e -> install(p, action));
                break;
            case UPDATE:
                action.setText(tr("hmods.update", v.version));
                LookUi.primary(action);
                action.addActionListener(e -> install(p, action));
                break;
            case INSTALLED:
                action.setText(tr("hmods.remove"));
                LookUi.secondary(action);
                action.addActionListener(e -> remove(p, action));
                break;
            default:
                action.setText(tr("hmods.remove"));
                LookUi.danger(action);
                action.addActionListener(e -> remove(p, action));
                break;
        }
        action.setEnabled(!busy);
        card.add(action, "spany 3, aligny center, h 32!, wmin 112, wrap");

        TwoLines about = new TwoLines(p.summary, pal.text2);
        com.gummer.launcher.look.DescPane desc = new com.gummer.launcher.look.DescPane(about, about::setText, p.summary, p.name); // 14.12.2026: опис українською
        card.add(desc, "wmin 0, growx, wrap");

        StringBuilder meta = new StringBuilder();
        JsonNode rec = installed.get(p.id);
        if (rec != null) meta.append(tr("hmods.installedVersion", rec.path("version").asText(""))).append("  ·  ");
        else if (v != null) meta.append(v.version).append("  ·  ");
        if (p.downloads > 0) meta.append(tr("hmods.downloads", p.downloads)).append("  ·  ");
        meta.append(tr(p.signed() ? "hmods.signed" : "hmods.unsigned"));
        String revoked = rec != null ? catalog.revoked(p.id, rec.path("sha256").asText()) : null;
        if (revoked != null) meta.append("  ·  ").append(tr("hmods.revoked", revoked));
        JLabel m = new JLabel(meta.toString());
        m.setFont(m.getFont().deriveFont(12f));
        m.setForeground(revoked != null ? new Color(0xEF5A50) : pal.text3);
        card.add(m, "wmin 0");
        // 14.12.2026: гра відхилила мод на останньому запуску (старий API модів Horizon); причину англійською видно в підказці
        String why = rec != null ? refusedMap().get(p.id) : null;
        if (why != null) {
            TwoLines r = new TwoLines(tr("hmods.refused"), new Color(0xEF5A50));
            r.setToolTipText(why);
            card.add(r, "newline, skip 1, wmin 0, growx");
        }
        return card;
    }

    /** 14.12.2026 (гаммер: «стрілочка не стає пальчиком коли наводиш на кнопки»): курсор-палець на кнопках вікна. */
    private static <T extends JComponent> T hand(T c) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return c;
    }

    /** Панель у JScrollPane, що завжди має ширину видимої частини (прокрутка лише вертикальна). */
    static final class TrackWidth extends JPanel implements Scrollable {
        TrackWidth(LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(24, visible.height - 48);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private Map<String, String> refusedMap() {
        if (installed == null) return java.util.Collections.emptyMap();
        if (refusedFor != installed) {
            refused = HorizonMods.refused(game, installed);
            refusedFor = installed;
        }
        return refused;
    }

    /**
     * Опис у два рядки за шириною, «…» в кінці другого (Ui.fit2). JTextArea з переносом у рядку з кнопкою праворуч
     * рахував ширину до розкладки і заходив під кнопку (проба 14.12).
     */
    private static final class TwoLines extends JComponent {
        private String text;

        TwoLines(String text, Color color) {
            setForeground(color);
            setFont(UIManager.getFont("Label.font").deriveFont(12.5f));
            setText(text);
        }

        void setText(String text) {
            this.text = text == null ? "" : text.replace('\n', ' ').trim();
            setToolTipText(this.text.isEmpty() ? null : this.text);
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(80, fm.getHeight() * 2);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(10, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = com.gummer.launcher.ui3.Ui.smooth(g);
            g2.setFont(getFont());
            g2.setColor(getForeground());
            FontMetrics fm = g2.getFontMetrics();
            String[] lines = com.gummer.launcher.ui3.Ui.fit2(text, fm, Math.max(10, getWidth() - 2));
            for (int i = 0; i < lines.length; i++) g2.drawString(lines[i], 0, fm.getAscent() + i * fm.getHeight());
            g2.dispose();
        }
    }

    private void loadIcon(String url, JLabel target) {
        if (url == null || !url.startsWith("https://")) return;
        Object cached = ICONS.get(url);
        if (cached instanceof Icon) {
            target.setIcon((Icon) cached);
            return;
        }
        if (cached == NO_ICON) return;
        com.gummer.launcher.manage.ModrinthBrowse.POOL.submit(() -> {
            Object result = NO_ICON;
            try {
                BufferedImage img = ImageIO.read(new java.net.URL(url));
                if (img != null) result = new com.skcraft.launcher.swing.CrispIcon(img, ICON, ICON);
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Horizon mods: icon " + url, e);
            }
            ICONS.put(url, result);
            final Object r = result;
            SwingUtilities.invokeLater(() -> {
                if (r instanceof Icon) target.setIcon((Icon) r);
            });
        });
    }

    private void install(HorizonMods.Project p, JButton action) {
        setBusy(true);
        action.setText(tr("hmods.working"));
        status.busy(noDots(tr("hmods.working")));
        new SwingWorker<HorizonMods.Version, Void>() {
            @Override
            protected HorizonMods.Version doInBackground() throws Exception {
                return HorizonMods.install(launcher.getBaseDir(), game, catalog, p, mc);
            }

            @Override
            protected void done() {
                setBusy(false);
                status.idle(" ");
                String msg = null;
                try {
                    HorizonMods.Version v = get();
                    String note = p.kind == HorizonMods.Kind.SHADER ? " " + tr("hmods.shaderNote")
                            : p.kind == HorizonMods.Kind.RESOURCEPACK ? " " + tr("hmods.packNote") : "";
                    msg = tr("hmods.installed", p.name, v.version) + note;
                } catch (Exception e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    log.log(Level.INFO, "Horizon mods: install " + p.id, c);
                    JOptionPane.showMessageDialog(d, tr("hmods.installFailed", p.name, c.getMessage()), tr("hmods.windowTitle"), JOptionPane.WARNING_MESSAGE);
                }
                installed = HorizonMods.installed(game);
                fill();
                if (msg != null) status.setText(msg);
            }
        }.execute();
    }

    private void remove(HorizonMods.Project p, JButton action) {
        if (JOptionPane.showConfirmDialog(d, tr("hmods.removeConfirm", p.name), tr("hmods.windowTitle"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            boolean trash = HorizonMods.remove(game, p.id);
            installed = HorizonMods.installed(game);
            fill();
            status.setText(tr(trash ? "hmods.removedTrash" : "hmods.removedFolder", p.name));
        } catch (IOException e) {
            log.log(Level.INFO, "Horizon mods: remove " + p.id, e);
            JOptionPane.showMessageDialog(d, tr("hmods.removeFailed", p.name, e.getMessage()), tr("hmods.windowTitle"), JOptionPane.WARNING_MESSAGE);
        }
    }

    private void updateAll() {
        List<HorizonMods.Project> todo = new ArrayList<HorizonMods.Project>();
        for (HorizonMods.Project p : catalog.projects) {
            if (HorizonMods.stateOf(catalog, p, installed, mc) == HorizonMods.State.UPDATE) todo.add(p);
        }
        if (todo.isEmpty()) return;
        setBusy(true);
        status.busy(noDots(tr("hmods.working")));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                int ok = 0;
                StringBuilder failed = new StringBuilder();
                for (HorizonMods.Project p : todo) {
                    try {
                        HorizonMods.install(launcher.getBaseDir(), game, catalog, p, mc);
                        ok++;
                    } catch (IOException e) {
                        log.log(Level.INFO, "Horizon mods: update " + p.id, e);
                        failed.append(failed.length() > 0 ? ", " : "").append(p.name);
                    }
                }
                return failed.length() == 0 ? tr("hmods.updatedAll", ok) : tr("hmods.updatedSome", ok, failed.toString());
            }

            @Override
            protected void done() {
                setBusy(false);
                status.idle(" ");
                installed = HorizonMods.installed(game);
                fill();
                try {
                    status.setText(get());
                } catch (Exception ignored) {
                    // підсумок лише текстом
                }
            }
        }.execute();
    }

    private void setBusy(boolean on) {
        busy = on;
        for (JToggleButton t : tabs) t.setEnabled(!on);
        updateAll.setEnabled(!on);
        for (Component c : list.getComponents()) {
            if (!(c instanceof JPanel)) continue;
            for (Component k : ((JPanel) c).getComponents()) if (k instanceof JButton) k.setEnabled(!on);
        }
    }
}
