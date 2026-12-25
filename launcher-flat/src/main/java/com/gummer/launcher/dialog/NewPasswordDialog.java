/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.account.ServerAccount.Login;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.ExecutionException;
import java.util.logging.Logger;

/**
 * 30.11.2026 (власник: «роби», варіант 1 пункту плану «у гру без пароля»): новий пароль гри без старого, за входом у
 * лаунчер. Гравці реєструються в лаунчері, а в грі забувають пароль; раніше «Забув пароль?» вело лише в підтримку, і
 * пароль скидали адміни вручну. Тепер, якщо лаунчер увійшов в акаунт, пароль задається тут же (дія {@code password}
 * сервера акаунтів): діє одразу на StalDayZ і GummerCraft, старі входи на інших ПК гаснуть, цей лишається.
 *
 * <p>Звідки відкривається: кнопка «Змінити пароль» у кабінеті ({@link ServerAccountDialog}) і «Забув пароль?» з гри
 * ({@link com.gummer.launcher.ui.UiHooks#newPassword}: запит {@code kind=password} від GummerVibe чи «Забув пароль»
 * у вікні «Час очікування авторизації минув»). Персоналу сервер відмовляє: пояснення в цьому ж вікні.</p>
 */
final class NewPasswordDialog {

    private static final Logger log = Logger.getLogger(NewPasswordDialog.class.getName());

    private NewPasswordDialog() {
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, args); // без аргументів апостроф лишається як є
    }

    /**
     * «Забув пароль?» з гри. false, якщо в лаунчері немає входу в акаунт чи нік інший: тоді звернення, як раніше.
     *
     * @param nick нік з гри; порожній: будь-який акаунт, у який увійшов лаунчер (нік видно в заголовку вікна)
     */
    static boolean openFromGame(Window owner, Launcher launcher, String nick) {
        Login login = ServerAccount.saved();
        if (login == null) return false;
        if (nick != null && !nick.trim().isEmpty() && !nick.trim().equalsIgnoreCase(login.nick)) {
            log.info("Password request for " + nick + ", but the launcher is signed in as " + login.nick + ": support form");
            return false;
        }
        if (owner instanceof Frame && ((Frame) owner).getState() == Frame.ICONIFIED) ((Frame) owner).setState(Frame.NORMAL);
        open(owner, launcher, () -> {
            com.gummer.launcher.ui.UiHooks.Support s = com.gummer.launcher.ui.UiHooks.support;
            if (s != null) s.open(owner, "StalDayZ", tr("support.passwordText", login.nick, tr("serverAccount.forgotServer")));
        });
        return true;
    }

    /** @param support «Не виходить? Напиши в підтримку» (звернення з готовим текстом) */
    static void open(Window owner, Launcher launcher, Runnable support) {
        final Login login = ServerAccount.saved();
        if (login == null) return;
        final ServerAccount api = new ServerAccount(launcher.getProperties());
        final JDialog d = new JDialog(owner, tr("serverAccount.newPasswordTitle"), Dialog.ModalityType.DOCUMENT_MODAL);
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.SHIELD, tr("serverAccount.newPasswordTitle"), tr("serverAccount.newPasswordSub", login.nick)));
        root.add(KidUi.tipRow(FunIcon.Kind.PLAY, tr("serverAccount.newPasswordWhere")));

        final JPasswordField pass = AccountUi.field(new JPasswordField(18), null);
        final JPasswordField pass2 = AccountUi.field(new JPasswordField(18), null);
        final char echo = pass.getEchoChar();
        JPanel form = new JPanel(new MigLayout("insets 0, wrap 1, fillx, gap 0 6", "[grow,fill]", ""));
        form.setOpaque(false);
        form.add(AccountUi.label(tr("serverAccount.password")));
        form.add(pass, "h 38!");
        form.add(AccountUi.label(tr("serverAccount.password2")), "gaptop 4");
        form.add(pass2, "h 38!");
        final JCheckBox show = new JCheckBox(tr("serverAccount.newPasswordShow"));
        show.setOpaque(false);
        show.addActionListener(e -> {
            char c = show.isSelected() ? (char) 0 : echo;
            pass.setEchoChar(c);
            pass2.setEchoChar(c);
        });
        form.add(show, "growx 0");
        root.add(form, "wmin 0");
        root.add(KidUi.tipRow(FunIcon.Kind.CHECK, tr("serverAccount.newPasswordRules")));

        final JLabel status = new JLabel(" ");
        status.setFont(Fonts.derive(status.getFont(), Font.BOLD, 12.5f));
        status.setForeground(LookTheme.palette().danger);
        root.add(status, "wmin 0");

        final JButton save = KidUi.iconButton(LookUi.primary(new JButton(tr("serverAccount.newPasswordSave"))), FunIcon.Kind.CHECK);
        final JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "push[][]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(cancel, "h 34!");
        buttons.add(save, "h 34!");
        root.add(buttons, "gaptop 4");
        if (support != null) {
            JButton help = AccountUi.link(tr("serverAccount.newPasswordSupport"));
            help.addActionListener(e -> {
                d.dispose();
                support.run();
            });
            root.add(help, "growx 0, alignx center");
        }

        cancel.addActionListener(e -> d.dispose());
        final Runnable submit = () -> {
            String p1 = new String(pass.getPassword());
            String p2 = new String(pass2.getPassword());
            String problem = check(p1, p2, login.nick);
            if (problem != null) {
                status.setText(html(problem));
                KidUi.refit(d);
                return;
            }
            save.setEnabled(false);
            status.setText(" ");
            d.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            new SwingWorker<Login, Void>() {
                @Override
                protected Login doInBackground() throws Exception {
                    return api.newPassword(login, p1);
                }

                @Override
                protected void done() {
                    d.setCursor(Cursor.getDefaultCursor());
                    try {
                        get();
                        log.info("Game password changed from the launcher for " + login.nick);
                        d.dispose();
                        JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("serverAccount.newPasswordDone"), 400),
                                tr("serverAccount.newPasswordTitle"), JOptionPane.INFORMATION_MESSAGE);
                    } catch (Exception e) {
                        Throwable c = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                        status.setText(html(ServerAccountDialog.errorText(c)));
                        save.setEnabled(true);
                        KidUi.refit(d);
                    }
                }
            }.execute();
        };
        save.addActionListener(e -> submit.run());
        pass2.addActionListener(e -> submit.run());
        pass.addActionListener(e -> pass2.requestFocusInWindow());

        d.setContentPane(root);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.getRootPane().setDefaultButton(save);
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        SwingUtilities.invokeLater(pass::requestFocusInWindow);
        d.setVisible(true);
    }

    /** Ті самі правила, що в реєстрації і на сервері (AuthMe: 5-30 символів {@code [!-~]}, не нік). null: усе добре. */
    static String check(String p1, String p2, String nick) {
        if (p1.length() < 5 || p1.length() > 30 || !p1.matches("[!-~]+")) return tr("serverAccount.error.password_invalid");
        if (p1.equalsIgnoreCase(nick)) return tr("serverAccount.error.password_is_nick");
        if (!p1.equals(p2)) return tr("serverAccount.passwordsDiffer");
        return null;
    }

    /** Довгий текст помилки переноситься в межах вікна. */
    private static String html(String s) {
        return "<html><div style='width:" + com.formdev.flatlaf.util.UIScale.scale(KidUi.W - 60) + "px'>"
                + s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</div></html>";
    }
}
