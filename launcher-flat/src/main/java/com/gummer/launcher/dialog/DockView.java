/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** 20.12.2026: розділ бокової панелі спільноти (стрічка, паті, публікації). Живе в {@link CommunityDock}. */
abstract class DockView extends JPanel {

    DockView() {
        super(new BorderLayout());
        setOpaque(false);
    }

    /** Розділ на екрані: відкрито панель або перемкнуто на нього. */
    abstract void opened();

    /** Розділ більше не на екрані. */
    abstract void closed();

    /** Змінився стан друзів, онлайн чи голови скінів (лише поки розділ на екрані). */
    abstract void refresh();

    /** Панель стала іншої ширини. */
    void rewidth() {
    }

    /**
     * 23.12.2026 (гаммер: «де можна, має бути холодний прогрів»): прочитати наперед те, що розділ покаже, поки він не на
     * екрані. Кличеться раз після старту лаунчера, по одному розділу.
     */
    void prewarm() {
    }

    // ------------------------------------------------------------------ заголовок одним рядком (21.12.2026)

    /** Розділ малює свій вміст на рівному тлі, а пошук і головна кнопка в нього в рядку заголовка панелі. */
    boolean compactHead() {
        return false;
    }

    /** Поле пошуку, яке відкриває лупа в заголовку (null: пошуку немає). */
    JTextField headSearch() {
        return null;
    }

    /** Лупа в заголовку; false: пошук відкриває своя кнопка розділу через {@link #openFind}. */
    boolean findIcon() {
        return true;
    }

    /** Показати поле пошуку в заголовку. */
    Runnable openFind = () -> {
    };

    /** Чи є що шукати зараз (у скрінів і «Моїх» пошуку немає). */
    boolean searchOn() {
        return true;
    }

    /** Одна зелена кнопка розділу (null: немає). */
    HeadButton headAction() {
        return null;
    }

    /** Відкрито сторінку на всю панель: у заголовку «Назад». */
    boolean canBack() {
        return false;
    }

    void goBack() {
    }

    /** Список видно (сам чи поруч зі сторінкою): пошук і головна кнопка в заголовку мають що робити. */
    boolean listShown() {
        return !canBack();
    }

    /** Заголовок має показати інше (відкрили сторінку, змінилась вкладка). */
    Runnable headChanged = () -> {
    };

    /** Головна кнопка в заголовку: повний напис, а коли місця немає, лише значок. */
    static final class HeadButton extends JButton {
        private String full = "";
        private Icon icon;
        private boolean on = true;
        private int mode;
        /** Значок з текстом, лише текст, лише значок: що влазить. */
        static final int BOTH = 0, TEXT = 1, ICON = 2;

        HeadButton(Runnable run) {
            LookUi.primary(this);
            setMargin(new Insets(2, 8, 2, 8)); // напис влазить і у вузьку панель
            addActionListener(e -> run.run());
        }

        void set(FunIcon.Kind icon, String text) {
            full = text;
            KidUi.iconButton(this, icon);
            this.icon = getIcon();
            setToolTipText(text);
            getAccessibleContext().setAccessibleName(text);
            dress();
        }

        /** Чи показувати взагалі (новини пише не кожен). */
        void on(boolean v) {
            if (on == v) return;
            on = v;
            // 23.12.2026: розділ відкрили знову, шапку вже розкладено без кнопки («Мої події» зникали, доки не перемкнеш вкладку)
            java.awt.Container head = getParent();
            if (head instanceof JComponent) {
                ((JComponent) head).revalidate();
                head.repaint();
            }
        }

        boolean on() {
            return on;
        }

        void mode(int m) {
            if (m == mode) return;
            mode = m;
            dress();
        }

        private void dress() {
            setText(mode == ICON ? null : full);
            setIcon(mode == TEXT ? null : icon);
        }

        int wide(int m) {
            if (m == ICON) return 38;
            return DockTabs.wide(getFontMetrics(Fonts.derive(getFont(), Font.BOLD)), full) + (m == TEXT ? 34 : 60);
        }
    }

