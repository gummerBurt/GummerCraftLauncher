/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.ModPanel;
import com.gummer.launcher.account.SkinCatalog;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.swing.NativeFileDialog;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.Callable;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 28.12.2026 (гаммер: «Нам в меню модератора потрібна окрема функція, вкладка - змінити скін гравцю, або видалити скін
 * гравцю. Бо вже тут по серверу гітлер бігає»): вкладка «Скін» сторінки модератора. Скін гравця на GummerCraft і на
 * StalDayZ поруч; кожен можна видалити, замінити файлом чи скіном з каталогу і повернути, як було.
 * Права і заборону скіна перевіряє сервер ({@code launcherModSkin.php}).
 */
final class ModSkinTab extends JPanel {

    private static final int FW = 210, FH = 240;

    private final Window owner;
    private final JTextField who = AccountUi.field(new JTextField(), tr("community.modpage.nick"));
    private final NickHints hints = new NickHints(who, com.gummer.launcher.account.Community::search, n -> {
        if (!n.isEmpty()) show(n);
    });
    private final JCheckBox ban = new JCheckBox(tr("community.modskin.ban"), true);
    private final JTextArea status = KidUi.text(tr("community.modskin.hint"), 12.5f, true);
    private final Side[] sides = {new Side("gc", "GummerCraft"), new Side("dz", "StalDayZ")};
    private String nick = "";
    private int seq;

    ModSkinTab(Window owner) {
        super(new BorderLayout(0, 10));
        this.owner = owner;
        setOpaque(false);
        setBorder(new EmptyBorder(12, 12, 12, 12));
        JButton go = LookUi.primary(new JButton(tr("community.modpage.find")));
        go.addActionListener(e -> hints.go());
        JPanel top = new JPanel(Mig.of("insets 0, gap 8 6, fillx, wrap 3", "[220!][][grow,fill]", ""));
        top.setOpaque(false);
        top.add(who, "growx, h 34!");
        top.add(go, "h 34!");
        top.add(status, "wmin 0, gapleft 8");
        ban.setOpaque(false);
        ban.setToolTipText(tr("community.modskin.banTip"));
        top.add(ban, "span 3");
        add(top, BorderLayout.NORTH);
        JPanel c = new HorizonModsDialog.TrackWidth(Mig.of("insets 0, gap 12 0, fillx", "[0:50%:,grow,fill][0:50%:,grow,fill]", ""));
        c.setOpaque(false);
        for (Side s : sides) c.add(s, "growy, wmin 0");
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        add(sp, BorderLayout.CENTER);
        for (Side s : sides) s.refresh();
    }

    /** Гравець {@code n}: скіни з обох серверів. */
    void show(String n) {
        nick = n;
        hints.set(n);
        for (Side s : sides) s.clear();
        run(() -> ModPanel.skins(n), null, tr("community.modpage.loading"));
    }

    /** Запит у фоні; {@code done}: що сказати після успіху, null: звичайна підказка. */
    private void run(final Callable<ModPanel.Skins> ask, final String done, String wait) {
        final int my = ++seq;
        status.setText(wait);
        for (Side s : sides) s.busy(true);
        CommunityDock.background(() -> {
            ModPanel.Skins r = ask.call();
            for (ModPanel.Skin x : r.skins) if (!x.tex.isEmpty()) SkinCatalog.png(x.tex); // картинки сюди ж, у фон
            return r;
        }, r -> {
            if (my != seq) return;
            nick = r.nick;
            for (Side s : sides) {
                s.busy(false);
                for (ModPanel.Skin x : r.skins) if (x.srv.equals(s.srv)) s.fill(x);
            }
            status.setText(done == null ? tr("community.modskin.hint") : done);
        }, ex -> {
            if (my != seq) return;
            for (Side s : sides) s.busy(false);
            status.setText(CommunityDock.errorText(ex));
        });
    }

    /** Один сервер: фігурка і кнопки. */
    private final class Side extends JPanel {
        final String srv, title;
        final SkinFigure figure = new SkinFigure(FW, FH, 1);
        final JLabel none = new JLabel("", SwingConstants.CENTER);
        final JTextArea state = KidUi.text(" ", 12.5f, true);
        final CardLayout cards = new CardLayout();
        final JPanel stage = new JPanel(cards);
        final JButton remove = LookUi.danger(KidUi.iconButton(new JButton(tr("community.modskin.remove")), FunIcon.Kind.TRASH));
        final JButton file = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.modskin.file")), FunIcon.Kind.FOLDER));
        final JButton catalog = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.modskin.catalog")), FunIcon.Kind.PALETTE));
        final JButton put = LookUi.primary(new JButton(tr("community.modskin.put")));
        final JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        final JButton back = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.modskin.back")), FunIcon.Kind.CLOCK));
        final JCheckBox slim = new JCheckBox(tr("community.modskin.slim"));
        /** Що зараз на гравці; null: гравця ще не обрано. */
        ModPanel.Skin now;
        /** Обраний новий скін, ще не поставлений; {@code pickId}: номер у каталозі або порожньо. */
        byte[] pick;
        String pickId = "";
        boolean busy;

