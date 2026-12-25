/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Find;
import com.gummer.launcher.account.FriendTransfer;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.DescPane;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.ListModeSwitch;
import com.gummer.launcher.look.Loading;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.WrapRow;
import com.gummer.launcher.look.SearchFocus;
import com.gummer.launcher.manage.DescTranslate;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.schem.MineMev;
import com.gummer.launcher.schem.Schem;
import com.gummer.launcher.schem.SchemFiles;
import com.gummer.launcher.schem.SchemInstall;
import com.gummer.launcher.util.IdlePool;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «додай в "керування збіркою" між шейдерами і світами розділ "Схематика" котрий буде встановлювати моди на
 * схематику, вестиме на каталог схематик в спільноті та на каталог схематик MineMev. Зроби там адекватний пошук, категорії
 * схематик, фільтри по популярності ... Як в шейдерів, модів ітд»): дві підвкладки розділу «Схематики» вікон «Керування
 * збіркою» і «Моди»: {@link ModCard} над своїми файлами і {@link Search} з двома каталогами.
 */
final class SchemPage {

    /** Підвкладка, яка вантажиться, коли її відкривають (або трохи наперед). */
    interface Lazy {
        void loadIfNeeded();

        boolean ready();

        /** За скільки мс після відкриття сторінки вантажити наперед. */
        int delay();
    }

    /** Що змінилось у збірці. {@code mod}: додано мод, а не лише схематику. */
    interface Changed {
        void run(boolean mod);
    }

    private static final Logger log = Logger.getLogger(SchemPage.class.getName());
    private static final int TW = 112, TH = 70, ROW_H = 88, CHUNK = 5;
    /** Скільки список під крапками чекає на картинки (далі вони з'являються вже в рядках). */
    private static final int PICS_WAIT_MS = 2000;
    private static final java.util.regex.Pattern CHINESE = java.util.regex.Pattern.compile("[\\u3040-\\u30ff\\u4e00-\\u9fff]{4}");
    private static final String HOW_SEEN = "schem.how.seen";

    private static final ExecutorService PICS = IdlePool.of(8, r -> {
        Thread t = new Thread(r, "schem-pictures");
        t.setDaemon(true);
        return t;
    });

    private SchemPage() {
    }

    // ------------------------------------------------------------------ мод для схематик

    /** Картка над «Мої схематики»: мода ще немає (кнопка «Встановити мод») чи вже є (кнопка «Як показати в грі»). */
    static final class ModCard extends JPanel {
        private final Instance in;
        private final Changed changed;
        private final JTextArea text = LookUi.body(" ", true);
        private final JButton install = LookUi.primary(new JButton(tr("manage.schem.mod.install")));
        private final JButton how = LookUi.secondary(new JButton(tr("manage.schem.how")));
        private String mod;
        private int seq;
        /** 22.12.2026: схематики, які гравець поклав у теку сам, а мод цієї версії гри їх не відкриє. */
        private final JButton fix = LookUi.primary(new JButton(tr("manage.schem.fix")));

        ModCard(Instance in, Changed changed) {
            super(new BorderLayout());
            this.in = in;
            this.changed = changed;
            setOpaque(false);
            JPanel c = LookUi.card("insets 11 18 12 18, gap 12 0, fillx, hidemode 3", "[][0:0:,grow,fill][]", "[]0[]");
            c.add(FunIcon.label(FunIcon.Kind.BLUEPRINT, 44), "spany 2, aligny center");
            c.add(LookUi.title(tr("manage.schem.mod.title"), 15f), "wmin 0");
            JPanel b = new JPanel(new MigLayout("insets 0, gap 0, hidemode 3", "[]", "[]"));
            b.setOpaque(false);
            b.add(install, "h 34!");
            b.add(fix, "h 34!, gapright 8");
            b.add(how, "h 34!");
            c.add(b, "spany 2, aligny center, wrap");
            c.add(text, "wmin 0");
            add(c);
            install.setVisible(false);
            how.setVisible(false);
            fix.setVisible(false);
            fix.addActionListener(e -> fix());
            install.addActionListener(e -> install());
            how.addActionListener(e -> SchemUi.how(SwingUtilities.getWindowAncestor(this), mod));
            text.setText(tr("manage.schem.mod.checking"));
        }

