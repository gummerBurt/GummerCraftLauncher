/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.LauncherImport;
import com.gummer.launcher.swing.Mig;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Вікно «Імпорт з інших лаунчерів» (19.11.2026): список знайдених збірок Prism, MultiMC, CurseForge, ATLauncher,
 * Modrinth App, офіційного лаунчера і TLauncher з галочками, «Вибрати теку вручну» для нестандартних місць, галочка
 * «Копіювати світи». Логіка: {@link LauncherImport}. Однакове для трьох виглядів лаунчера.
 */
public final class ImportOtherDialog {

    private ImportOtherDialog() {
    }

    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(ImportOtherDialog.class.getName());
    /** 16.12.2026: прихований рядок, під який {@link #grow} лишає місце заздалегідь (клієнтська властивість rootPane). */
    private static final String RESERVE = "gummer.import.reserve";
    /** 16.12.2026: дія, що ставить мінімум висоти списку під його картки ({@link #grow} запускає її першою). */
    private static final String FIT = "gummer.import.fit";
    /** 16.12.2026: скільки висоти бракує вікну після розкладки ({@link #grow} доростає на стільки). */
    private static final String LACK = "gummer.import.lack";
    /** Найменша висота вікна, за якої видно і нижні кнопки. */
    private static final String LEAST = "gummer.import.least";
    /** 16.12.2026: «Перенести лише світ» ще не пораховано: невидима, але місце займає (hidemode 0), щоб вікно не стрибало. */
    private static final String ONLY_WAIT = "newline, skip 1, growx 0, h 28!, gaptop 6, hidemode 0";
    /** Світів немає: місця не займає. */
    private static final String ONLY_DONE = "newline, skip 1, growx 0, h 28!, gaptop 6, hidemode 3";

    /**
     * @param onImported назва останньої імпортованої збірки (вибрати її і перечитати список); null: була помилка, лише перечитати
     *
     * <p>22.11.2026 (власник тестував у брата з кількома лаунчерами: «лаунчер підвисав і вікно імпорта не відкривалось»):
     * раніше вікно відкривалось лише після пошуку і підрахунку розміру кожної збірки зі світами (обхід усіх файлів), а
     * помилка в цьому фоновому завданні губилась без логу, і вікно не відкривалось зовсім. Тепер вікно одразу, пошук у
     * ньому з написом «Шукаю...», розміри дописуються пізніше, помилки в лог.</p>
     */
    public static void show(Window owner, Launcher launcher, Consumer<String> onImported) {
        if (opening) return; // другий клік, поки шукає
        opening = true;
        try {
            open(owner, launcher, onImported);
        } finally {
            opening = false;
        }
    }

    private static boolean opening;

    /** Розміри знайдених збірок у фоні, підпис рядка оновлюється, коли розмір готовий. */
    private static void sizesLater(Launcher launcher, List<LauncherImport.Found> found, Map<LauncherImport.Found, JLabel> subs,
                                   Map<LauncherImport.Found, JButton> worldButtons, Runnable sized) {
        launcher.getExecutor().submit(() -> {
            long t0 = System.currentTimeMillis();
            int fresh = 0;
            for (LauncherImport.Found f : found) {
                if (f.problem != null) continue;
                // 16.12.2026: збірка з минулого відкриття не змінилась: розмір і світи без обходу файлів
                String stamp = LauncherImport.stamp(f);
                long[] known = LauncherImport.measured(f);
                // 16.12.2026: скільки світів у збірки; є хоч один: кнопка «Перенести лише світ (N)» у картці
                int worldsN = 0;
                try {
                    final int n = known != null ? (int) known[1] : com.gummer.launcher.manage.WorldImport.ofBuild(f).size();
                    worldsN = n;
                    // 16.12.2026 (гаммер: вікно «мерехтить десь пів секунди перш ніж відкриється»): місце під кнопку в
                    // картці є з самого початку (ONLY_WAIT), тож поява кнопки висоту не змінює і вікно не стрибає;
                    // світів немає: місце прибирається (список нижчає, вікно не змінюється)
                    SwingUtilities.invokeLater(() -> {
                        JButton w = worldButtons.get(f);
                        if (w == null) return;
                        Container card = w.getParent();
                        if (n > 0) {
                            w.setText(SharedLocale.tr("import.onlyWorld", n));
                            w.setVisible(true);
                        } else if (card != null && card.getLayout() instanceof MigLayout) {
                            ((MigLayout) card.getLayout()).setComponentConstraints(w, ONLY_DONE);
                        }
                        if (card != null) {
                            card.revalidate();
                            card.repaint();
                        }
                    });
                } catch (RuntimeException e) {
                    log.log(java.util.logging.Level.INFO, "Import: worlds of " + f.gameDir + " not counted", e);
                }
                try {
                    if (known != null) {
                        f.bytes = known[0];
                    } else {
                        f.bytes = LauncherImport.size(f, true);
                        LauncherImport.remember(f, stamp, f.bytes, worldsN);
                        fresh++;
                    }
                } catch (RuntimeException e) {
                    log.log(java.util.logging.Level.WARNING, "Import: size of " + f.gameDir + " failed", e);
                    continue;
                }
                SwingUtilities.invokeLater(() -> {
                    JLabel l = subs.get(f);
                    if (l != null) l.setText(subText(f));
                });
            }
            log.info("Import: sizes of " + found.size() + " builds (" + fresh + " measured, rest remembered) in " + (System.currentTimeMillis() - t0) + " ms");
            SwingUtilities.invokeLater(sized);
        });
    }

