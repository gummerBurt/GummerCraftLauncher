/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.KnownAccounts;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Insets;
import java.awt.Window;
import java.util.List;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 27.12.2026: «Змінити акаунт»: акаунти ГК, у які входили на цьому ПК ({@link KnownAccounts}). */
final class AccountSwitch {

    private AccountSwitch() {
    }

    /** {@code use}: нік, який обрав гравець; {@code add}: «Додати інший акаунт». */
    static void open(Window owner, final Consumer<String> use, final Runnable add) {
        final JDialog d = new JDialog(owner, tr("serverAccount.switch"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel p = KidUi.column();
        p.add(KidUi.header(FunIcon.Kind.FRIENDS, tr("serverAccount.switch"), tr("serverAccount.switch.sub")));
        final JPanel rows = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
        rows.setOpaque(false);
        fill(rows, d, use);
        p.add(rows, "wmin 0");
        JButton other = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.switch.add"))), FunIcon.Kind.UNLOCK);
        other.addActionListener(e -> {
            d.dispose();
            add.run();
        });
        JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
        close.addActionListener(e -> d.dispose());
        JPanel foot = new JPanel(Mig.of("insets 0, gap 8", "[]push[]", "[34!]"));
        foot.setOpaque(false);
        foot.add(other, "h 34!");
        foot.add(close, "h 34!");
        p.add(foot, "gaptop 4");
        d.setContentPane(p);
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
    }

    private static void fill(final JPanel rows, final JDialog d, final Consumer<String> use) {
        rows.removeAll();
        final String now = ServerAccount.savedNick();
        List<KnownAccounts.Entry> all = KnownAccounts.list();
        for (final KnownAccounts.Entry e : all) {
            final boolean mine = e.nick.equalsIgnoreCase(now);
            JButton b = button(e, mine ? tr("serverAccount.switch.now") : e.ready() ? null : tr("serverAccount.switch.password"), mine, 34);
            b.addActionListener(x -> {
                d.dispose();
                if (!mine) use.accept(e.nick);
            });
            JPanel r = new JPanel(Mig.of("insets 0, gap 8, fillx", "[0:0:,grow,fill][]", "[52!]"));
            r.setOpaque(false);
            r.add(b, "h 52!");
            JButton drop = AccountUi.iconOnly(FunIcon.Kind.TRASH, tr("serverAccount.switch.remove"));
            drop.addActionListener(x -> {
                KnownAccounts.remove(e.nick);
                fill(rows, d, use);
                KidUi.refit(d);
            });
            if (!mine) r.add(drop, "w 40!, h 40!"); // з теперішнього виходять кнопкою «Вийти»
            rows.add(r, "wmin 0");
        }
        if (all.isEmpty()) rows.add(KidUi.text(tr("serverAccount.switch.none"), 13f, true), "wmin 0");
        rows.revalidate();
        rows.repaint();
    }

    /** Кнопка акаунта: голова скіна, нік і рядок під ним (коли є що сказати). */
    static JButton button(KnownAccounts.Entry e, String sub, boolean mine, int head) {
        Color c = mine ? AccountUi.ONLINE : LookTheme.palette().text3;
        String nick = "<b>" + SwingHelper.htmlEscape(e.nick) + "</b>";
        JButton b = LookUi.secondary(new JButton("<html>" + nick + (sub == null ? "" : "<br><font color='" + String.format("#%06x", c.getRGB() & 0xFFFFFF) + "'>"
                + SwingHelper.htmlEscape(sub) + "</font>") + "</html>"));
        b.setIcon(new AccountUi.Avatar(e.nick, head, null, false, e.uuid, ""));
        b.setIconTextGap(12);
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setMargin(new Insets(4, 12, 4, 12));
        b.getAccessibleContext().setAccessibleName(e.nick + (sub == null ? "" : ", " + sub));
        return b;
    }
}