        /** Чи є мод зараз: читає моди збірки, тож у фоні. */
        void refresh() {
            final int my = ++seq;
            CommunityDock.background(() -> SchemInstall.plan(in, Schem.LITEMATIC), p -> {
                if (my != seq) return;
                mod = p.mod;
                boolean ready = p.state == SchemInstall.State.READY;
                how.setVisible(ready);
                install.setVisible(p.state == SchemInstall.State.ADD);
                say(ready ? tr("manage.schem.mod.have", SchemInstall.title(p.mod))
                        : p.state == SchemInstall.State.ADD ? tr("manage.schem.mod.need", SchemInstall.title(p.mod)) : tr("manage.schem.mod.none"));
                fix.setVisible(false);
                if (ready) CommunityDock.background(() -> SchemInstall.tooNew(in).size(), n -> {
                    if (my != seq || n == 0) return;
                    fix.setVisible(true);
                    say(tr("manage.schem.tooNew", SchemInstall.title(p.mod), ModrinthBrowse.gameVersionOf(in), n));
                }, ex -> {
                });
            }, ex -> {
                if (my == seq) say(tr("manage.schem.mod.none"));
            });
        }

        private void fix() {
            fix.setEnabled(false);
            CommunityDock.background(() -> SchemInstall.prepare(in), n -> {
                fix.setEnabled(true);
                InstanceManageDialog.notifySuccess(tr("manage.schem.fixed", n));
                refresh();
            }, ex -> {
                fix.setEnabled(true);
                log.log(Level.WARNING, "Schematics not prepared", ex);
                SwingHelper.showErrorDialog(SwingUtilities.getWindowAncestor(this), tr("manage.schem.fixFailed"), tr("manage.schem.title"));
            });
        }

        private void say(String s) {
            text.setText(s);
            InstanceManageDialog.relayoutLater(this);
        }

        private void install() {
            ++seq;
            final String was = install.getText();
            install.setEnabled(false);
            Loading.keepWidth(install, tr("manage.browse.installing"));
            CommunityDock.background(() -> SchemInstall.mod(in, Schem.LITEMATIC), d -> {
                install.setEnabled(true);
                Loading.keepWidth(install, was);
                changed.run(d.added);
                InstanceManageDialog.notifySuccess(tr("manage.schem.mod.done", SchemInstall.title(d.mod)));
                refresh();
            }, ex -> {
                log.log(Level.WARNING, "Schematic mod failed", ex);
                install.setEnabled(true);
                Loading.keepWidth(install, was);
                SwingHelper.showErrorDialog(SwingUtilities.getWindowAncestor(this), CommunityDock.errorText(FriendTransfer.error("schem_mod")), tr("manage.schem.title"));
            });
        }
    }

    // ------------------------------------------------------------------ пошук

    /** Одна знахідка будь-якого з каталогів. */
    private static final class Hit {
        String key, title, about, author, versions, page, warn;
        long count;
        Callable<BufferedImage> picture;
        MineMev.Post post;
        Hub.Item item;
        /** Вже додано; {@code several}: у публікації кілька файлів, тож можна додати ще. */
        boolean added, several;
    }

    private static final class Result {
        final List<Hit> hits = new ArrayList<Hit>();
        int total;
        boolean more;
        /** Під версію збірки нічого немає, показано для інших. */
        boolean anyVersion;
    }