    /** Від скількох знайдених збірок з'являються пошук, фільтри і сортування. */
    static final int FIND_FROM = 4;
    /** Скільки знайдених за раз вибирається одразу: більше вибирає сам гравець (сотні збірок одним кліком: сотні ГБ). */
    static final int PRESELECT_UP_TO = 5;

    /** Пункт фільтра: key null означає «усі». */
    static final class Opt {
        final String key, label;

        Opt(String key, String label) {
            this.key = key;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Пункти фільтра з лічильниками, від частішого; вибране лишається вибраним. */
    static void refill(JComboBox<Opt> box, String all, Map<String, Integer> counts) {
        Opt was = (Opt) box.getSelectedItem();
        List<Map.Entry<String, Integer>> l = new ArrayList<Map.Entry<String, Integer>>(counts.entrySet());
        l.sort((a, b) -> b.getValue() != a.getValue().intValue() ? b.getValue() - a.getValue() : a.getKey().compareToIgnoreCase(b.getKey()));
        box.removeAllItems();
        box.addItem(new Opt(null, all));
        Opt keep = null;
        for (Map.Entry<String, Integer> e : l) {
            Opt o = new Opt(e.getKey(), e.getKey() + " (" + e.getValue() + ")");
            box.addItem(o);
            if (was != null && e.getKey().equals(was.key)) keep = o;
        }
        box.setSelectedIndex(0);
        if (keep != null) box.setSelectedItem(keep);
    }

    /** Усі слова пошуку є в назві, лаунчері, модлоадері чи версії. */
    static boolean matches(LauncherImport.Found f, String query) {
        String hay = (f.title + " " + f.source + " " + f.loaderTitle() + " " + f.mc).toLowerCase(Locale.ROOT);
        for (String w : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) if (!w.isEmpty() && !hay.contains(w)) return false;
        return true;
    }

    /** Порядок: 0 нещодавні, 1 назва, 2 новіші версії, 3 більші; збірки, які перенести не можна, завжди внизу. */
    static Comparator<LauncherImport.Found> order(int sort, Map<LauncherImport.Found, Long> played) {
        Comparator<LauncherImport.Found> byName = (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.title, b.title);
        Comparator<LauncherImport.Found> c;
        switch (sort) {
            case 1:
                c = byName;
                break;
            case 2:
                c = (a, b) -> {
                    if (a.mc == null || b.mc == null) return a.mc == null ? (b.mc == null ? 0 : 1) : -1;
                    return -com.gummer.launcher.manage.Worlds.compareGame(a.mc, b.mc);
                };
                c = c.thenComparing(byName);
                break;
            case 3:
                c = (a, b) -> Long.compare(b.bytes, a.bytes);
                c = c.thenComparing(byName);
                break;
            default:
                c = (a, b) -> Long.compare(played.getOrDefault(b, 0L), played.getOrDefault(a, 0L));
                c = c.thenComparing(byName);
        }
        Comparator<LauncherImport.Found> problemsLast = (a, b) -> Boolean.compare(a.problem != null, b.problem != null);
        return problemsLast.thenComparing(c);
    }

    private static String subText(LauncherImport.Found f) {
        return f.source + "  ·  " + (f.mc != null ? f.loaderTitle() + " " + f.mc : "?")
                + (f.bytes > 0 ? "  ·  " + com.gummer.launcher.util.Uninstall.human(f.bytes,
                SharedLocale.tr("settings.danger.gb"), SharedLocale.tr("settings.danger.mb")) : "")
                + (f.importedAs != null ? "  ·  " + SharedLocale.tr("import.already") : "");
    }

    /**
     * 28.11.2026 (власник: «переведи в подібний стиль як у грі з другом тепер і імпорт з інших лаунчерів - з
     * опитувальником»): заголовок з іконкою, смужка кроків (Шукаю, Вибираєш, Переношу), знайдені збірки картками з
     * галочкою (клік по всій картці), «Копіювати світи» рядком з іконкою, «Вибрати теку вручну» з іконкою теки. Замість
     * абзацу пояснення одне речення. Логіка пошуку і переносу ({@link LauncherImport}) та сама.
     */
    private static void open(Window owner, Launcher launcher, Consumer<String> onImported) {
        final JDialog d = new com.gummer.launcher.look.SizedDialog(owner, SharedLocale.tr("import.title"), Dialog.ModalityType.DOCUMENT_MODAL);
        final LookTheme.Palette pal = LookTheme.palette();
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.BOX, SharedLocale.tr("import.kid.title"), SharedLocale.tr("import.kid.sub")));
        final String[] steps = {SharedLocale.tr("import.kid.step1"), SharedLocale.tr("import.kid.step2"), SharedLocale.tr("import.kid.step3")};
        final JPanel stepHolder = new JPanel(new BorderLayout());
        stepHolder.setOpaque(false);
        stepHolder.add(new KidUi.Stepper(steps, 0));
        root.add(stepHolder, "gaptop 4");
        root.add(LookUi.title(SharedLocale.tr("import.kid.what"), 16f), "gaptop 2");

