/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.util.GameScreen;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.function.Supplier;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав з брейншторму: «Кнопка ЗАПУСК завжди на екрані»): розгорнута панель спільноти накриває кнопку
 * «ЗАПУСК» головного вікна, тож внизу панелі стоїть вузька смужка з тією самою збіркою і тією самою кнопкою. Поки йде гра,
 * на ній «У грі» та «Повернутись». Одна на всі три вигляди: вікно лише каже, де його список і кнопка ({@link #target}).
 */
final class LaunchBar extends JPanel {

    static final int H = 54;
    private static final int ICON = 32;

    /** Список збірок і кнопка «ЗАПУСК» вікна. */
    private static final class Target {
        private final JFrame frame;
        private final JTable table;
        private final InstanceTableModel model;
        private final JButton launch;
        private final Supplier<Instance> selected;

        Target(JFrame frame, JTable table, InstanceTableModel model, JButton launch, Supplier<Instance> selected) {
            this.frame = frame;
            this.table = table;
            this.model = model;
            this.launch = launch;
            this.selected = selected;
        }

        Icon icon() {
            int row = table.getSelectedRow();
            Object i = row >= 0 && row < model.getRowCount() ? model.getValueAt(row, 0) : null;
            return i instanceof Icon ? (Icon) i : null;
        }
    }

    private static Target target;
    private static LaunchBar shown;

    static {
        RunningGame.addListener(() -> SwingUtilities.invokeLater(LaunchBar::changed));
    }

    /** Кличе кожне головне вікно, коли його список і кнопка готові. */
    static void target(JFrame frame, JTable table, InstanceTableModel model, JButton launch, Supplier<Instance> selected) {
        target = new Target(frame, table, model, launch, selected);
        QuickFind.bind(frame); // Ctrl+K: спільне місце трьох виглядів
        BottomBar.install(frame); // 29.12.2026: «Нова збірка», завантаження, «Друзі та чат»
        DropFile.install(frame, table); // 29.12.2026: файл можна кинути будь-куди
        FindBar.install(frame); // після смуги: де заголовок системний, поле пошуку стоїть у ній
        com.gummer.launcher.ui.UiHooks.openDownloads = DownloadsPage::open;
        com.gummer.launcher.ui.UiHooks.downloaded = Fetch::ready;
        SessionShots.install();
        table.getSelectionModel().addListSelectionListener(e -> later());
        model.addTableModelListener(e -> later());
        launch.addPropertyChangeListener("enabled", e -> later());
        later();
    }

    private static boolean queued;

    /** Після всього, що вікно зробить з новим вибором; кілька змін поспіль дають одне оновлення. */
    private static void later() {
        if (queued) return;
        queued = true;
        SwingUtilities.invokeLater(() -> {
            queued = false;
            changed();
        });
    }

    private static void changed() {
        if (shown != null) shown.refresh();
    }

    private final JFrame frame;
    private final JLabel icon = new JLabel();
    private final JLabel title = DockUi.plain("", 13f, true, LookTheme.palette().text);
    private final JLabel sub = DockUi.plain("", 11.5f, false, LookTheme.palette().text2);
    private final JButton go = LookUi.primary(new JButton(" "));
    private Icon iconOf;
    /** Останні іконки збірок за назвою теки. */
    private final java.util.Map<String, Icon> known = new java.util.HashMap<String, Icon>();
    private RunningGame game;

    LaunchBar(JFrame frame) {
        super(null);
        this.frame = frame;
        shown = this;
        setOpaque(false);
        setBorder(new EmptyBorder(0, 14, 0, 10));
        go.setFont(Fonts.derive(go.getFont(), Font.BOLD, 13f));
        go.setMargin(new Insets(4, 14, 4, 14));
        go.addActionListener(e -> press());
        add(icon);
        add(title);
        add(sub);
        add(go);
        setVisible(false);
        refresh();
    }

    private void press() {
        if (game != null) {
            back(game);
            return;
        }
        Target t = target;
        if (t != null && t.frame == frame && t.launch.isEnabled()) t.launch.doClick(0);
    }

    /** Вікно гри на передній план (згорнуте розгортається). */
    static void back(RunningGame g) {
        if (!GameScreen.supported()) return;
        com.sun.jna.platform.win32.WinDef.HWND w = GameScreen.windowOf(g.pid);
        if (w != null) GameScreen.bring(w);
    }

    void refresh() {
        List<RunningGame> games = RunningGame.list();
        game = games.isEmpty() ? null : games.get(games.size() - 1);
        Target t = target != null && target.frame == frame ? target : null;
        Instance sel = t == null ? null : t.selected.get(), in = game != null ? game.instance : sel;
        boolean on = game != null || in != null && !InstanceTableModel.isBrowser(in);
        if (on) {
            title.setText(game != null ? game.title : t.model.isNamedHere(in) ? t.model.pickerTitleOf(in) : t.model.titleOf(in));
            boolean install = game == null && !InstanceTableModel.isAddRow(in)
                    && (t.model.isFreshInstall(in) || !(in.isLocal() && (in.isInstalled() || InstanceCopies.awaitsFirstLaunch(in))));
            sub.setText(tr(game != null ? "launchBar.playing" : install ? "launchBar.toInstall" : "launchBar.ready"));
            sub.setForeground(game != null ? AccountUi.ONLINE : LookTheme.palette().text2);
            go.setText(tr(game != null ? "launchBar.back" : install ? "ui2.install" : "launchBar.launch"));
            go.setVisible(game == null || GameScreen.supported());
            go.setEnabled(game != null || t.launch.isEnabled());
            Icon i = t == null || in != sel ? null : t.icon();
            // 23.12.2026: пошук збірок сховав обрану зі списку, а внизу вона та сама: і значок лишається
            if (in == sel) {
                if (i != null) known.put(in.getName(), i);
                else i = known.get(in.getName());
            }
            if (i != iconOf || icon.getIcon() == null) {
                iconOf = i;
                icon.setIcon(i == null ? new FunIcon(FunIcon.Kind.PLAY, 26) : sized(i, ICON));
            }
        }
        if (isVisible() != on) setVisible(on);
        revalidate();
        repaint();
    }

    /** Іконка збірки потрібного розміру (і зі значком), чітка на будь-якому масштабі екрана. */
    static Icon sized(Icon i, int size) {
        return com.skcraft.launcher.swing.CrispIcon.sized(i, size, size);
    }

    /** Встановлена збірка в списку головного вікна під цією точкою, або null. */
    static Instance at(Component c, Point p) {
        if (target == null || p == null || !target.table.isShowing()) return null;
        Point t = SwingUtilities.convertPoint(c, p, target.table);
        if (!target.table.getVisibleRect().contains(t)) return null;
        int row = target.table.rowAtPoint(t);
        Instance in = row < 0 ? null : target.model.getInstanceAt(row);
        return in == null || !in.isLocal() || !in.isInstalled() || InstanceTableModel.isBrowser(in) ? null : in;
    }

    /** Збірка, обрана в головному вікні, або null. */
    static Instance selected() {
        return target == null ? null : target.selected.get();
    }

    /** Назва збірки, як у списку головного вікна (для пошуку Ctrl + K). */
    static String titleOf(Instance in) {
        Target t = target;
        String usual = in.getTitle() == null ? in.getName() : in.getTitle();
        if (t == null || t.model.isNamedHere(in)) return usual;
        String s = t.model.titleOf(in);
        return s == null || s.isEmpty() || s.equals(usual) ? usual : s + " · " + usual;
    }

    /** Іконка збірки зі списку головного вікна (для пошуку Ctrl + K) або null. */
    static Icon kindIcon(String kind, String loader) {
        Target t = target;
        return t == null ? null : t.model.kindIcon(kind, loader);
    }

    static Icon iconOf(Instance in) {
        Target t = target;
        if (t == null || in == null) return null;
        int row = t.model.rowOf(in.getName());
        Object i = row >= 0 && row < t.model.getRowCount() ? t.model.getValueAt(row, 0) : null;
        return i instanceof Icon ? (Icon) i : t.model.iconOf(in); // 23.12.2026: з пошуком у списку решти збірок у рядках немає, і в акаунті та на «Головній» були коробки
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, H);
    }

    @Override
    public void doLayout() {
        Insets in = getInsets();
        int h = getHeight(), right = getWidth() - in.right, x = in.left;
        icon.setBounds(x, (h - ICON) / 2, ICON, ICON);
        x += ICON + 10;
        if (go.isVisible()) {
            int w = go.getPreferredSize().width;
            go.setBounds(right - w, (h - 34) / 2, w, 34);
            right -= w + 10;
        }
        int th = title.getPreferredSize().height, sh = sub.getPreferredSize().height, y = (h - th - sh) / 2;
        title.setBounds(x, y, Math.max(20, right - x), th);
        sub.setBounds(x, y + th, Math.max(20, right - x), sh);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        LookTheme.Palette p = LookTheme.palette();
        g.setColor(DockView.lightGlass() ? DockUi.alpha(Color.WHITE, 12) : p.glass() ? DockUi.alpha(p.bg, 226) : p.surface2);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(p.glass() ? DockUi.alpha(Color.WHITE, 26) : p.line);
        g.fillRect(0, 0, getWidth(), 1);
        g.dispose();
    }
}