    /** Готові мініатюри: повернення на вкладку і «Показати ще» без нового завантаження. Потік Swing. */
    private static final Map<String, BufferedImage> READY = Collections.synchronizedMap(new LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
            return size() > 120;
        }
    });

    static final class Search extends JPanel implements Lazy {
        private static final MineMev.Sort[] MM_SORT = MineMev.Sort.values();
        private static final String[] HUB_SORT = {Find.ALL, Find.NEW, Find.RATE, Find.GOT};

        private final Launcher launcher;
        private final Instance in;
        private final Changed changed;
        private final LookTheme.Palette pal = LookTheme.palette();
        private final String game, family;
        private final JTextField query = SearchFocus.of(new JTextField());
        private final JComboBox<String> category = new JComboBox<String>(), sort = new JComboBox<String>();
        private final JCheckBox fits;
        private final JTextArea hint = LookUi.body(" ", true);
        private final Loading.Dots status = new Loading.Dots();
        /** Довге пояснення замість рядка стану: переноситься, а не обрізається. */
        private final JTextArea note = LookUi.body(" ", true);
        private final JPanel results = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 2, fillx", "[grow,fill]", ""));
        private final JButton more = LookUi.secondary(new JButton(tr("manage.browse.more")));
        private final JButton hub = LookUi.secondary(new JButton(tr("manage.schem.openHub")));
        /** Каталог «Спільноти», а не MineMev. */
        private boolean community, loaded, filling;
        private int page, generation;
        private Runnable parked;

        Search(Launcher launcher, Instance in, Changed changed) {
            super(new BorderLayout());
            this.launcher = launcher;
            this.in = in;
            this.changed = changed;
            setOpaque(false);
            game = ModrinthBrowse.gameVersionOf(in);
            family = MineMev.family(game);
            JPanel c = LookUi.card("insets 11 18 12 18, wrap 1, gap 0 4, fillx", "[grow,fill]", "");
            // ListModeSwitch: перший підпис праворуч, другий ліворуч
            c.add(new ListModeSwitch(tr("manage.schem.src.hub"), tr("manage.schem.src.minemev"), true, minemev -> {
                if (community == !minemev) return;
                community = !minemev;
                fill();
                loaded = true;
                search(false);
            }), "w 0:360:100%, h 32!");
            c.add(hint, "wmin 0");

            JButton go = LookUi.secondary(new JButton(tr("manage.browse.search")));
            JPanel row = new JPanel(new MigLayout("insets 0, gap 8, fillx, hidemode 3", "[grow,fill][]", "[32!]"));
            row.setOpaque(false);
            query.putClientProperty("JTextField.placeholderText", tr("manage.schem.placeholder"));
            query.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
            row.add(query, "wmin 0, h 32!");
            row.add(go, "h 32!");
            c.add(row, "wmin 0, gaptop 6");

            fits = new JCheckBox(tr("manage.schem.fits", family.endsWith(".") ? family + "x" : family), true);
            fits.setOpaque(false);
            fits.setToolTipText(tr("manage.schem.fitsTip"));
            JPanel filters = WrapRow.panel();
            category.setMaximumRowCount(14);
            category.getAccessibleContext().setAccessibleName(tr("manage.schem.category"));
            sort.getAccessibleContext().setAccessibleName(tr("manage.schem.sort"));
            WrapRow.add(filters, category);
            WrapRow.add(filters, sort);
            WrapRow.add(filters, fits);
            WrapRow.add(filters, hub);
            c.add(filters, "wmin 0");

            status.setForeground(pal.text3);
            status.setFont(status.getFont().deriveFont(12f));
            c.add(status, "wmin 0, gaptop 2, hidemode 3");
            note.setVisible(false);
            c.add(note, "wmin 0, gaptop 2, hidemode 3");
            results.setOpaque(false);
            c.add(results, "wmin 0, gaptop 4");
            JPanel moreRow = new JPanel(new MigLayout("insets 0, fillx, hidemode 3", "push[]push", "[]"));
            moreRow.setOpaque(false);
            moreRow.add(more, "h 32!");
            more.setVisible(false);
            c.add(moreRow, "wmin 0, gaptop 4");
            add(c);

            go.addActionListener(e -> search(false));
            query.addActionListener(e -> search(false));
            java.awt.event.ActionListener again = e -> {
                if (!filling) search(false);
            };
            category.addActionListener(again);
            sort.addActionListener(again);
            fits.addActionListener(again);
            more.addActionListener(e -> search(true));
            hub.addActionListener(e -> CommunityDock.openHub(Hub.SCHEM));
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && parked != null) {
                    Runnable r = parked;
                    parked = null;
                    SwingUtilities.invokeLater(r);
                }
            });
            fill();
        }

        /** Категорії, порядок і підказка обраного каталогу. */
        private void fill() {
            filling = true;
            List<String> cats = new ArrayList<String>(), sorts = new ArrayList<String>();
            if (community) {
                cats.add(tr("manage.schem.cat.all"));
                for (String t : Find.SCHEM_TAGS) cats.add(tr("community.tag." + t));
                for (String s : HUB_SORT) sorts.add(tr("community.hub.sort." + s));
            } else {
                for (MineMev.Category x : MineMev.Category.values()) cats.add(tr("manage.schem.cat." + x.name().toLowerCase(java.util.Locale.ROOT)));
                for (MineMev.Sort s : MM_SORT) sorts.add(tr("manage.schem.sort." + s.name().toLowerCase(java.util.Locale.ROOT)));
            }
            category.setModel(new DefaultComboBoxModel<String>(cats.toArray(new String[0])));
            sort.setModel(new DefaultComboBoxModel<String>(sorts.toArray(new String[0])));
            fits.setVisible(!community && !family.isEmpty());
            hub.setVisible(community && CommunityDock.present());
            hint.setText(tr(community ? "manage.schem.hint.hub" : "manage.schem.hint.minemev"));
            filling = false;
        }

        @Override
        public void loadIfNeeded() {
            if (loaded) return;
            loaded = true;
            search(false);
        }

        @Override
        public boolean ready() {
            return loaded;
        }

        @Override
        public int delay() {
            return 150;
        }

        private void search(final boolean append) {
            final int gen = append ? generation : ++generation;
            final int at = append ? page + 1 : 0;
            final boolean cm = community, fit = fits.isSelected();
            final String q = query.getText().trim();
            final int cat = Math.max(0, category.getSelectedIndex()), order = Math.max(0, sort.getSelectedIndex());
            note.setVisible(false);
            status.setVisible(true);
            status.busy(tr("manage.browse.loading").replaceAll("[.…]+$", ""));
            more.setEnabled(false);
            if (!append) {
                parked = null;
                results.removeAll();
                Loading.fill(results, 5, ROW_H, TH, "wmin 0");
                results.revalidate();
                results.repaint();
            }
            ModrinthBrowse.POOL.execute(() -> {
                Result r = null;
                Exception bad = null;
                try {
                    r = cm ? hub(q, cat, order, at) : mineMev(q, cat, order, at, fit);
                    pictures(r.hits);
                } catch (Exception e) {
                    log.log(Level.INFO, "Schematic search failed", e);
                    bad = e;
                }
                final Result got = r;
                final Exception failed = bad;
                SwingUtilities.invokeLater(() -> {
                    if (gen == generation) shown(got, failed, append, at, cm);
                });
            });
        }

        private void shown(Result r, Exception failed, boolean append, int at, boolean cm) {
            more.setEnabled(true);
            if (!append) results.removeAll();
            if (failed != null) {
                explain(cm ? CommunityDock.errorText(failed) : tr("manage.schem.failed"));
                more.setVisible(append); // сторінка не прийшла: кнопка залишається, щоб спробувати ще раз
                results.revalidate();
                results.repaint();
                return;
            }
            page = at;
            if (r.total == 0) explain(tr(cm && query.getText().trim().isEmpty() && category.getSelectedIndex() <= 0 ? "manage.schem.hubEmpty" : "manage.browse.nothing"));
            else if (r.anyVersion) explain(tr("manage.schem.otherVersions", game, r.total));
            else status.idle(tr("manage.browse.found", r.total));
            more.setVisible(r.more);
            results.revalidate();
            results.repaint();
            rows(r.hits, generation);
        }

        private void explain(String text) {
            status.idle(" ");
            status.setVisible(false);
            note.setText(text);
            note.setVisible(true);
        }

        /** Рядки порціями, як у пошуку модів: вікно між ними відповідає, а схована вкладка нічого не розкладає. */
        private void rows(final List<Hit> hits, final int gen) {
            final int[] at = {0}, keep = {-1};
            final JScrollPane[] sp = new JScrollPane[1];
            final Runnable[] step = new Runnable[1];
            step[0] = () -> {
                if (gen != generation || at[0] >= hits.size()) return;
                if (!isShowing()) {
                    parked = step[0];
                    return;
                }
                if (sp[0] == null) {
                    sp[0] = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
                    if (sp[0] != null) keep[0] = sp[0].getVerticalScrollBar().getValue();
                }
                boolean first = at[0] == 0;
                for (int to = Math.min(hits.size(), at[0] + CHUNK); at[0] < to; at[0]++) results.add(new Row(hits.get(at[0])), "wmin 0");
                results.revalidate();
                results.repaint();
                if (first) InstanceManageDialog.settleNow(results);
                if (at[0] < hits.size()) {
                    SwingUtilities.invokeLater(step[0]);
                    return;
                }
                InstanceManageDialog.relayoutLater(results);
                if (keep[0] >= 0) SwingUtilities.invokeLater(() -> sp[0].getVerticalScrollBar().setValue(keep[0]));
            };
            step[0].run();
        }

        // -------------------------------------------------- каталоги, у фоні

        private Result mineMev(String q, int cat, int order, int at, boolean fit) throws IOException {
            MineMev.Category c = MineMev.Category.values()[cat];
            MineMev.Sort s = MM_SORT[order];
            Result r = new Result();
            boolean wanted = fit && !family.isEmpty();
            MineMev.Page p = MineMev.search(q, c, s, wanted ? family : "", at + 1);
            if (wanted && p.total == 0 && at == 0) {
                p = MineMev.search(q, c, s, "", 1);
                r.anyVersion = p.total > 0;
            } else if (wanted && at > 0 && p.posts.isEmpty()) {
                p = MineMev.search(q, c, s, "", at + 1); // «Показати ще» у списку для інших версій
                r.anyVersion = true;
            }
            Map<String, String> added = SchemFiles.added(in);
            for (final MineMev.Post x : p.posts) {
                Hit h = new Hit();
                h.post = x;
                h.key = x.key();
                h.title = x.title;
                h.about = x.about;
                h.author = x.author;
                h.versions = x.versions;
                h.page = x.page;
                h.count = x.downloads;
                if (x.picture != null) h.picture = () -> MineMev.picture(x, TW * 2, TH * 2);
                for (String k : added.keySet()) {
                    boolean part = k.startsWith(h.key + "~");
                    if (!part && !k.equals(h.key) || !SchemFiles.has(in, k)) continue;
                    h.added = true;
                    h.several |= part;
                }
                r.hits.add(h);
            }
            r.total = p.total;
            r.more = p.more;
            return r;
        }

        private Result hub(String q, int cat, int order, int at) throws IOException {
            Map<String, String> f = new HashMap<String, String>();
            if (cat > 0) f.put(Find.TAG, Find.SCHEM_TAGS.get(cat - 1));
            Hub.Page p = Hub.list(Hub.SCHEM, new Find(HUB_SORT[order], q, Find.ANY, f), at);
            Result r = new Result();
            for (final Hub.Item x : p.items) {
                Hit h = new Hit();
                h.item = x;
                h.key = x.id;
                h.title = x.title;
                h.about = x.about;
                h.author = x.by.nick;
                h.versions = x.mc;
                h.count = x.got;
                if (x.shots.length > 0) h.picture = () -> LookPack.picture(Hub.image(x.id, x.shots[0], true));
                Set<String> no = SchemInstall.missing(in, x.needs);
                if (!no.isEmpty()) h.warn = tr("community.schem.lacks", String.join(", ", no));
                h.added = SchemFiles.has(in, x.id);
                r.hits.add(h);
            }
            r.total = Math.max(p.total, r.hits.size());
            r.more = p.more;
            return r;
        }

        /** Список з'являється вже з картинками, якщо вони встигають. */
        private void pictures(List<Hit> hits) throws InterruptedException {
            List<Future<?>> all = new ArrayList<Future<?>>();
            for (final Hit h : hits) if (h.picture != null && !READY.containsKey(h.key)) all.add(PICS.submit(() -> load(h)));
            long until = System.currentTimeMillis() + PICS_WAIT_MS;
            for (Future<?> f : all) {
                try {
                    f.get(Math.max(1, until - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                    // запізніла з'явиться у своєму рядку
                }
            }
        }

        private void load(Hit h) {
            for (int n = 0; n < 2; n++) { // разовий збій мережі не лишає рядок без картинки
                try {
                    BufferedImage img = h.picture.call();
                    if (img == null) return;
                    READY.put(h.key, img);
                    SwingUtilities.invokeLater(results::repaint);
                    return;
                } catch (Exception e) {
                    log.log(Level.INFO, "Schematic picture failed: " + h.key + " " + e);
                }
            }
        }

        // -------------------------------------------------- рядок

        private final class Row extends JPanel {
            private final Hit h;
            private final JButton add = LookUi.secondary(new JButton());
            private boolean busy;

            Row(Hit h) {
                super(new MigLayout("insets 8 0 8 0, gap 12 2, fillx, hidemode 3", "[" + TW + "!][0:0:,grow,fill][]", "[]"));
                this.h = h;
                setOpaque(false);
                add(new Thumb(h), "spany 4, aligny top, w " + TW + "!, h " + TH + "!");
                final JLabel name = new JLabel(h.item == null ? h.title : HubView.name(h.item));
                name.putClientProperty("html.disable", Boolean.TRUE); // назва чужа: без HTML
                name.setFont(Fonts.derive(name.getFont(), Font.BOLD, 13.5f));
                name.setForeground(pal.text);
                name.setToolTipText(h.title.length() > 45 ? LookUi.plainText(h.title) : null);
                if (h.item != null) com.gummer.launcher.look.Say.once(HubView.names(java.util.Collections.singletonList(h.item)), () -> name.setText(HubView.name(h.item)));
                add(name, "wmin 0");
                add(add, "spany 4, aligny center, h 32!, wrap");
                // на переклад іде лише те, що видно: ліміт перекладача один на всіх гравців
                String about = h.about.length() > 160 ? h.about.substring(0, 160).trim() + "..." : h.about;
                // чимало схематик з китайських сайтів: без перекладу такий опис лише заважає, він з'явиться, коли буде перекладений
                if (CHINESE.matcher(about).find() && DescTranslate.cached(about, h.title) == null) {
                    if (DescTranslate.wanted(about)) DescTranslate.request(about, h.title, s -> {
                    });
                    about = "";
                }
                if (!about.isEmpty()) {
                    JTextArea d = LookUi.body(about, true);
                    if (d.getCaret() instanceof javax.swing.text.DefaultCaret) {
                        ((javax.swing.text.DefaultCaret) d.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
                    }
                    d.setFont(d.getFont().deriveFont(12f));
                    d.setForeground(pal.text2);
                    add(DescPane.of(d, about, h.title, 170), "skip 1, wmin 0, wrap");
                }
                if (h.warn != null) {
                    JTextArea w = LookUi.body(h.warn, true);
                    w.setFont(w.getFont().deriveFont(12f));
                    w.setForeground(pal.warn);
                    add(w, "skip 1, wmin 0, wrap");
                }
                JPanel meta = new JPanel(new MigLayout("insets 0, gap 10", "[]", "[]"));
                meta.setOpaque(false);
                StringBuilder b = new StringBuilder();
                b.append(tr(h.item != null ? "community.schem.got" : "manage.schem.downloads", InstanceManageDialog.downloads(h.count)));
                if (!h.versions.isEmpty()) b.append(" · ").append(h.versions);
                if (!h.author.isEmpty()) b.append(" · ").append(h.author);
                JLabel m = new JLabel(b.toString());
                m.putClientProperty("html.disable", Boolean.TRUE);
                m.setFont(m.getFont().deriveFont(12f));
                m.setForeground(pal.text3);
                m.setToolTipText(h.author.isEmpty() ? null : tr("manage.schem.author", LookUi.plainText(h.author)));
                meta.add(m, "wmin 0");
                if (h.page != null || CommunityDock.present()) meta.add(link());
                add(meta, "skip 1, wmin 0");
                if (h.item != null) rowClick(this);
                state();
                add.addActionListener(e -> add());
            }

            private JLabel link() {
                JLabel l = new JLabel(tr("manage.browse.page"));
                l.setFont(l.getFont().deriveFont(12f));
                l.setForeground(pal.accent);
                l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                if (h.page != null) l.setToolTipText(h.page);
                l.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        page();
                    }
                });
                return l;
            }

            private void page() {
                if (h.item != null) CommunityDock.openPub(h.item.id, h.item.kind);
                else SwingHelper.openURL(h.page, Search.this);
            }

            /**
             * 23.12.2026 (гаммер: «Коли клацаєш на збірку, хочу аби її сторінка відкривалась в спільноті»): клік по рядку
             * зі «Спільноти» відкриває сторінку схематики, як «Сторінка». Кнопка, список версій і картинка роблять своє.
             */
            private void rowClick(Component c) {
                if (c instanceof AbstractButton || c.getMouseListeners().length > 0 && c != this && !(c instanceof JTextArea)) return;
                c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                c.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) page();
                    }
                });
                if (c instanceof Container) for (Component k : ((Container) c).getComponents()) rowClick(k);
            }

            private void state() {
                busy = false;
                boolean done = h.added && !h.several;
                Loading.keepWidth(add, tr(done ? "community.schem.added" : h.added ? "manage.schem.addMore" : "community.schem.go"));
                add.setEnabled(!done);
            }

            private void busy() {
                busy = true;
                add.setEnabled(false);
                Loading.keepWidth(add, tr("manage.browse.installing"));
            }

            private void add() {
                if (busy) return;
                Emoji.toggleable(add);
                if (Emoji.skipToggle(add)) return; // список файлів відкритий: повторний клік лише закриває його
                if (h.item != null) {
                    if (!CommunityDock.needLogin()) return;
                    busy();
                    final Hub.Item x = h.item;
                    put(x.format, h.key, h.title, f -> Hub.download(x, f, got -> {
                    }));
                    return;
                }
                busy();
                CommunityDock.background(() -> MineMev.files(h.post), files -> {
                    if (files.isEmpty()) {
                        state();
                        SwingHelper.showErrorDialog(SwingUtilities.getWindowAncestor(Search.this), tr("manage.schem.noFile"), h.title);
                    } else if (files.size() == 1) {
                        take(files.get(0), h.key, h.title);
                    } else {
                        choose(files);
                    }
                }, this::failed);
            }

            /** Кілька файлів у публікації: гравець обирає в меню під кнопкою. */
            private void choose(List<MineMev.Item> files) {
                h.several = true;
                state();
                JPopupMenu menu = new JPopupMenu();
                JMenuItem head = new JMenuItem(tr("manage.schem.choose"));
                head.setEnabled(false);
                menu.add(head);
                menu.addSeparator();
                for (final MineMev.Item f : files.subList(0, Math.min(20, files.size()))) {
                    String n = f.name.isEmpty() ? h.title : f.name;
                    JMenuItem i = new JMenuItem((n.length() > 50 ? n.substring(0, 50) + "..." : n) + "." + f.format + (f.versions.isEmpty() ? "" : "   " + f.versions));
                    i.putClientProperty("html.disable", Boolean.TRUE);
                    final String key = h.key + "~" + Integer.toHexString(f.url.hashCode()), title = n;
                    i.addActionListener(e -> {
                        busy();
                        take(f, key, title);
                    });
                    menu.add(i);
                }
                if (add.isShowing()) DockUi.showInside(menu, add, add.getWidth() - menu.getPreferredSize().width, add.getHeight() + 2);
            }

            private void take(MineMev.Item f, String key, String title) {
                put(f.format, key, title, to -> MineMev.download(f, to));
            }

            private void put(String format, String key, String title, Download from) {
                CommunityDock.background(() -> {
                    File f = new File(launcher.getTemporaryDir(), "schem-" + System.nanoTime() + "." + format);
                    f.getParentFile().mkdirs();
                    try {
                        from.to(f);
                        Schem s;
                        try {
                            s = Schem.read(f); // файл чужий: у збірку йде лише справжня схематика
                        } catch (IOException e) {
                            throw FriendTransfer.error("schem_bad");
                        }
                        try {
                            return new Object[]{SchemInstall.install(launcher, in, f, s, title, key), s.commands};
                        } catch (SchemInstall.NoMod e) {
                            throw FriendTransfer.error("schem_mod");
                        }
                    } finally {
                        f.delete();
                    }
                }, r -> {
                    SchemInstall.Done d = (SchemInstall.Done) r[0];
                    h.added = true;
                    state();
                    changed.run(d.added);
                    // що робити в грі: разом з модом, перший раз і коли є попередження; далі досить сповіщення
                    boolean commands = (Boolean) r[1];
                    if (d.added || commands || !d.absent.isEmpty() || !LauncherPrefs.getBoolean(HOW_SEEN, false)) {
                        LauncherPrefs.set(HOW_SEEN, true);
                        SchemUi.ready(SwingUtilities.getWindowAncestor(Search.this), title, commands, in, d);
                    } else {
                        InstanceManageDialog.notifySuccess(tr("community.schem.done", title, LaunchBar.titleOf(in)));
                    }
                }, this::failed);
            }

            private void failed(Throwable ex) {
                log.log(Level.WARNING, "Schematic failed: " + h.key, ex);
                state();
                boolean ours = ex instanceof com.gummer.launcher.account.ServerAccount.AccountException;
                SwingHelper.showErrorDialog(SwingUtilities.getWindowAncestor(Search.this),
                        h.item != null || ours ? CommunityDock.errorText(ex) : tr("manage.schem.failed"), h.title);
            }
        }

        private final class Thumb extends JComponent {
            private final Hit h;

            Thumb(Hit h) {
                this.h = h;
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                BufferedImage img = READY.get(h.key);
                DevicePixels.draw(g, HubView.Round.of(img, getWidth(), getHeight(), 12, DevicePixels.scale(g), FunIcon.Kind.BLUEPRINT), 0, 0, getWidth(), getHeight());
                g.dispose();
            }
        }
    }

    private interface Download {
        void to(File f) throws Exception;
    }
}
