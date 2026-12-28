/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «можливість мютити на тиждень і назавжди - для злісних довбойобів»): вікно «Покарати гравця» і
 * однакові пункти модератора в меню повідомлення чату, на картці гравця і на сторінці модератора.
 * Мут: не пише в загальний чат, у публікаціях, темах і коментарях. Бан: ще й в особисті, друзям і в паті.
 */
final class ModTools {

    /** Строки у хвилинах; {@link Community#FOREVER}: назавжди. */
    static final int[] TERMS = {60, 1440, 10080, Community.FOREVER};
    static final String[] TERM_KEYS = {"community.mod.term.h", "community.mod.term.d", "community.mod.term.w", "community.mod.term.forever"};

    private ModTools() {
    }

    /** Пункти модератора про гравця: покарати, зняти покарання, сторінка модератора на ньому. */
    static void items(JMenu mod, final Component owner, final String nick, final Runnable after) {
        DockUi.item(mod, FunIcon.Kind.MIC, tr("community.mod.punishMenu", DockUi.shortNick(nick)), () -> punish(owner, nick, after));
        // 22.12.2026 (гаммер: «чому я можу натиснути "розмютити" того хто замючений не був?»): пункт живий, лише коли
        // мут чи бан справді діє; чат цього не знає, тож питаємо, поки меню відкрите (місце пункту не стрибає)
        final JMenuItem un = DockUi.item(mod, FunIcon.Kind.CHECK, tr("community.mod.unpunish"), () -> unpunish(nick, after));
        un.setEnabled(false);
        CommunityDock.background(() -> Community.card(nick), c -> un.setEnabled(c.muted), ex -> un.setEnabled(true));
        DockUi.item(mod, FunIcon.Kind.SKIN, tr("community.modskin.menu", DockUi.shortNick(nick)), () -> ModPage.openSkin(owner, nick));
        DockUi.item(mod, FunIcon.Kind.SHIELD, tr("community.modpage.openOn", DockUi.shortNick(nick)), () -> ModPage.open(owner, nick));
    }

    static void unpunish(final String nick, final Runnable after) {
        CommunityDock.background(() -> {
            Community.modMute(nick, 0);
            return null;
        }, r -> {
            Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.unmuted", nick));
            if (after != null) after.run();
        }, CommunityDock::toastError);
    }

    /** Вікно вибору: мут чи бан, строк, причина. Після успіху тост і {@code after}. */
    static void punish(Component parent, final String nick, final Runnable after) {
        Window owner = parent instanceof Window ? (Window) parent : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        final JDialog d = DockUi.dialog(owner, tr("community.mod.punishTitle", nick), true);
        final int w = 380;
        LookTheme.Palette p = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.SHIELD, tr("community.mod.punishTitle", nick), tr("community.mod.punishSub"), w));
        final JToggleButton[] kind = {pill(p, tr("community.mod.kind.mute"), FunIcon.Kind.MIC), pill(p, tr("community.mod.kind.ban"), FunIcon.Kind.FLAG)};
        group(c, kind, "community.mod.kind.muteTip", "community.mod.kind.banTip");
        final JToggleButton[] term = new JToggleButton[TERMS.length];
        for (int i = 0; i < TERMS.length; i++) term[i] = pill(p, tr(TERM_KEYS[i]), null);
        JPanel row = new JPanel(Mig.of("insets 0, gap 6 0, fillx", "[grow,fill][grow,fill][grow,fill][grow,fill]", ""));
        row.setOpaque(false);
        ButtonGroup tg = new ButtonGroup();
        for (JToggleButton b : term) {
            tg.add(b);
            row.add(b, "h 34!");
        }
        term[0].setSelected(true);
        c.add(row);
        final JTextField why = AccountUi.field(new JTextField(), tr("community.mod.reason"));
        ((AbstractDocument) why.getDocument()).setDocumentFilter(new CommunityDock.Limit(200));
        c.add(why, "h 38!");
        c.add(DockUi.fixed(KidUi.text(tr("community.mod.reasonHint"), 12.5f, true), w));
        final boolean[] go = {false};
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        JButton ok = LookUi.dangerSolid(new JButton(tr("community.mod.punish")));
        ok.addActionListener(e -> {
            go[0] = true;
            d.dispose();
        });
        c.add(DockUi.buttons(cancel, ok));
        d.getRootPane().setDefaultButton(ok);
        DockUi.show(d, c, owner);
        if (!go[0]) return;
        final boolean ban = kind[1].isSelected();
        int t = TERMS[0];
        for (int i = 0; i < term.length; i++) if (term[i].isSelected()) t = TERMS[i];
        final int minutes = t;
        final String reason = why.getText().trim();
        CommunityDock.background(() -> {
            Community.modPunish(nick, ban, minutes, reason);
            return null;
        }, r -> {
            Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr(ban ? "community.mod.banned" : "community.mod.muted", nick));
            if (after != null) after.run();
        }, CommunityDock::toastError);
    }

    private static void group(JPanel c, JToggleButton[] bs, String... tips) {
        JPanel row = new JPanel(Mig.of("insets 0, gap 6 0, fillx", "[grow,fill][grow,fill]", ""));
        row.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < bs.length; i++) {
            g.add(bs[i]);
            bs[i].setToolTipText(tr(tips[i]));
            row.add(bs[i], "h 38!");
        }
        bs[0].setSelected(true);
        c.add(row);
        final JTextArea hint = KidUi.text(tr(tips[0]), 12.5f, true);
        c.add(DockUi.fixed(hint, 380));
        for (int i = 0; i < bs.length; i++) {
            final String tip = tr(tips[i]);
            bs[i].addActionListener(e -> hint.setText(tip));
        }
    }

    static JToggleButton pill(LookTheme.Palette p, String text, FunIcon.Kind icon) {
        AccountUi.Pill b = new AccountUi.Pill(text);
        if (icon != null) {
            b.setIcon(new FunIcon(icon, 20));
            b.setIconTextGap(8);
        }
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.putClientProperty("FlatLaf.style", "arc: 16; margin: 5,10,5,10; selectedBackground: " + LookUi.hex(p.accent)
                + "; selectedForeground: #FFFFFF; background: " + LookUi.hex(p.surface2) + "; hoverBackground: " + LookUi.hex(p.surface3)
                + "; borderWidth: 0; focusWidth: 0");
        return b;
    }

    /** Видалити вміст гравця: питає, видаляє, каже, що зроблено. {@code text}: що саме (порожньо: без цитати). */
    static void remove(Window owner, final String kind, final String id, String title, String ask, String text, final Runnable after) {
        String q = text == null || text.trim().isEmpty() ? ask : ask + "\n\n«" + (text.length() > 200 ? text.substring(0, 200).trim() + "..." : text.trim()) + "»";
        if (JOptionPane.showConfirmDialog(owner, KidUi.dialogText(q, 380), title, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        CommunityDock.background(() -> {
            Community.modRemove(kind, id);
            return null;
        }, r -> {
            Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.removed"), tr("community.mod.removedText"));
            if (after != null) after.run();
        }, CommunityDock::toastError);
    }

    /** «до 28.12 21:40», «назавжди». */
    static String until(long until, boolean forever) {
        if (forever || until >= com.gummer.launcher.account.ModPanel.FOREVER_AT) return tr("community.mod.term.forever");
        return tr("community.modpage.until", new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(until * 1000)));
    }
}
