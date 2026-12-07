/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.OfflineSession;
import com.skcraft.launcher.auth.Session;
import com.skcraft.launcher.swing.FormPanel;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import lombok.Getter;
import lombok.NonNull;

public class OfflineLoginDialog extends JDialog {

    FormPanel formPanel = new FormPanel();

    @Getter private Session session;

    private final JTextField usernameText = new JTextField();
    private final JButton loginButton = new JButton(SharedLocale.tr("accounts.local.add"));
    private final JButton cancelButton = new JButton(SharedLocale.tr("button.cancelsm"));

    private final FormPanel formInfoPanel = new FormPanel();
    private final FormPanel formInputPanel = new FormPanel();
    private final JPanel buttonsPanel = new JPanel(new FlowLayout(FlowLayout.CENTER));

    private final JLabel loginTitle = new JLabel(SharedLocale.tr("loginOffline.name_title"));
    private final JLabel formInfoLabel = new JLabel(SharedLocale.tr("accounts.local.note"));

    public OfflineLoginDialog(Window owner, @NonNull Launcher launcher) {
        super(owner, ModalityType.DOCUMENT_MODAL);


        setTitle(SharedLocale.tr("loginOffline.title"));
        initComponents();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(380, 0));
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
        // global styling
        formInfoLabel.putClientProperty("FlatLaf.styleClass", "large");
        loginTitle.putClientProperty("FlatLaf.styleClass", "h1");
        loginTitle.setHorizontalAlignment(SwingConstants.CENTER);

        // style button and inputs
        loginButton.setFont(loginButton.getFont().deriveFont(Font.BOLD, 17));
        usernameText.setFont(usernameText.getFont().deriveFont(Font.BOLD, 28));
        usernameText.setHorizontalAlignment(JTextField.CENTER);
        usernameText.setColumns(15);
        usernameText.setEditable(true);

        // setup input form
        formInputPanel.addRow(loginTitle);
        formInputPanel.addRow(Box.createVerticalStrut(2));
        formInputPanel.addRow(usernameText);

        // setup description panel
        formInfoPanel.addRow(formInfoLabel);
        formInfoPanel.addRow(Box.createVerticalStrut(2));

        // setup buttons panel
        buttonsPanel.setBorder(BorderFactory.createEmptyBorder(0, 13, 20, 23));
        buttonsPanel.add(loginButton);
        //buttonsPanel.addElement(cancelButton);

        // build main form panel
        formPanel.addRow(formInputPanel);
        formPanel.addRow(formInfoPanel);

        // build window container
        add(formPanel, BorderLayout.CENTER);
        add(buttonsPanel, BorderLayout.SOUTH);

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
