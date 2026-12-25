/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.OfflineSession;
import com.skcraft.launcher.auth.Session;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import lombok.Getter;
import lombok.NonNull;

public class OfflineLoginDialog extends JDialog {

    @Getter private Session session;

    private final JTextField usernameText = new JTextField();
    private final JButton loginButton = new JButton(SharedLocale.tr("loginOffline.add"));
    private final JButton cancelButton = new JButton(SharedLocale.tr("button.cancelsm"));

    public OfflineLoginDialog(Window owner, @NonNull Launcher launcher) {
        super(owner, ModalityType.DOCUMENT_MODAL);


        setTitle(SharedLocale.tr("loginOffline.title"));
        initComponents();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        com.gummer.launcher.ui.UiHooks.skin(this);
        setResizable(false);
        pack();
        setLocationRelativeTo(owner);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                dispose();
            }
        });
    }

    private void initComponents() {
        JLabel head = new JLabel(SharedLocale.tr("loginOffline.head"));
        head.setFont(Fonts.derive(head.getFont(), Font.BOLD, 18f));
        usernameText.setFont(Fonts.derive(usernameText.getFont(), Font.BOLD, 18f));
        usernameText.putClientProperty("JTextField.placeholderText", SharedLocale.tr("loginOffline.example"));
        JLabel note = new JLabel("<html><div style='width:270px'>" + SharedLocale.tr("loginOffline.note") + "</div></html>");
        note.setFont(note.getFont().deriveFont(12.5f));
        java.awt.Color dim = UIManager.getColor("Label.disabledForeground");
        if (dim != null) note.setForeground(dim);
        loginButton.setFont(Fonts.derive(loginButton.getFont(), Font.BOLD, 14f));
        cancelButton.setFont(Fonts.derive(cancelButton.getFont(), Font.BOLD, 13f));

        JPanel p = new JPanel(new net.miginfocom.swing.MigLayout("insets 20 22 18 22, wrap 1, gap 0 12", "[360!,fill]", ""));
        p.add(head);
        p.add(usernameText, "h 44!");
        p.add(note);
        JPanel row = new JPanel(new net.miginfocom.swing.MigLayout("insets 4 0 0 0, gap 8 0, alignx right", "", ""));
        row.setOpaque(false);
        row.add(cancelButton, "h 36!");
        row.add(loginButton, "h 36!");
        p.add(row);
        add(p, BorderLayout.CENTER);

        // set selection to login button
        getRootPane().setDefaultButton(loginButton);

        // validate input and proceed
        loginButton.addActionListener(event -> {
            if (!usernameText.getText().isEmpty()) {
                // ensure 3 to 16 characters with no whitespace
                String username = usernameText.getText().trim();
                // 07.12.2026 (тікет #294): нові версії гри не пускають з кирилицею в ніку навіть у свій світ
                if (!com.gummer.launcher.account.GameNick.validNew(username)) {
                    String hint = com.gummer.launcher.account.GameNick.suggest(username);
                    String text = hint != null && !hint.equals(username) ? SharedLocale.tr("loginOffline.badNickHint", hint)
                            : SharedLocale.tr("loginOffline.badNick");
                    // нік з кирилицею, з яким гравець уже грає на StalDayZ (там такі дозволені), додати можна: інакше на
                    // новому ПК він не зайшов би у свій акаунт. Пробіли та довжина не проходять ніде.
                    if (!username.matches("\\S{3,16}")) {
                        JOptionPane.showMessageDialog(this, text, SharedLocale.tr("loginOffline.badNickTitle"),
                                JOptionPane.ERROR_MESSAGE);
                        return;
                    }
                    Object[] opts = {SharedLocale.tr("loginOffline.badNickChange"), SharedLocale.tr("loginOffline.badNickAdd")};
                    if (JOptionPane.showOptionDialog(this, text + "\n\n" + SharedLocale.tr("loginOffline.badNickKeep"),
                            SharedLocale.tr("loginOffline.badNickTitle"), JOptionPane.DEFAULT_OPTION,
                            JOptionPane.WARNING_MESSAGE, null, opts, opts[0]) != 1) return;
                }
                session = new OfflineSession(username); // 1.41.6 (тікет #145): обрізаний нік, той самий, що перевірено
                dispose();
            } else {
                SwingHelper.showErrorDialog(this, SharedLocale.tr("login.OfflineNoLoginError"), SharedLocale.tr("login.OfflineNoLoginTitle"));
            }
        });

        // cancel and close
        cancelButton.addActionListener(e -> dispose());

    }

    public static Session show(Window owner, Launcher launcher) {
        OfflineLoginDialog dialog = new OfflineLoginDialog(owner, launcher);
        dialog.setVisible(true);
        return dialog.getSession();
    }
}
