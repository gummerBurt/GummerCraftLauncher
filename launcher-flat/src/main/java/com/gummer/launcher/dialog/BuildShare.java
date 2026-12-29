/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import lombok.extern.java.Log;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026 (гаммер: «Додай можливість ділитись збіркою в чаті та в пп»). Кнопка біля поля вводу: вибрати свою
 * збірку, лаунчер збирає файл (як у запрошенні в гру), кладе на сервер на 7 днів і надсилає повідомлення з позначкою
 * {@code [gcpack:id]}. У повідомленні замість позначки картка: назва, версія, від кого, «Встановити» (скачати,
 * перевірити моди на віруси і невідомі файли, як у запрошенні, і додати збірку).
 */
@Log
final class BuildShare {
    /** Ставить {@link CommunityDock#install}. */
    static volatile Launcher launcher;

    private BuildShare() {
    }

    /** Тіло повідомлення: текст (з кольоровими емодзі) і картки збірок. */
    static JComponent body(String text, Font font, Color fg) {
        // 22.12.2026: не лише збірки: наліпки, публікації, скріни, теми і гравці (ShareCards)
        List<JComponent> ids = ShareCards.cards(text);
        String rest = ShareCards.words(text);
        JComponent t = null;
        if (!rest.isEmpty()) {
            if (Emoji.has(rest) || ChatLinks.has(rest)) {
                JTextPane v = Emoji.view(rest, font, fg);
                ChatLinks.decorate(v); // 21.12.2026: посилання клікабельні, чужі сайти через попередження
                t = Selections.clearable(v);
            } else {
                JTextArea a = new JTextArea(rest) {
                    @Override
                    protected void processMouseEvent(java.awt.event.MouseEvent e) {
                        if (!Selections.offText(this, e)) super.processMouseEvent(e); // подвійний клік поза літерами: відповідь
                    }

                    @Override
                    protected void processMouseMotionEvent(java.awt.event.MouseEvent e) {
                        if (!Selections.shake(this, e)) super.processMouseMotionEvent(e); // 22.12.2026: рука здригнулась на кліку, це не виділення
                    }
                };
                a.setEditable(false);
                a.setLineWrap(true);
                a.setWrapStyleWord(true);
                a.setOpaque(false);
                a.setBorder(null);
                a.setForeground(fg);
                a.setFont(font);
                t = Selections.clearable(a);
            }
        }
        if (ids.isEmpty()) return t != null ? t : new JLabel(" ");
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        if (t != null) {
            t.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(t);
        }
        for (JComponent c : ids) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(Box.createVerticalStrut(4));
            p.add(c);
        }
        return p;
    }

    /** 23.12.2026: при масштабі 125% рядок, що переноситься, буває на 2-5 px ширший за розрахунок, і остання літера зрізалась. */
    static void slack(JComponent body) {
        for (Component c : body instanceof JPanel ? body.getComponents() : new Component[]{body})
            if (c instanceof JTextArea) ((JTextArea) c).setBorder(new EmptyBorder(0, 0, 0, 7));
    }

    /** Тіло фіксованої ширини (бульбашка особистих): висота під перенос тексту на цю ширину одразу. */
    static JComponent sized(JComponent body, int w) {
        slack(body);
        int h = 0;
        Component[] parts = body instanceof JPanel ? ((JPanel) body).getComponents() : new Component[]{body};
        for (Component c : parts) {
            c.setSize(w, Short.MAX_VALUE);
            h += c.getPreferredSize().height;
        }
        body.setPreferredSize(new Dimension(w, h));
        // 24.12.2026 (скріншот LAYBRON): картка збірки не стискалась вужче за свій текст і кнопку, бульбашка вилазила за край
        body.setMinimumSize(new Dimension(0, h));
        return body;
    }

    /** Текст для сповіщень і рядків списку: позначка стає «📦 збірка». */
    static String plain(String text) {
        return ShareCards.plain(text);
    }

    /** Вужча картка має кнопку під текстом: поруч з нею назві збірки не лишалось місця. */
    static final int NARROW = 340;

    /** Картка збірки з повідомлення. Дані вантажаться у фоні. */
    static JComponent card(final String id) {
        final LookTheme.Palette pal = LookTheme.palette();
        final JButton install = LookUi.primary(new JButton(tr("share.install")));
        final JPanel c = new JPanel(new BorderLayout(8, 6)) {
            private boolean narrow;

            @Override
            public void setBounds(int x, int y, int w, int h) {
                if (w > 0 && narrow != w < com.formdev.flatlaf.util.UIScale.scale(NARROW)) {
                    narrow = !narrow;
                    add(install, narrow ? BorderLayout.SOUTH : BorderLayout.EAST);
                }
                super.setBounds(x, y, w, h);
            }

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, Math.max(64, getPreferredSize().height));
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 12, pal.surface2, pal.line);
                g.dispose();
            }
        };
        c.setOpaque(false);
        c.setBorder(new EmptyBorder(8, 10, 8, 10));
        c.add(new JLabel(new FunIcon(FunIcon.Kind.BOX, 28)), BorderLayout.WEST);
        final JLabel title = new JLabel(tr("share.loading"));
        title.setFont(Fonts.derive(title.getFont(), Font.BOLD, 13f));
        title.setForeground(pal.text);
        final JLabel sub = new JLabel(" ");
        sub.setFont(sub.getFont().deriveFont(11.5f));
        sub.setForeground(pal.text3);
        JPanel col = new JPanel(new GridLayout(2, 1, 0, 1));
        col.setOpaque(false);
        col.add(title);
        col.add(sub);
        c.add(col, BorderLayout.CENTER);
        install.setEnabled(false);
        c.add(install, BorderLayout.EAST);
        final boolean[] have = {false};
        CommunityDock.background(() -> {
            Community.Share s = Community.shareInfo(id);
            // 23.12.2026: збірка вже є (моя власна чи встановлена з цієї картки): «Грати», а не «Встановити»
            if (s.ready && launcher != null) have[0] = FriendInvite.installedFor(launcher, s.toInvite()) != null;
            return s;
        }, s -> {
            title.setText(s.pack);
            title.setToolTipText(s.pack);
            String what = (s.loader.isEmpty() ? "Minecraft" : cap(s.loader)) + (s.mc.isEmpty() ? "" : " " + s.mc);
            sub.setText(s.ready ? tr("share.sub", what, s.from, FriendInvite.mb(s.size)) : tr("share.notReady", s.from));
            sub.setToolTipText(sub.getText());
            install.setEnabled(s.ready);
            install.addActionListener(e -> {
                if (!CommunityDock.needLogin()) return;
                Launcher l = launcher;
                if (l == null) return;
                Window w = SwingUtilities.getWindowAncestor(c);
                Instance mine = FriendInvite.installedFor(l, s.toInvite());
                if (mine != null) {
                    if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(w)) return;
                    Consumer<Instance> play = com.gummer.launcher.ui.UiHooks.launchInstance;
                    if (play != null) play.accept(mine);
                    return;
                }
                FriendInvite.installShare(w, l, s.toInvite(), null, in -> {
                    if (in != null) install.setText(tr("community.hub.play"));
                });
            });
            if (have[0]) install.setText(tr("community.hub.play"));
        }, ex -> {
            title.setText(tr("share.gone"));
            sub.setText(tr("share.goneSub"));
        });
        return c;
    }

    static String cap(String s) {
        switch (s.toLowerCase(java.util.Locale.ROOT)) {
            case "neoforge":
                return "NeoForge";
            case "fabric":
                return "Fabric";
            case "forge":
                return "Forge";
            case "quilt":
                return "Quilt";
            default:
                return s;
        }
    }

    /**
     * «Поділитись» у меню скріпки біля поля вводу: своя збірка файлом (модпаки GummerCraft не можна, як і в «Поділитися збіркою»
     * налаштувань), з 27.12.2026 ще мод, ресурспак, шейдер, мапа, скін, схематика і, в особистих, світ. {@code send} отримує
     * позначку чи посилання; {@code friend}: з ким розмова, null: загальний чат або паті.
     */
    static void items(JPopupMenu menu, final JComponent b, final Consumer<String> send, String friend) {
        final Launcher l = launcher;
        if (l == null) return;
        JLabel head = DockUi.plain(tr("share.pick"), 12.5f, true, LookTheme.palette().text3);
        head.setBorder(new EmptyBorder(6, 14, 6, 14));
        menu.add(head);
        // 29.12.2026 (гаммер: «не випадаючий список (уяви якщо в когось їх буде сотня)»): вікно з пошуком, як для мода
        DockUi.item(menu, FunIcon.Kind.BOX, tr("send.kind.build"), () -> SendThing.build(SwingUtilities.getWindowAncestor(b), l, send));
        SendThing.items(menu, b, send, friend);
    }
}