    /** Рівне темне тло під списком і текстом: на склі дрібний текст важко читати. */
    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        if (compactHead()) paintSheet(this, g0);
    }

    /** Рівне тло в межах полів {@code c}. У світлій темі Liquid Glass його немає: під розділом саме скло (22.12.2026). */
    static void paintSheet(JComponent c, Graphics g0) {
        if (lightGlass()) return;
        Graphics2D g = DockUi.smooth(g0);
        Insets in = c.getInsets();
        com.gummer.launcher.look.LookTheme.Palette p = com.gummer.launcher.look.LookTheme.palette();
        // 23.12.2026: готовою картинкою зі склом або прямими заливками, а не маскою згладжування на всю панель: до
        // третини кожного кадру прокрутки
        Color fill = p.glass() ? DockUi.alpha(p.bg, 226) : p.bg;
        if (!p.glass() || !CommunityDock.sheet(c, g, fill)) {
            g.translate(in.left, in.top);
            com.gummer.launcher.look.RoundBg.paint(g, c.getWidth() - in.left - in.right, c.getHeight() - in.top - in.bottom, 18, fill, null, 0);
        }
        g.dispose();
    }

    /** Під панеллю світле скло (поверх гри і в легкому режимі скла немає, там тло потрібне). */
    static boolean lightGlass() {
        return com.gummer.launcher.look.LookTheme.palette().glass() && !com.gummer.launcher.look.LookTheme.dark() && !com.gummer.launcher.look.LookTheme.LITE && !GameOverlay.showing();
    }

    /** Поля рівного тла: по краях видно скло. */
    static javax.swing.border.Border sheet() {
        return new EmptyBorder(0, 8, 8, 8);
    }

    final Window window() {
        return SwingUtilities.getWindowAncestor(this);
    }

    /** Прокрутка списку, як у чаті: без тла (з 20.12.2026 без місця під язичком, його над панеллю немає). */
    static JScrollPane scroll(JComponent list) {
        return SmoothWheel.attach(still(list));
    }

    /** Те саме для довгих сторінок ({@link SmoothWheel#quick}). */
    static JScrollPane quickScroll(JComponent list) {
        return SmoothWheel.quick(still(list));
    }

    private static JScrollPane still(JComponent list) {
        JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setBorder(new EmptyBorder(0, 0, 0, 0));
        sp.getVerticalScrollBar().setUnitIncrement(24);
        ChatScroll.wideBar(sp.getVerticalScrollBar());
        return sp;
    }

    /** Порожньо: картинка, текст і одна велика кнопка (або без неї). */
    static JPanel empty(FunIcon.Kind icon, String text, JButton action) {
        JPanel p = DockUi.empty(icon, text);
        if (action != null) p.add(action, "h 36!");
        return p;
    }

    /** Висота картки {@code card}, коли текст {@code t} у ній завширшки {@code w} (перенос рядків знає лише ширину поля). */
    static int wrapped(JComponent card, JComponent t, int w) {
        w = Math.max(40, w);
        if (t.getWidth() != w) {
            t.setSize(w, Short.MAX_VALUE);
            card.invalidate();
        }
        return card.getPreferredSize().height;
    }

    static JButton primary(FunIcon.Kind icon, String text, Runnable run) {
        JButton b = LookUi.primary(new JButton(text));
        if (icon != null) KidUi.iconButton(b, icon);
        b.addActionListener(e -> run.run());
        return b;
    }

    static JButton secondary(FunIcon.Kind icon, String text, Runnable run) {
        JButton b = LookUi.secondary(new JButton(text));
        if (icon != null) KidUi.iconButton(b, icon);
        b.addActionListener(e -> run.run());
        return b;
    }

    /** Розділ вимагає акаунта, а входу немає. */
    static JPanel login(FunIcon.Kind icon, String text) {
        return empty(icon, text, primary(FunIcon.Kind.UNLOCK, com.skcraft.launcher.util.SharedLocale.tr("community.login"), () -> {
            Runnable r = com.gummer.launcher.ui.UiHooks.openAccount;
            if (r != null) r.run();
        }));
    }
}