        Side(String srv, String title) {
            super(Mig.of("insets 12, wrap 2, gap 8 8, fillx, hidemode 3", "[0:0:,grow,fill][0:0:,grow,fill]", "[][" + FH + "!][][][][]"));
            this.srv = srv;
            this.title = title;
            setBackground(LookTheme.palette().surface2);
            add(LookUi.title(title, 15f), "span 2");
            stage.setOpaque(false);
            none.setForeground(LookTheme.palette().text3);
            stage.add(none, "none");
            stage.add(figure, "skin");
            figure.getAccessibleContext().setAccessibleName(title);
            add(stage, "span 2, w 0:100:");
            add(state, "span 2, w 0:100:");
            slim.setOpaque(false);
            add(slim, "span 2");
            add(put, "h 36!");
            add(cancel, "h 36!");
            add(remove, "span 2, h 36!");
            add(file, "h 34!");
            add(catalog, "h 34!");
            add(back, "span 2, h 34!");
            remove.addActionListener(e -> {
                final String n = nick;
                final boolean b = ban.isSelected();
                run(() -> ModPanel.skinTake(n, srv, b), tr("community.modskin.removed", n, title), tr("community.modskin.working"));
            });
            back.addActionListener(e -> {
                final String n = nick;
                run(() -> ModPanel.skinBack(n, srv), tr("community.modskin.returned", n, title), tr("community.modskin.working"));
            });
            put.addActionListener(e -> {
                final String n = nick, id = pickId;
                final byte[] png = pick;
                final boolean b = ban.isSelected(), thin = slim.isSelected();
                run(() -> ModPanel.skinSet(n, srv, id, png, thin, b), tr("community.modskin.changed", n, title), tr("community.modskin.signing"));
            });
            cancel.addActionListener(e -> fill(now));
            file.addActionListener(e -> fromFile());
            catalog.addActionListener(e -> SkinCatalogWindow.open(owner, title, new SkinCatalogWindow.Use() {
                @Override
                public void wear(SkinCatalog.Item item, byte[] png, boolean thin) {
                    picked(png, thin, item.id);
                }

                @Override
                public void edit(int[] px, boolean thin) {
                }

                @Override
                public boolean canEdit() {
                    return false;
                }
            }));
            slim.addActionListener(e -> {
                if (pick != null) figure.skin(SkinCatalogWindow.pixels(pick), slim.isSelected());
            });
        }

        void clear() {
            now = null;
            pick = null;
            pickId = "";
            refresh();
        }

        void busy(boolean on) {
            busy = on;
            refresh();
        }

        void fill(ModPanel.Skin x) {
            now = x;
            pick = null;
            pickId = "";
            refresh();
        }

        private void fromFile() {
            File f = new NativeFileDialog(owner).filter(tr("serverAccount.pngFilter"), "png").openFile();
            if (f == null) return;
            BufferedImage img = null;
            byte[] data = null;
            try {
                if (f.length() <= 65536) {
                    data = Files.readAllBytes(f.toPath());
                    img = ImageIO.read(new ByteArrayInputStream(data));
                }
            } catch (IOException | RuntimeException e) {
                img = null;
            }
            if (img == null || img.getWidth() != 64 || img.getHeight() != 64 && img.getHeight() != 32) {
                status.setText(tr("serverAccount.error.skin_invalid"));
                return;
            }
            picked(data, SkinRender.looksSlim(img), "");
        }

        void picked(byte[] png, boolean thin, String id) {
            if (now == null) return; // поки обирали, відкрили іншого гравця, і його скін ще вантажиться
            pick = png;
            pickId = id;
            slim.setSelected(thin);
            refresh();
        }

        void refresh() {
            boolean has = now != null && !now.tex.isEmpty(), ready = now != null && !busy;
            byte[] png = pick != null ? pick : has ? SkinCatalog.cached(now.tex) : null;
            int[] px = png == null ? null : SkinCatalogWindow.pixels(png);
            figure.skin(px, pick != null ? slim.isSelected() : has && now.slim);
            none.setText(now == null ? "" : has ? tr("community.modskin.noPic") : tr("community.modskin.none"));
            cards.show(stage, px == null ? "none" : "skin");
            state.setText(pick != null ? tr("community.modskin.picked")
                    : now != null && now.back ? tr("community.modskin.byMod", now.by) : " ");
            // руки скіна з каталогу вже підписані, обирати їх можна лише для файла
            slim.setVisible(pick != null && pickId.isEmpty());
            put.setVisible(pick != null);
            cancel.setVisible(pick != null);
            remove.setVisible(pick == null);
            back.setVisible(pick == null && now != null && now.back);
            remove.setEnabled(ready && has);
            for (JButton b : new JButton[]{file, catalog, put, cancel, back}) b.setEnabled(ready);
            revalidate();
            repaint();
        }
    }

    /** Для проби вигляду: стан без сервера. */
    void sample(String n, List<ModPanel.Skin> l) {
        nick = n;
        who.setText(n);
        for (Side s : sides) for (ModPanel.Skin x : l) if (x.srv.equals(s.srv)) s.fill(x);
    }
}
