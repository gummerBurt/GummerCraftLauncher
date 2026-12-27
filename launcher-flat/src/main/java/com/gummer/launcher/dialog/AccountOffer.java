/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.WindowConstants;
import java.awt.Dialog;
import java.awt.Window;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 27.12.2026 (гаммер: «при першому запуску лаунчер ще пропонував реєструватись/авторизуватись і писав нащо це, але це
 * необов'язкова дія»): після першої збірки, один раз. Уже увійшов чи відмовився: більше не питаємо.
 */
final class AccountOffer {

    private static final String DONE = "account.offered";

    private AccountOffer() {
    }

    static boolean wanted() {
        return !LauncherPrefs.getBoolean(DONE, false) && ServerAccount.saved() == null && com.gummer.launcher.ui.UiHooks.openAccount != null;
    }

    static void show(Window owner) {
        LauncherPrefs.set(DONE, true);
        final Boolean[] register = {null};
        final JDialog d = new JDialog(owner, tr("account.offer.window"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel p = KidUi.column();
        p.add(KidUi.header(FunIcon.Kind.UNLOCK, tr("account.offer.title"), tr("account.offer.sub")));
        p.add(KidUi.tipRow(FunIcon.Kind.FRIENDS, tr("account.offer.friends")), "gaptop 4");
        p.add(KidUi.tipRow(FunIcon.Kind.CHAT, tr("account.offer.chat")));
        p.add(KidUi.tipRow(FunIcon.Kind.PALETTE, tr("account.offer.skin")));
        p.add(KidUi.tipRow(FunIcon.Kind.GLOBE, tr("account.offer.servers")));
        JButton skip = LookUi.secondary(new JButton(tr("first.skip")));
        JButton login = KidUi.iconButton(LookUi.secondary(new JButton(tr("serverAccount.kid.loginTile"))), FunIcon.Kind.PLAY);
        JButton create = KidUi.iconButton(LookUi.primary(new JButton(tr("serverAccount.kid.registerTile"))), FunIcon.Kind.STAR);
        skip.addActionListener(e -> d.dispose());
        login.addActionListener(e -> {
            register[0] = false;
            d.dispose();
        });
        create.addActionListener(e -> {
            register[0] = true;
            d.dispose();
        });
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push[][]", "[38!]"));
        row.setOpaque(false);
        row.add(skip, "h 38!");
        row.add(login, "h 38!");
        row.add(create, "h 38!");
        p.add(row, "gaptop 6");
        d.setContentPane(p);
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
        if (register[0] != null) ServerAccountDialog.openForm(register[0]);
    }
}