        final JPanel list = new JPanel(Mig.of("insets 2, wrap 1, gap 0 8, fillx", "[grow,fill]", ""));
        list.setOpaque(false);
        final Map<LauncherImport.Found, JCheckBox> boxes = new LinkedHashMap<LauncherImport.Found, JCheckBox>();
        final Map<LauncherImport.Found, JLabel> subs = new java.util.concurrent.ConcurrentHashMap<LauncherImport.Found, JLabel>();
        final Map<LauncherImport.Found, JButton> worldButtons = new java.util.concurrent.ConcurrentHashMap<LauncherImport.Found, JButton>();
        final JButton go = KidUi.iconButton(LookUi.primary(new JButton(SharedLocale.tr("import.kid.go"))), FunIcon.Kind.PLAY);
        go.putClientProperty("FlatLaf.styleClass", null);

        // 16.12.2026 (гаммер: «а якшо збірок буде десятки? сотні? десь має бути межа + має бути пошук, сортування по
        // лоадерах, версіях ... зробити міграцію на наш лаунчер якомога зручнішою»): з FIND_FROM збірок над списком пошук,
        // фільтри за модлоадером і лаунчером, сортування, «Вибрати всі показані» і лічильник; список не вищий за пів екрана
        final Map<LauncherImport.Found, JPanel> rows = new HashMap<LauncherImport.Found, JPanel>();
        final Map<LauncherImport.Found, Long> played = new HashMap<LauncherImport.Found, Long>();
        final List<LauncherImport.Found> shown = new ArrayList<LauncherImport.Found>();
        final JTextField search = com.gummer.launcher.look.SearchFocus.of(new JTextField());
        search.putClientProperty("JTextField.placeholderText", SharedLocale.tr("import.find.search"));
        search.putClientProperty("JTextField.showClearButton", true);
        final JComboBox<Opt> loaderBox = new JComboBox<Opt>(), sourceBox = new JComboBox<Opt>();
        final JComboBox<String> sortBox = new JComboBox<String>(new String[]{SharedLocale.tr("import.find.sortPlayed"),
                SharedLocale.tr("import.find.sortName"), SharedLocale.tr("import.find.sortVersion"), SharedLocale.tr("import.find.sortSize")});
        final JCheckBox allShown = new JCheckBox(SharedLocale.tr("import.find.all"));
        allShown.setOpaque(false);
        final JLabel count = new JLabel();
        count.setForeground(pal.text3);
        final JPanel tools = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow,fill][][][]", "[32!]4[]"));
        tools.setOpaque(false);
        tools.add(search, "wmin 0, h 32!");
        tools.add(loaderBox, "h 32!");
        tools.add(sourceBox, "h 32!");
        tools.add(sortBox, "h 32!, wrap");
        tools.add(allShown, "spanx 2");
        tools.add(count, "spanx 2, alignx right");
        tools.setVisible(false);
        final boolean[] quiet = {false};
        final JComponent[] worldsRow = {null};

