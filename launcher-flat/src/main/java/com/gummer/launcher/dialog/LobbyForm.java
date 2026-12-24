/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.function.Supplier;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «гравець має могти збірку назвати і в ідеалі якусь фонову картинку влупити, а може і кілька скрінів,
 * опис - короче "сторінка лоббі" має бути мінімальна»): назва, опис, фон і скріни. Та сама форма у вікні «Створити лоббі»
 * ({@link WorldWho}) і на сторінці лоббі ({@link #edit}).
 */
final class LobbyForm extends JPanel {
    private final JTextField name = AccountUi.field(Emoji.field(""), null);
    private final JTextArea about = new JTextArea(1, 20) {
        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (getDocument().getLength() > 0) return;
            Graphics2D g = DockUi.smooth(g0); // FlatLaf малює підказку лише в однорядкових полях
            g.setColor(UIManager.getColor("TextField.placeholderForeground"));
            g.setFont(getFont());
            g.drawString(tr("community.lobby.aboutHint"), getInsets().left, getInsets().top + g.getFontMetrics().getAscent());
            g.dispose();
        }
    };
    private final ShotTile[] tiles = new ShotTile[Lobby.PICS];
    /** Що вже на сервері (null: сторінки ще немає). */
    private Lobby.World base;

    LobbyForm(int w, final Supplier<Window> window, final Window launcher, final Supplier<Instance> build, final java.util.function.Consumer<String> note) {
        super(new MigLayout("insets 0, wrap 1, fillx, gap 0 6", "[" + w + "!,fill]", ""));
        setOpaque(false);
        ((AbstractDocument) name.getDocument()).setDocumentFilter(new CommunityDock.Limit(Lobby.NAME));
        ((AbstractDocument) about.getDocument()).setDocumentFilter(new CommunityDock.Limit(Lobby.ABOUT));
        about.setLineWrap(true);
        about.setWrapStyleWord(true);
        about.setFont(name.getFont());
        about.setMargin(new Insets(6, 10, 6, 10));
        about.getAccessibleContext().setAccessibleName(tr("community.lobby.about"));
        about.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        about.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        ShotTile.Host host = new ShotTile.Host() {
            @Override
            public Window window() {
                return window.get();
            }

            @Override
            public Window launcher() {
                return launcher;
            }

            @Override
            public Instance build() {
                return build.get();
            }

            @Override
            public ShotTile[] tiles() {
                return tiles;
            }

            @Override
            public BufferedImage saved(int n, Component who) {
                return base == null ? null : HubView.Pics.get(base, n, true, who);
            }

            @Override
            public void note(String text) {
                note.accept(text);
            }
        };
        JPanel pics = new JPanel(new MigLayout("insets 0, gap 8 0, fill", "[" + w * 2 / 5 + "!,fill][grow,fill]", "[grow,fill]"));
        pics.setOpaque(false);
        JPanel small = new JPanel(new GridLayout(2, 0, 6, 6));
        small.setOpaque(false);
        for (int i = 0; i < tiles.length; i++) {
            tiles[i] = new ShotTile(host, i, i == 0 ? tr("community.lobby.cover") : "+");
            if (i == 0) pics.add(tiles[0]);
            else small.add(tiles[i]);
        }
        pics.add(small);
        add(label("community.lobby.nameLabel"));
        add(name, "h 34!");
        add(label("community.lobby.about"));
        boolean low = LookUi.work(null).height < 900; // 24.12.2026: і Full HD зі 125% (816 точок)
        add(new JScrollPane(about), "h " + (low ? 48 : 62) + "!");
        add(label("community.lobby.pics"));
        add(pics, "h " + (low ? 72 : w * 2 / 5 * 9 / 16) + "!");
    }

    private static JLabel label(String key) {
        return DockUi.plain(tr(key), 12.5f, true, LookTheme.palette().text2);
    }

    /** Порожня назва означає назву збірки: її видно сірим у полі. */
    void hint(String build) {
        name.putClientProperty("JTextField.placeholderText", build);
        name.repaint();
    }

    /** Сторінка, яку змінюємо (null: нова). Те, що гравець уже написав чи додав, залишається. */
    void fill(Lobby.World w) {
        boolean own = !name.getText().trim().equals(base == null ? "" : base.name) || !about.getText().trim().equals(base == null ? "" : base.about);
        base = w;
        if (!own) {
            name.setText(w == null ? "" : w.name);
            about.setText(w == null ? "" : w.about);
            about.setCaretPosition(0);
        }
        for (int i = 0; i < tiles.length; i++) {
            tiles[i].was = tiles[i].image == null && w != null && w.has(i);
            tiles[i].repaint();
        }
    }

    private boolean words() {
        return !name.getText().trim().equals(base == null ? "" : base.name) || !about.getText().trim().equals(base == null ? "" : base.about);
    }

    /** Чи є що записувати. */
    boolean touched() {
        if (words()) return true;
        for (int i = 0; i < tiles.length; i++) if (tiles[i].image != null || base != null && base.has(i) && !tiles[i].was) return true;
        return false;
    }

    /** Запис на сервер, не потік Swing. */
    interface Work {
        void to(String id) throws IOException;
    }

    /** Знімок форми: далі її можна закрити. */
    Work work() {
        final String n = name.getText().trim(), a = about.getText().trim();
        final boolean text = words();
        final BufferedImage[] add = new BufferedImage[tiles.length];
        final boolean[] drop = new boolean[tiles.length];
        for (int i = 0; i < tiles.length; i++) {
            add[i] = tiles[i].image;
            drop[i] = add[i] == null && !tiles[i].was && base != null && base.has(i);
        }
        return id -> {
            if (text) Lobby.text(id, n, a);
            for (int i = 0; i < add.length; i++) {
                if (add[i] != null) Lobby.shot(id, i, HubPublish.jpeg(add[i]));
                else if (drop[i]) Lobby.shotDelete(id, i);
            }
        };
    }

    /** «Оформити сторінку» вже наявного лоббі. */
    static void edit(Component parent, final Lobby.World w, final Runnable done) {
        if (DockUi.raise(tr("community.lobby.edit"))) return;
        final Window owner = SwingUtilities.getWindowAncestor(parent);
        final int width = 420;
        final JDialog d = DockUi.dialog(owner, tr("community.lobby.edit"), false);
        JPanel c = DockUi.column(width);
        c.add(DockUi.head(FunIcon.Kind.PENCIL, tr("community.lobby.edit"), tr("community.lobby.editSub"), width));
        final JTextArea note = note(width);
        final Runnable fit = () -> DockUi.refit(d);
        final Instance mine = buildOf(w);
        final LobbyForm form = new LobbyForm(width, () -> d, CommunityDock.mainWindow(), () -> mine, s -> say(note, s, width, fit));
        form.hint(w.build);
        form.fill(w);
        c.add(form);
        c.add(note, "hidemode 3");
        final JButton no = LookUi.secondary(new JButton(tr("button.cancel"))), ok = LookUi.primary(new JButton(tr("community.pub.save")));
        no.addActionListener(e -> d.dispose());
        ok.addActionListener(e -> {
            if (!form.touched()) {
                d.dispose();
                return;
            }
            final Work work = form.work();
            ok.setEnabled(false);
            CommunityDock.background(() -> {
                work.to(w.id);
                return null;
            }, r -> {
                d.dispose();
                done.run();
            }, ex -> {
                ok.setEnabled(true);
                say(note, CommunityDock.errorText(ex), width, fit);
            });
        });
        c.add(DockUi.buttons(no, ok));
        DockUi.show(d, c, owner);
    }

    /** Рядок помилки, схований, поки її немає. */
    static JTextArea note(int w) {
        JTextArea t = KidUi.text("", 12.5f, false);
        t.setForeground(LookTheme.palette().danger);
        t.setVisible(false);
        return t;
    }

    static void say(JTextArea note, String text, int w, Runnable fit) {
        note.setPreferredSize(null);
        note.setText(text == null ? "" : text);
        note.setVisible(text != null);
        if (text != null) DockUi.fixed(note, w);
        fit.run();
    }

    /** Моя збірка цього лоббі або null. */
    static Instance buildOf(Lobby.World w) {
        Launcher l = BuildShare.launcher;
        if (l != null) for (int i = 0; i < l.getInstances().size(); i++) if (Lobby.isOf(w, l.getInstances().get(i))) return l.getInstances().get(i);
        return null;
    }
}