        Runnable refreshGo = () -> {
            int n = 0, nShown = 0, validShown = 0;
            for (JCheckBox b : boxes.values()) if (b.isSelected()) n++;
            for (LauncherImport.Found f : shown) {
                if (f.problem != null) continue;
                validShown++;
                if (boxes.get(f).isSelected()) nShown++;
            }
            go.setEnabled(n > 0);
            go.setText(n > 1 ? SharedLocale.tr("import.kid.goN", n) : SharedLocale.tr("import.kid.go"));
            // 16.12.2026 (гаммер: «Так, ховай»): «Перенести світи» лише тоді, коли хоч в одній вибраній збірці світ є
            // (кнопка «Перенести лише світ» картки видна, тобто світи пораховано і їх більше нуля). Значення не змінюється:
            // поки світи не пораховано, перенос, як і раніше, бере їх
            boolean anyWorlds = false;
            for (Map.Entry<LauncherImport.Found, JCheckBox> en : boxes.entrySet()) {
                JButton wb = worldButtons.get(en.getKey());
                if (en.getValue().isSelected() && wb != null && wb.isVisible()) anyWorlds = true;
            }
            if (worldsRow[0] != null && worldsRow[0].isVisible() != anyWorlds) {
                worldsRow[0].setVisible(anyWorlds);
                root.revalidate();
                root.repaint();
                grow(d);
            }
            count.setText(SharedLocale.tr("import.find.count", shown.size(), boxes.size(), n));
            quiet[0] = true;
            allShown.setEnabled(validShown > 0);
            allShown.setSelected(validShown > 0 && nShown == validShown);
            quiet[0] = false;
        };
        Runnable relayout = () -> {
            Opt lo = (Opt) loaderBox.getSelectedItem(), so = (Opt) sourceBox.getSelectedItem();
            String q = search.getText();
            shown.clear();
            for (LauncherImport.Found f : boxes.keySet()) {
                if (lo != null && lo.key != null && !lo.key.equals(f.loaderTitle())) continue;
                if (so != null && so.key != null && !so.key.equals(f.source)) continue;
                if (!q.trim().isEmpty() && !matches(f, q)) continue;
                shown.add(f);
            }
            shown.sort(order(sortBox.getSelectedIndex(), played));
            list.removeAll();
            for (LauncherImport.Found f : shown) list.add(rows.get(f), "wmin 0");
            if (shown.isEmpty() && !boxes.isEmpty()) list.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, SharedLocale.tr("import.find.nothing")), "wmin 0");
            refreshGo.run();
            list.revalidate();
            list.repaint();
        };
        // 16.12.2026: список перебудовується, коли гравець на 150 мс перестав друкувати, а не на кожну літеру
        final javax.swing.Timer typing = new javax.swing.Timer(150, e -> relayout.run());
        typing.setRepeats(false);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                typing.restart();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                typing.restart();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                typing.restart();
            }
        });
        for (JComboBox<?> box : new JComboBox<?>[]{loaderBox, sourceBox, sortBox}) {
            box.addActionListener(e -> {
                if (!quiet[0]) relayout.run();
            });
        }
        allShown.addActionListener(e -> {
            if (quiet[0]) return;
            for (LauncherImport.Found f : shown) if (f.problem == null) boxes.get(f).setSelected(allShown.isSelected());
            refreshGo.run();
        });

        Consumer<List<LauncherImport.Found>> fill = found -> {
            boolean pre = found.size() <= PRESELECT_UP_TO;
            LauncherImport.markImported(found, launcher.getInstances().getInstances());
            for (LauncherImport.Found f : found) {
                if (boxes.containsKey(f) || containsSame(boxes, f)) continue;
                JCheckBox b = new JCheckBox((String) null);
                b.setOpaque(false);
                JLabel sub = new JLabel(subText(f));
                subs.put(f, sub);
                rows.put(f, buildRow(f, b, sub, refreshGo, worldButtons, w -> {
                    d.dispose();
                    WorldImportDialog.showWorldsOf(owner, launcher, w, name -> {
                        NewBuildQuiz.moved(launcher, name, 0, true);
                        onImported.accept(name);
                    });
                }));
                played.put(f, LauncherImport.playedOf(f));
                // .minecraft часто спільна на всі версії: лише якщо гравець сам вибере; знайдено багато чи вже переносили: теж сам
                if (f.problem == null) b.setSelected(pre && !f.dotMinecraft && f.importedAs == null);
                boxes.put(f, b);
            }
            Map<String, Integer> loaders = new LinkedHashMap<String, Integer>(), sources = new LinkedHashMap<String, Integer>();
            for (LauncherImport.Found f : boxes.keySet()) {
                loaders.merge(f.loaderTitle(), 1, Integer::sum);
                sources.merge(f.source, 1, Integer::sum);
            }
            quiet[0] = true;
            refill(loaderBox, SharedLocale.tr("import.find.allLoaders"), loaders);
            refill(sourceBox, SharedLocale.tr("import.find.allSources"), sources);
            quiet[0] = false;
            tools.setVisible(boxes.size() >= FIND_FROM);
            if (boxes.isEmpty()) {
                list.removeAll(); // напис «Шукаю...»
                list.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, SharedLocale.tr("import.kid.none")), "wmin 0");
                list.revalidate();
                list.repaint();
            } else {
                stepHolder.removeAll();
                stepHolder.add(new KidUi.Stepper(steps, 1));
                stepHolder.revalidate();
                stepHolder.repaint();
                relayout.run();
            }
            refreshGo.run();
            grow(d);
        };
        final Runnable sized = () -> {
            if (sortBox.getSelectedIndex() == 3) relayout.run();
        };
        JPanel searching = new JPanel(Mig.of("insets 6 0 6 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        searching.setOpaque(false);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        searching.add(bar, "h 8!");
        JLabel sl = com.gummer.launcher.look.Loading.autoDots(new JLabel(SharedLocale.tr("import.kid.searching"))); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
        sl.setForeground(pal.text2);
        searching.add(sl);
        list.add(searching, "wmin 0");
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        root.add(tools, "wmin 0, hidemode 3, gaptop 2");
        // межа списку: пів екрана (не менше 300 пікселів), далі прокрутка; решта вікна завжди видна
        int screenH = LookUi.workHeight(owner);
        final int listCap = Math.max(300, screenH / 2);
        root.add(scroll, "hmin 70, hmax " + listCap + ", growy, pushy, wmin 0"); // фільтр звузив список: кнопки лишаються внизу
        // 16.12.2026 (гаммер: «коли я тисну збірку, "перенести світи" наполовину закриває одну зі збірок»): MigLayout
        // віддавав висоту рядку «Перенести світи» за рахунок списку, бо список мав лише hmin 70. Тепер мінімум списку
        // це всі його картки (але не більше межі прокрутки): рядок світів не може його стиснути, росте вікно (grow)
        // 20.12.2026 (тікет #542: «інтерфейс з кнопкою "перенести" опиняється за межами екрана, коли вибираєш саму
        // збірку»): пів екрана під список на низькому екрані (ноутбук, масштаб 125-150%) не лишало місця решті вікна, і
        // рядок «Перенести світи» виштовхував кнопки за край. Тепер межа списку це те, що лишилось від екрана без
        // панелі задач після решти рядків, і менше за свій вміст вікно не стиснути.
        final int[] cap = {listCap};
        d.getRootPane().putClientProperty(FIT, (Runnable) () -> {
            MigLayout m = (MigLayout) root.getLayout();
            m.setComponentConstraints(scroll, "h 0!, wmin 0");
            root.invalidate();
            int others = root.getPreferredSize().height;
            JComponent wr = worldsRow[0];
            if (wr != null && !wr.isVisible()) others += wr.getPreferredSize().height + 12; // gap 10 у KidUi.column + gaptop 2
            int frame = root.getHeight() > 0 ? d.getHeight() - root.getHeight() : 40;
            cap[0] = Math.max(90, Math.min(listCap, workArea(d, owner).height - 40 - frame - others));
            Insets in = scroll.getInsets();
            int need = Math.max(70, Math.min(cap[0], list.getPreferredSize().height + in.top + in.bottom));
            m.setComponentConstraints(scroll, "hmin " + need + ", hmax " + listCap + ", growy, pushy, wmin 0");
            root.invalidate();
            d.getRootPane().putClientProperty(LEAST, frame + others + need);
        });
        // скільки пікселів бракує зараз: список нижчий за свої картки (до межі прокрутки) чи нижні кнопки не влазять.
        // Рахується з того, що вийшло після розкладки, бо getPreferredSize вікна (з обгорткою LookUi.decorate)
        // виходив на ~30 пікселів меншим за потрібне
        d.getRootPane().putClientProperty(LACK, (java.util.function.IntUnaryOperator) extra -> {
            Insets in = scroll.getInsets();
            int need = Math.min(cap[0], list.getPreferredSize().height + in.top + in.bottom);
            return Math.max(need + extra - scroll.getHeight(), root.getMinimumSize().height - root.getHeight());
        });

        final JCheckBox worlds = new JCheckBox((String) null, true);
        worldsRow[0] = KidUi.toggleRow(FunIcon.Kind.GRASS, SharedLocale.tr("import.kid.worlds"), SharedLocale.tr("import.kid.worldsSub"), null, worlds);
        worldsRow[0].setVisible(false); // з'явиться, коли у вибраній збірці знайдеться світ
        root.add(worldsRow[0], "gaptop 2, hidemode 3");
        d.getRootPane().putClientProperty(RESERVE, worldsRow[0]); // grow лишає під нього місце заздалегідь

        // 16.12.2026 (гаммер: «Бекапи світів в "імпорт збірки" взагалі не мають чого робити, а "перенести лише світ"
        // треба зробити як окрему повноцінну опцію під кожною збіркою»): загальні кнопки «Перенести лише світ...» і
        // «Бекапи світів...» прибрано; «Перенести лише світ (N)» тепер у картці кожної збірки зі світами (buildRow).
        // Світ з теки чи .zip: «Світи» збірки, «Перенести сюди»

        JButton pick = KidUi.iconButton(LookUi.secondary(new JButton(SharedLocale.tr("import.pick"))), FunIcon.Kind.FOLDER);
        pick.putClientProperty("FlatLaf.styleClass", null);
        pick.setToolTipText(SharedLocale.tr("import.kid.pickTip"));
        // 29.11.2026 (власник: «велика кнопка "Імпорт збірки" - там теж варто додати імпорт через .mrpack, це перше місце
        // куди пішов мій брат імпортувати збірку»): файл модпака Modrinth чи CurseForge, як «Імпортувати збірку Modrinth
        // або CurseForge» у меню списку (друг надіслав файл з «Передати збірку другу»)
        JButton packFile = KidUi.iconButton(LookUi.secondary(new JButton(SharedLocale.tr("import.packFile"))), FunIcon.Kind.BOX);
        packFile.putClientProperty("FlatLaf.styleClass", null);
        packFile.setToolTipText(SharedLocale.tr("import.packFileTip"));
        JButton cancel = LookUi.secondary(new JButton(SharedLocale.tr("button.cancel")));
        cancel.putClientProperty("FlatLaf.styleClass", null);
        JPanel buttons = new JPanel(Mig.of("insets 0, gap 8", "[][]push[][]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(pick, "h 34!");
        buttons.add(packFile, "h 34!");
        buttons.add(cancel, "h 34!");
        buttons.add(go, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");

        pick.addActionListener(e -> {
            File dir = new com.gummer.launcher.swing.NativeFileDialog(d).title(SharedLocale.tr("import.pickTitle")).openFolder();
            if (dir == null) return;
            d.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            launcher.getExecutor().submit(() -> {
                List<LauncherImport.Found> found;
                try {
                    found = LauncherImport.detect(dir);
                } catch (RuntimeException ex) {
                    log.log(java.util.logging.Level.WARNING, "Import: detect " + dir + " failed", ex);
                    found = new ArrayList<LauncherImport.Found>();
                }
                final List<LauncherImport.Found> got = found;
                log.info("Import: " + got.size() + " builds in the chosen folder " + dir);
                SwingUtilities.invokeLater(() -> {
                    List<LauncherImport.Found> found2 = got;
                    d.setCursor(Cursor.getDefaultCursor());
                    if (found2.isEmpty()) {
                        JOptionPane.showMessageDialog(d, SharedLocale.tr("import.notFound", dir.getAbsolutePath()),
                                SharedLocale.tr("import.title"), JOptionPane.INFORMATION_MESSAGE);
                        return;
                    }
                    fill.accept(found2);
                    for (LauncherImport.Found f : found2) {
                        JCheckBox b = boxes.get(f);
                        if (b != null && b.isEnabled() && found2.size() == 1) b.setSelected(true);
                    }
                    refreshGo.run();
                    sizesLater(launcher, found2, subs, worldButtons, sized);
                });
            });
        });
        packFile.addActionListener(e -> {
            File file = new com.gummer.launcher.swing.NativeFileDialog(d).title(SharedLocale.tr("mrpack.chooseTitle"))
                    .filter("Modrinth, CurseForge (.mrpack, .zip)", "mrpack", "zip").openFile();
            if (file == null) return;
            d.dispose();
            importPackFile(owner, launcher, file, onImported);
        });
        cancel.addActionListener(e -> d.dispose());
        go.addActionListener(e -> {
            final List<LauncherImport.Found> chosen = new ArrayList<LauncherImport.Found>();
            for (Map.Entry<LauncherImport.Found, JCheckBox> en : boxes.entrySet()) {
                if (en.getValue().isSelected() && en.getKey().problem == null) chosen.add(en.getKey());
            }
            if (chosen.isEmpty()) return;
            d.dispose();
            run(owner, launcher, chosen, worlds.isSelected(), onImported);
        });

        // пошук у фоні
        final java.util.concurrent.Future<List<LauncherImport.Found>> scan = launcher.getExecutor().submit(() -> {
            long t0 = System.currentTimeMillis();
            List<LauncherImport.Found> found;
            try {
                found = LauncherImport.scan();
            } catch (RuntimeException ex) {
                log.log(java.util.logging.Level.WARNING, "Import: scan failed", ex);
                found = new ArrayList<LauncherImport.Found>();
            }
            log.info("Import: " + found.size() + " builds found in " + (System.currentTimeMillis() - t0) + " ms");
            return found;
        });
        // 16.12.2026 (гаммер: вікно «мерехтить десь пів секунди перш ніж відкриється»): пошук зазвичай займає
        // мілісекунди, тож вікно чекає його до 400 мс і відкривається одразу зі списком і потрібного розміру, а не
        // з «Шукаю...» з подальшим ростом. Довший пошук (сотні збірок, повільний диск): як раніше, вікно росте потім
        List<LauncherImport.Found> early = null;
        // 23.12.2026: чекає вкладеним циклом подій, а не стоячи: вікно лаунчера тим часом живе (раніше завмирало до 400 мс)
        if (SwingUtilities.isEventDispatchThread() && !scan.isDone()) {
            final java.awt.SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            final Timer enough = new Timer(400, e -> loop.exit());
            enough.setRepeats(false);
            enough.start();
            launcher.getExecutor().submit(() -> {
                try {
                    scan.get();
                } catch (Exception ex) {
                    // нижче
                }
                SwingUtilities.invokeLater(loop::exit);
            });
            loop.enter();
            enough.stop();
        }
        try {
            early = scan.get(0, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException ex) {
            // ще шукає (або впав: тоді порожній список нижче)
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        if (early != null) {
            fill.accept(early);
            sizesLater(launcher, early, subs, worldButtons, sized);
        } else {
            launcher.getExecutor().submit(() -> {
                List<LauncherImport.Found> got;
                try {
                    got = scan.get();
                } catch (Exception ex) {
                    got = new ArrayList<LauncherImport.Found>();
                }
                final List<LauncherImport.Found> fin = got;
                SwingUtilities.invokeLater(() -> {
                    fill.accept(fin);
                    sizesLater(launcher, fin, subs, worldButtons, sized);
                });
            });
        }

        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.pack();
        d.setMinimumSize(new Dimension(720, 300));
        LookUi.center(d, owner);
        grow(d); // до показу: запас під «Перенести світи» і список під усі картки, без стрибка після відкриття
        LookUi.center(d, owner);
        d.setVisible(true);
    }

    /** Картка знайденої збірки: іконка, назва, «звідки · версія · розмір», галочка праворуч; клік по картці перемикає. */
    private static JPanel buildRow(final LauncherImport.Found f, final JCheckBox b, JLabel sub, Runnable changed,
                                   Map<LauncherImport.Found, JButton> worldButtons, Consumer<LauncherImport.Found> onlyWorlds) {
        LookTheme.Palette pal = LookTheme.palette();
        JPanel r = LookUi.card("insets 8 12 8 10, gap 12 0, fillx", "[][grow,fill][]", "[]0[]");
        r.add(FunIcon.label(f.problem == null ? FunIcon.Kind.BOX : FunIcon.Kind.CONFUSED, 32), "spany 2");
        JLabel t = LookUi.title(f.title, 14f);
        r.add(t, "wmin 0");
        r.add(b, "spany 2, wrap");
        sub.setForeground(pal.text3);
        sub.setFont(sub.getFont().deriveFont(12f));
        r.add(sub, "wmin 0");
        // 16.12.2026: уже переносили: не вибрана сама, але вибрати можна (щось пішло не так, хочеться ще раз: буде ще одна копія)
        if (f.importedAs != null) r.setToolTipText(SharedLocale.tr("import.alreadyTip", f.importedAs));
        if (f.problem != null) {
            b.setEnabled(false);
            t.setForeground(pal.text3);
            JTextArea why = LookUi.body(SharedLocale.tr("import.problem." + f.problem), true);
            why.setFont(why.getFont().deriveFont(12f));
            r.add(why, "newline, skip 1, spanx 2, wmin 0");
            return r;
        }
        // 16.12.2026: «Перенести лише світ (N)», з'являється, коли світи пораховано (sizesLater)
        JButton only = KidUi.iconButton(LookUi.secondary(new JButton(SharedLocale.tr("import.onlyWorld", 0))), FunIcon.Kind.GRASS);
        only.putClientProperty("FlatLaf.styleClass", null);
        only.setToolTipText(SharedLocale.tr("import.onlyWorldTip"));
        only.setVisible(false);
        only.addActionListener(e -> onlyWorlds.accept(f));
        only.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentShown(java.awt.event.ComponentEvent e) {
                changed.run(); // світи пораховано: чи показувати «Перенести світи»
            }
        });
        worldButtons.put(f, only);
        r.add(only, ONLY_WAIT);
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> changed.run());
        r.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                b.doClick();
            }
        });
        return r;
    }

    /**
     * 16.12.2026: вікно підганялось під напис «Шукаю...», і знайдені збірки потім жили в низькому списку з прокруткою
     * (видно одну картку). Тепер воно виростає під список (сам список до 300 пікселів), але не вище за екран.
     */
    static void grow(JDialog d) {
        if (!d.isDisplayable()) return;
        growTo(d);
        Object least = d.getRootPane().getClientProperty(LEAST);
        if (least instanceof Integer) d.setMinimumSize(new Dimension(720, Math.min((Integer) least, d.getHeight())));
    }

    /** Екран вікна без панелі задач. */
    private static Rectangle workArea(Window d, Window owner) {
        GraphicsConfiguration gc = d.getGraphicsConfiguration() != null ? d.getGraphicsConfiguration()
                : owner != null ? owner.getGraphicsConfiguration() : null;
        return LookUi.work(gc);
    }

    private static void growTo(JDialog d) {
        // 16.12.2026 (гаммер: «вікно імпорт ... відкривається вперше» з півтора збірками, «хочу, аби вікно було одразу
        // хоча б на дві збірки із запасом»): кнопка «Перенести лише світ» з'являється в картці пізніше, а
        // card.revalidate() зупиняється на JScrollPane (він validate root), тож розкладка вікна лишалась старою і
        // getPreferredSize давав висоту без цих кнопок. Скидаємо її явно.
        invalidateAll(d.getContentPane()); // LookUi.decorate обгортає root, тож скидаємо всі рівні, а не лише верхній
        Object fit = d.getRootPane().getClientProperty(FIT);
        if (fit instanceof Runnable) ((Runnable) fit).run();
        d.validate();
        Rectangle s = workArea(d, d.getOwner());
        if (d.getHeight() > s.height - 40) { // pack рахував список на пів екрана
            d.setSize(d.getWidth(), s.height - 40);
            d.setLocation(d.getX(), Math.max(s.y + 20, Math.min(d.getY(), s.y + 20)));
            d.validate();
        }
        // і місце під «Перенести світи» одразу: рядок з'являється, коли вибрано збірку зі світом, і раніше забирав
        // висоту в списку
        Object reserve = d.getRootPane().getClientProperty(RESERVE);
        int extra = reserve instanceof JComponent && !((JComponent) reserve).isVisible()
                ? ((JComponent) reserve).getPreferredSize().height + 12 : 0; // gap 10 у KidUi.column + gaptop 2
        Object lack = d.getRootPane().getClientProperty(LACK);
        if (lack instanceof java.util.function.IntUnaryOperator) {
            // за тим, що вийшло після розкладки: до трьох кроків (після росту перенос рядків може трохи змінитись)
            for (int i = 0; i < 3; i++) {
                int more = ((java.util.function.IntUnaryOperator) lack).applyAsInt(extra);
                if (more <= 0) return;
                if (!setHeight(d, s, Math.min(d.getHeight() + more, s.height - 40))) return;
                d.validate();
            }
            return;
        }
        Dimension p = d.getPreferredSize();
        setHeight(d, s, Math.min(p.height + extra, s.height - 40));
    }

    /** Висота вікна, лише більша за теперішню, не нижче краю екрана. false: не виросло. */
    private static boolean setHeight(JDialog d, Rectangle s, int h) {
        if (h <= d.getHeight()) return false;
        int y = Math.max(s.y + 20, Math.min(d.getY(), s.y + s.height - 20 - h));
        d.setBounds(d.getX(), y, d.getWidth(), h);
        return true;
    }

    private static void invalidateAll(Container c) {
        c.invalidate();
        for (Component k : c.getComponents()) if (k instanceof Container) invalidateAll((Container) k);
    }

    private static boolean containsSame(Map<LauncherImport.Found, JCheckBox> boxes, LauncherImport.Found f) {
        for (LauncherImport.Found o : boxes.keySet()) {
            if (o.gameDir != null && o.gameDir.equals(f.gameDir) && String.valueOf(o.mc).equals(String.valueOf(f.mc))
                    && o.loader.equals(f.loader)) return true;
        }
        return false;
    }

    /** Файл модпака (.mrpack Modrinth чи .zip CurseForge): той самий імпорт, що з меню списку збірок. */
    private static void importPackFile(Window owner, Launcher launcher, File file, Consumer<String> onImported) {
        FriendInvite.trusted(owner, launcher, file, f -> importTrusted(owner, launcher, f, onImported));
    }

    private static void importTrusted(Window owner, Launcher launcher, File file, Consumer<String> onImported) {
        final com.gummer.launcher.modrinth.MrpackPacks importer = new com.gummer.launcher.modrinth.MrpackPacks();
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(
                () -> importer.importFile(launcher, file));
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(owner, future, SharedLocale.tr("mrpack.progressTitle"), SharedLocale.tr("mrpack.progressText", file.getName()));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                if (name != null) launcher.getConfig().setLastInstance(name);
                NewBuildQuiz.moved(launcher, name, 0, false);
                onImported.accept(name);
            } catch (Exception ignored) {
                onImported.accept(null); // помилку вже показав addErrorDialogCallback
            }
        }, SwingExecutor.INSTANCE);
    }

    private static void run(Window owner, Launcher launcher, List<LauncherImport.Found> chosen, boolean worlds,
                            Consumer<String> onImported) {
        final LauncherImport importer = new LauncherImport();
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(() -> {
            String last = null;
            for (LauncherImport.Found f : chosen) last = importer.importOne(launcher, f, worlds);
            return last;
        });
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(owner, future, SharedLocale.tr("import.progressTitle"),
                SharedLocale.tr("import.progressText", chosen.size()));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                NewBuildQuiz.moved(launcher, name, chosen.size() - 1, false);
                if (name != null) onImported.accept(name);
            } catch (Exception ignored) {
                // помилку вже показав addErrorDialogCallback; збірки до помилки вже створено, тож список перечитати
                onImported.accept(null);
            }
        }, SwingExecutor.INSTANCE);
    }
}
