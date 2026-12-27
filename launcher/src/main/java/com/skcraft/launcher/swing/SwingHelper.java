/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.swing;

import com.google.common.base.Joiner;
import com.google.common.collect.Lists;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.NonNull;
import lombok.SneakyThrows;
import lombok.extern.java.Log;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;
import static org.apache.commons.io.IOUtils.closeQuietly;

/**
 * Swing utility methods.
 */
@Log
public final class SwingHelper {

    private static final ClipboardOwner clipboardOwner = new ClipboardOwner() {
        @Override
        public void lostOwnership(Clipboard clipboard, Transferable contents) {

        }
    };

    private static final Joiner NEW_LINE_JOINER = Joiner.on("\n");

    private SwingHelper() {
    }

    public static String htmlEscape(String str) {
        return str.replace("&", "&amp;") // першим: інакше «<» ставало «&amp;lt;», і гравець бачив «&lt;»
                .replace(">", "&gt;")
                .replace("<", "&lt;");
    }

    public static String htmlWrap(String message) {
        // To force the label to wrap, convert the message to broken HTML
        // 23.12.2026: без <br> усі абзаци повідомлення зливались в один
        return "<html><div style=\"width: 250px\">" + htmlEscape(message).replace("\n", "<br>");
    }

    public static void setClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new StringSelection(text), clipboardOwner);
    }

    public static void browseDir(File file, Component component) {
        try {
            com.gummer.launcher.util.ForegroundGrant.allowAny(); // 16.12.2026: тека над лаунчером, а не під ним
            Desktop.getDesktop().open(file);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(component, tr("errors.openDirError", file.getAbsolutePath()),
                    SharedLocale.tr("errorTitle"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Opens a system web browser for the given URL.
     *
     * @param url the URL
     * @param parentComponent the component from which to show any errors
     */
    public static void openURL(@NonNull String url, @NonNull Component parentComponent) {
        try {
            openURL(new URL(url), parentComponent);
        } catch (MalformedURLException e) {
        }
    }

    /**
     * Opens a system web browser for the given URL.
     *
     * @param url the URL
     * @param parentComponent the component from which to show any errors
     */
    public static void openURL(URL url, Component parentComponent) {
        try {
            openURL(url.toURI());
        } catch (IOException e) {
            showErrorDialog(parentComponent, tr("errors.openUrlError", url.toString()), SharedLocale.tr("errorTitle"));
        } catch (URISyntaxException e) {
            log.log(Level.WARNING, "Malformed URL; this is a programming error!", e);
        }
    }

    public static void openURL(URI url) throws IOException {
        // 27.12.2026 (аудит безпеки): адреси приходять і з чужих сайтів та збірок, а Windows за file: чи шляхом у мережі
        // не показує сторінку, а запускає файл
        String scheme = url.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            log.warning("Not a web page, not opened: " + url);
            return;
        }
        try {
            Desktop.getDesktop().browse(url);
        } catch (UnsupportedOperationException e) {
            if (Environment.detectPlatform() == Platform.LINUX) {
                // Try xdg-open instead
                Runtime.getRuntime().exec(new String[]{"xdg-open", url.toString()});
            }
        }
    }

    /**
     * Shows an popup error dialog, with potential extra details shown either immediately
     * or available on the dialog.
     *
     * @param parentComponent the frame from which the dialog is displayed, otherwise
     *                        null to use the default frame
     * @param message the message to display
     * @param title the title string for the dialog
     * @see #showMessageDialog(java.awt.Component, String, String, String, int) for details
     */
    /** 1.32: куди вести гравців зі старим exe (launcher.properties newLauncherDownloadUrl); порожнє - не пропонувати. */
    private static volatile String newLauncherDownloadUrl;

    public static void setNewLauncherDownloadUrl(String url) {
        newLauncherDownloadUrl = url != null && !url.trim().isEmpty() ? url.trim() : null;
    }

    /**
     * Чи пропонувати в діалозі помилки новий лаунчер: Windows і лаунчер запущено не з вбудованою Java нового exe
     * (тобто старим Gummer_Craft_launcher.exe на системній Java, з якою найчастіше й бувають проблеми).
     */
    static boolean shouldSuggestNewLauncher() {
        try {
            return newLauncherDownloadUrl != null
                    && Environment.getInstance().getPlatform() == Platform.WINDOWS
                    && !"bundled".equals(com.gummer.launcher.util.JavaKind.get());
        } catch (RuntimeException | LinkageError e) { // вікно помилки не має падати через підказку
            return false;
        }
    }

    private static JComponent createNewLauncherHint() {
        final String url = newLauncherDownloadUrl;
        JPanel hint = new JPanel(new BorderLayout(12, 0));
        hint.setOpaque(false);
        hint.add(new JLabel("<html><div style=\"width: 360px\"><b>" + htmlEscape(tr("errors.oldExeHintTitle")) + "</b><br>"
                + htmlEscape(tr("errors.oldExeHint")) + "</div></html>"), BorderLayout.CENTER);
        final JButton download = new JButton(tr("errors.oldExeHintButton"));
        download.addActionListener(e -> openURL(url, download));
        JPanel buttonWrap = new JPanel(new GridBagLayout()); // кнопка по центру висоти, не розтягнута
        buttonWrap.setOpaque(false);
        buttonWrap.add(download);
        hint.add(buttonWrap, BorderLayout.EAST);
        return hint;
    }

    private static final String UNKNOWN_HINT_NO_SUPPORT = "Спробуй ще раз. Якщо помилка повторюється, натисни "
            + "«Скопіювати деталі» та надішли їх нам в Telegram: @gummerCraft_help_bot.";

    /**
     * Лаунчер не зміг відкрити головне вікно (виняток у main). Заголовок і текст з мови, а якщо мова ще не
     * завантажилась, українською за замовчуванням. Раніше тут був англійський текст SKCraft про «updater».
     */
    public static void showStartupError(Throwable t) {
        showErrorDialog(null,
                SharedLocale.trOr("errors.startupFailed", "Лаунчер не зміг запуститися через помилку."),
                SharedLocale.trOr("errors.startupTitle", "Лаунчер не запустився"), t);
    }

    /**
     * 09.12.2026: вікно «Windows не дає писати в теку даних» з точною причиною ({@code DataDirCheck.warnIfNotWritable}):
     * жирний заголовок причини, під ним {@code text}, кнопки доступу (захист Windows, перенесення), «Написати в підтримку».
     *
     * @param why «access» чи «cloud» (як у {@code ErrorExplainer})
     */
    public static void showAccessProblem(Component parent, String why, String text, String technical) {
        Runnable r = () -> showFriendlyError(parent, technical, tr("errorTitle"), technical, why, text, null);
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    public static void showErrorDialog(Component parentComponent, @NonNull String message,
                                       @NonNull String title) {
        showErrorDialog(parentComponent, message, title, null);
    }

    /**
     * Shows an popup error dialog, with potential extra details shown either immediately
     * or available on the dialog.
     *
     * @param parentComponent the frame from which the dialog is displayed, otherwise
     *                        null to use the default frame
     * @param message the message to display
     * @param title the title string for the dialog
     * @param throwable the exception, or null if there is no exception to show
     * @see #showMessageDialog(java.awt.Component, String, String, String, int) for details
     */
    public static void showErrorDialog(Component parentComponent, @NonNull String message,
                                       @NonNull String title, Throwable throwable) {
        showErrorDialog(parentComponent, message, title, throwable, null);
    }

    /**
     * 19.12.2026 (гаммер про помилки встановлення: «кнопки там немає, і решта помилок встановлення так само без пояснень»):
     * що вікно помилки може зробити кнопкою, коли не вдалось встановити чи оновити збірку. Порожні поля: кнопки немає.
     */
    public static final class ErrorFix {
        /** «Спробувати ще раз»: вікно закривається і встановлення починається знову. */
        public Runnable retry;
        /** «Звільнити місце» (вікно {@code DiskCheck.showCleanup}), вікно помилки залишається відкритим. */
        public java.util.function.Consumer<Window> freeSpace;
        /** «Помічник» збірки, вікно помилки закривається. */
        public Runnable helper;
        /** 24.12.2026: власна головна кнопка (вікно помилки залишається відкритим) і її підпис. */
        public java.util.function.Consumer<Window> open;
        public String openText;
        /** Повідомлення вже пояснює причину і вихід: це його заголовок, а загальна порада «спробуй ще раз» зайва. */
        public String heading;
    }

    /** Те саме вікно помилки, але з кнопками {@code fix} (null: як звичайне вікно помилки). */
    public static void showErrorDialog(Component parentComponent, @NonNull String message,
                                       @NonNull String title, Throwable throwable, final ErrorFix fix) {
        String detailsText = null;

        // Get a string version of the exception and use that for
        // the extra details text
        if (throwable != null) {
            StringWriter sw = new StringWriter();
            throwable.printStackTrace(new PrintWriter(sw));
            detailsText = sw.toString();
        }

        // 1.32: зрозуміле вікно помилки (причина людською мовою, деталі під кнопкою, звернення в підтримку)
        final String why = throwable != null ? com.gummer.launcher.crash.ErrorExplainer.explain(throwable) : null;
        final String whyText = why != null ? com.gummer.launcher.crash.ErrorExplainer.text(why, throwable) : null;
        final String details = detailsText;
        if (SwingUtilities.isEventDispatchThread()) {
            showFriendlyError(parentComponent, message, title, details, why, whyText, fix);
        } else {
            try {
                SwingUtilities.invokeAndWait(() -> showFriendlyError(parentComponent, message, title, details, why, whyText, fix));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /** Технічні дані для деталей помилки і звернення: версії лаунчера, ОС, Java. */
    private static String environmentInfo() {
        String jar = "";
        try {
            jar = SwingHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
        } catch (Exception ignored) {
        }
        return String.format("APP: v@version@ (%s/%s)\nJVM: v%s (%s/%s/%s/%s)\n%s\n",
                System.getProperty("os.name"), System.getProperty("os.arch"),
                System.getProperty("java.specification.version"), System.getProperty("java.runtime.version"),
                System.getProperty("java.version.date"), System.getProperty("java.vm.vendor"),
                System.getProperty("java.vm.name"), jar);
    }

    /**
     * 1.32: вікно помилки. Зверху причина людською мовою (якщо відома, ErrorExplainer) і текст помилки, деталі
     * (стек) сховані під кнопкою «Показати деталі», кнопки «Скопіювати деталі» і «Написати в підтримку»
     * (деталі вже вписано в текст звернення). Раніше тут була велика стіна стеку і порада зробити скріншот.
     */
    private static void showFriendlyError(Component parent, String message, String title, String details, String why,
                                          String whyText, ErrorFix fix) {
        final JPanel panel = new JPanel(new BorderLayout(0, 12));
        StringBuilder html = new StringBuilder("<html><div style=\"width: 440px\">");
        if (why != null) {
            html.append("<b>").append(htmlEscape(com.gummer.launcher.crash.ErrorExplainer.title(why))).append("</b><br>")
                    .append(htmlEscape(whyText)).append("<br><br>")
                    .append("<span style=\"color:#8a8f98\">").append(htmlEscape(tr("errors.technical"))).append(" ")
                    .append(htmlEscape(message)).append("</span>");
        } else if (fix != null && fix.heading != null) {
            html.append("<b>").append(htmlEscape(fix.heading)).append("</b><br><br>")
                    .append(htmlEscape(message).replace("\n", "<br>"));
        } else {
            html.append("<b>").append(htmlEscape(message)).append("</b>");
            if (details != null) {
                // Кнопка «Написати в підтримку» є лише після побудови головного вікна (UiHooks.support). При помилці
                // старту її немає, тож тоді підказка веде в Telegram-бот підтримки з деталями з «Скопіювати деталі».
                String hint = com.gummer.launcher.ui.UiHooks.support != null
                        ? SharedLocale.trOr("errors.unknownHint", "Спробуй ще раз. Якщо помилка повторюється, натисни «Написати в підтримку»: деталі та лог підуть разом зі зверненням.")
                        : SharedLocale.trOr("errors.unknownHintNoSupport", UNKNOWN_HINT_NO_SUPPORT);
                html.append("<br><br>").append(htmlEscape(hint));
            }
        }
        html.append("</div></html>");
        panel.add(new JLabel(html.toString()), BorderLayout.NORTH);

        // 27.11.2026 (тікети #134, #138, власник: «Зрозуміле вікно з кнопками»): Windows не дає доступу до файлів:
        // кнопки, що відкривають потрібне самі, а не лише текст поради
        final JPanel access = com.gummer.launcher.crash.ErrorExplainer.isAccess(why) ? accessButtons(parent, why)
                : "runBlocked".equals(why) ? runBlockedPanel() : null;
        final JPanel fixes = fix != null ? fixButtons(panel, why, fix, access) : access;
        // 08.12.2026: що саме лаунчер пояснив гравцю (видно в лозі звернення)
        if (why != null) log.info("Error explained to the player: " + why);

        final String fullDetails = details != null ? environmentInfo() + details : null;
        if (fullDetails != null) {
            final JTextArea textArea = new JTextArea(fullDetails);
            textArea.setFont(new JLabel().getFont());
            textArea.setTabSize(2);
            textArea.setEditable(false);
            textArea.setComponentPopupMenu(TextFieldPopupMenu.INSTANCE);
            final JScrollPane scroll = new JScrollPane(textArea);
            scroll.setPreferredSize(new Dimension(560, 260));
            scroll.setVisible(false);

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            buttons.setOpaque(false);
            final JButton toggle = new JButton(SharedLocale.trOr("errors.showDetails", "Показати деталі"));
            toggle.addActionListener(e -> {
                scroll.setVisible(!scroll.isVisible());
                toggle.setText(scroll.isVisible() ? SharedLocale.trOr("errors.hideDetails", "Сховати деталі")
                        : SharedLocale.trOr("errors.showDetails", "Показати деталі"));
                Window w = SwingUtilities.getWindowAncestor(panel);
                if (w != null) w.pack();
            });
            JButton copy = new JButton(SharedLocale.trOr("errors.copyDetails", "Скопіювати деталі"));
            copy.addActionListener(e -> setClipboard(message + "\n\n" + fullDetails));
            // 19.12.2026: у вікні з кнопками дій деталі та підтримка тихі (без фону), щоб кольоровою була одна кнопка
            if (fix != null) {
                toggle.putClientProperty("JButton.buttonType", "borderless");
                toggle.setForeground(new Color(0xA9, 0xAB, 0xB2));
                copy.putClientProperty("JButton.buttonType", "borderless");
                copy.setForeground(new Color(0xA9, 0xAB, 0xB2));
            }
            buttons.add(toggle);
            buttons.add(Box.createHorizontalStrut(8));
            buttons.add(copy);
            final com.gummer.launcher.ui.UiHooks.Support support = com.gummer.launcher.ui.UiHooks.support;
            if (support != null) {
                JButton write = new JButton(tr("errors.writeSupport"));
                write.addActionListener(e -> {
                    Window w = SwingUtilities.getWindowAncestor(panel);
                    String text = tr("errors.supportText") + "\n\n" + message + "\n\n"
                            + (fullDetails.length() > 3000 ? fullDetails.substring(0, 3000) + "\n..." : fullDetails);
                    if (w != null) w.dispose();
                    support.open(parent instanceof Window ? (Window) parent : null, "Лаунчер", text);
                });
                buttons.add(Box.createHorizontalStrut(8));
                if (fix != null) {
                    write.putClientProperty("JButton.buttonType", "borderless");
                    write.setForeground(new Color(0xA9, 0xAB, 0xB2));
                }
                buttons.add(write);
            }
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            if (fixes != null) {
                JPanel top = new JPanel(new BorderLayout(0, 8));
                top.setOpaque(false);
                top.add(fixes, BorderLayout.NORTH);
                top.add(buttons, BorderLayout.SOUTH);
                center.add(top, BorderLayout.NORTH);
            } else {
                center.add(buttons, BorderLayout.NORTH);
            }
            center.add(scroll, BorderLayout.CENTER);
            panel.add(center, BorderLayout.CENTER);
        }

        if (shouldSuggestNewLauncher()) {
            JPanel south = new JPanel(new BorderLayout());
            south.setOpaque(false);
            south.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
            south.add(createNewLauncherHint(), BorderLayout.CENTER);
            panel.add(south, BorderLayout.SOUTH);
        }

        Object primary = fixes != null ? fixes.getClientProperty("gc.primary") : null;
        if (fix == null || !(primary instanceof JButton)) {
            JOptionPane.showMessageDialog(parent, panel, title, JOptionPane.ERROR_MESSAGE);
            return;
        }
        // 19.12.2026: замість «OK» (його FlatLaf фарбує як головну) звичайна «Закрити»; головна та, що лагодить
        JOptionPane pane = new JOptionPane(panel, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION, null,
                new Object[]{tr("crash.action.close")});
        JDialog dialog = pane.createDialog(parent, title);
        dialog.getRootPane().setDefaultButton((JButton) primary);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                ((JButton) primary).requestFocusInWindow();
            }
        });
        dialog.setVisible(true);
        dialog.dispose();
    }

    /**
     * 19.12.2026: кнопки вікна помилки встановлення. Одна кольорова (те, що допоможе першим): «Звільнити місце», якщо
     * закінчилось місце, інакше «Спробувати ще раз». Кнопки доступу (захист Windows, перенесення) залишаються над ними.
     */
    private static JPanel fixButtons(final JPanel panel, String why, final ErrorFix fix, JPanel access) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        JButton first = null;
        if (fix.freeSpace != null && com.gummer.launcher.crash.ErrorExplainer.isDisk(why)) {
            JButton clean = new JButton(tr("disk.action.clean"));
            clean.addActionListener(e -> fix.freeSpace.accept(SwingUtilities.getWindowAncestor(panel)));
            row.add(clean);
            first = clean;
        }
        if (fix.open != null) {
            JButton open = new JButton(fix.openText);
            open.addActionListener(e -> fix.open.accept(SwingUtilities.getWindowAncestor(panel)));
            row.add(open);
            if (first == null) first = open;
        }
        if (fix.retry != null) {
            JButton retry = new JButton(tr("launcher.updateFailedServer.retry"));
            retry.addActionListener(e -> {
                Window w = SwingUtilities.getWindowAncestor(panel);
                if (w != null) w.dispose();
                fix.retry.run();
            });
            if (row.getComponentCount() > 0) row.add(Box.createHorizontalStrut(8));
            row.add(retry);
            if (first == null && com.gummer.launcher.crash.ErrorExplainer.retryHelps(why)) first = retry;
        }
        if (fix.helper != null) {
            JButton helper = new JButton(tr("crash.action.helper"));
            helper.addActionListener(e -> {
                Window w = SwingUtilities.getWindowAncestor(panel);
                if (w != null) w.dispose();
                fix.helper.run();
            });
            if (row.getComponentCount() > 0) row.add(Box.createHorizontalStrut(8));
            row.add(helper);
        }
        if (first != null) {
            row.putClientProperty("gc.primary", first);
            first.putClientProperty("FlatLaf.style", "background: $Button.default.background; foreground: $Button.default.foreground;"
                    + " borderColor: $Button.default.borderColor; hoverBackground: $Button.default.hoverBackground");
        }
        if (row.getComponentCount() == 0) return access;
        if (access == null) return row;
        JPanel box = new JPanel(new BorderLayout(0, 8));
        box.putClientProperty("gc.primary", row.getClientProperty("gc.primary"));
        box.setOpaque(false);
        box.add(access, BorderLayout.NORTH);
        box.add(row, BorderLayout.SOUTH);
        return box;
    }

    /**
     * 08.12.2026 (тікети #245, #293, #313): антивірус не дає запускати програми. Теки, які треба додати в його винятки,
     * «Скопіювати теки» і «Відкрити «Безпеку Windows»» (сторінка захисту від вірусів, з неї відкривається і сторонній антивірус).
     * Лаунчер нічого в антивірусі не змінює і блокування не обходить.
     */
    private static JPanel runBlockedPanel() {
        if (com.skcraft.launcher.util.Environment.detectPlatform() != com.skcraft.launcher.util.Platform.WINDOWS) return null;
        final String paths = String.join("\n", com.gummer.launcher.util.WindowsSecurityInfo.folders(com.gummer.launcher.crash.CrashDialog.launcher));
        JPanel box = new JPanel(new BorderLayout(0, 8));
        box.setOpaque(false);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        if (!paths.isEmpty()) {
            JTextArea area = new JTextArea(paths);
            area.setFont(new JLabel().getFont());
            area.setEditable(false);
            area.setComponentPopupMenu(TextFieldPopupMenu.INSTANCE);
            area.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
            box.add(area, BorderLayout.NORTH);
            final JButton copy = new JButton(tr("errors.runBlocked.copy"));
            copy.addActionListener(e -> {
                setClipboard(paths);
                copy.setText(tr("friends.copied"));
            });
            row.add(copy);
            row.add(Box.createHorizontalStrut(8));
        }
        final JButton security = new JButton(tr("errors.runBlocked.security"));
        security.addActionListener(e -> {
            try {
                java.awt.Desktop.getDesktop().browse(new java.net.URI("windowsdefender://threat"));
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(security, tr("errors.runBlocked.manual"), tr("errorTitle"), JOptionPane.INFORMATION_MESSAGE);
            }
        });
        row.add(security);
        box.add(row, BorderLayout.SOUTH);
        return box;
    }

    /**
     * 27.11.2026: «Відкрити захист Windows» (сторінка «Захист від програм-вимагачів», там «Дозволити програму через
     * контрольований доступ до папок») і «Перевстановити до нової теки» (перенести дані лаунчера з «Документів»).
     */
    private static JPanel accessButtons(final Component parent, String why) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        // 08.12.2026 (тікет #307): OneDrive не дав файл: захист від програм-вимагачів тут ні до чого, лише перенесення
        // 09.12.2026: і без неї, коли реєстр каже, що «Контрольований доступ до папок» вимкнено (кнопка нічого б не дала)
        if (com.skcraft.launcher.util.Environment.detectPlatform() == com.skcraft.launcher.util.Platform.WINDOWS && !"cloud".equals(why)
                && !Boolean.FALSE.equals(com.gummer.launcher.util.WindowsSecurityInfo.cfaEnabled())) {
            JButton protect = new JButton(tr("crash.action.windowsProtection"));
            protect.setToolTipText(tr("errors.access.protectTip"));
            protect.addActionListener(e -> {
                try {
                    java.awt.Desktop.getDesktop().browse(new java.net.URI("windowsdefender://ransomwareprotection"));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(protect, tr("crash.windowsProtectionManual"), tr("errorTitle"), JOptionPane.INFORMATION_MESSAGE);
                }
            });
            row.add(protect);
        }
        final com.skcraft.launcher.Launcher launcher = com.gummer.launcher.crash.CrashDialog.launcher;
        // 09.12.2026: перенесення лише туди, куди писати справді можна і де лаунчер зможе перемкнутись (DataDirCheck.safeTarget)
        if (launcher != null && com.gummer.launcher.util.DataDirCheck.safeTarget(launcher) != null) {
            JButton move = new JButton(tr("datadir.moveButton"));
            move.setToolTipText(tr("errors.access.moveTip"));
            move.addActionListener(e -> {
                Window w = SwingUtilities.getWindowAncestor(move);
                if (w != null) w.dispose();
                com.gummer.launcher.util.DataDirCheck.offerMove(parent instanceof Window ? (Window) parent
                        : parent != null ? SwingUtilities.getWindowAncestor(parent) : null, launcher, false);
            });
            if (row.getComponentCount() > 0) row.add(Box.createHorizontalStrut(8));
            row.add(move);
        }
        return row.getComponentCount() > 0 ? row : null;
    }

    /**
     * Show a message dialog using
     * {@link javax.swing.JOptionPane#showMessageDialog(java.awt.Component, Object, String, int)}.
     *
     * <p>The dialog will be shown from the Event Dispatch Thread, regardless of the
     * thread it is called from. In either case, the method will block until the
     * user has closed the dialog (or dialog creation fails for whatever reason).</p>
     *
     * @param parentComponent the frame from which the dialog is displayed, otherwise
     *                        null to use the default frame
     * @param message the message to display
     * @param title the title string for the dialog
     * @param messageType see {@link javax.swing.JOptionPane#showMessageDialog(java.awt.Component, Object, String, int)}
     *                    for available message types
     */
    @SneakyThrows
    public static void showMessageDialog(final Component parentComponent,
                                         @NonNull final String message,
                                         @NonNull final String title,
                                         final String detailsText,
                                         final int messageType) {

        if (SwingUtilities.isEventDispatchThread()) {
            String htmlMessage = htmlWrap(message);

            if (messageType == 0 && detailsText != null) {
                htmlMessage = "<html><div style=\"width: 520px\">" + SharedLocale.tr("errors.reportErrorPreface1") + htmlEscape(message);
            }

            JPanel panel = new JPanel(new BorderLayout(0, detailsText != null ? 20 : 0));

            // Add the main message
            panel.add(new JLabel(htmlMessage), BorderLayout.NORTH);

            // Add the extra details
            if (detailsText != null) {
                //JTextArea textArea = new JTextArea(SharedLocale.tr("errors.reportErrorPreface") + detailsText);
                String extra_env_info = String.format("APP: v@version@ (%s/%s)\nJVM: v%s (%s/%s/%s/%s)\n%s\n",
                        System.getProperty("os.name"),
                        System.getProperty("os.arch"),
                        System.getProperty("java.specification.version"),
                        System.getProperty("java.runtime.version"),
                        System.getProperty("java.version.date"),
                        System.getProperty("java.vm.vendor"),
                        System.getProperty("java.vm.name"),
                        SwingHelper.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath()
                );
                JTextArea textArea = new JTextArea(extra_env_info + detailsText);
                JLabel tempLabel = new JLabel();
                textArea.setFont(tempLabel.getFont());
                textArea.setBackground(tempLabel.getBackground());
                textArea.setTabSize(2);
                textArea.setEditable(false);
                textArea.setComponentPopupMenu(TextFieldPopupMenu.INSTANCE);

                JScrollPane scrollPane = new JScrollPane(textArea);
                //scrollPane.setPreferredSize(new Dimension(350, 120));
                if (messageType == 0) {
                    scrollPane.setPreferredSize(new Dimension(650, 420));
                } else {
                    scrollPane.setPreferredSize(new Dimension(350, 120));
                }
                panel.add(scrollPane, BorderLayout.CENTER);
            }

            if (messageType == JOptionPane.ERROR_MESSAGE && shouldSuggestNewLauncher()) {
                JPanel south = new JPanel(new BorderLayout());
                south.setOpaque(false);
                south.setBorder(BorderFactory.createEmptyBorder(16, 0, 0, 0));
                south.add(createNewLauncherHint(), BorderLayout.CENTER);
                panel.add(south, BorderLayout.SOUTH);
            }

            JOptionPane.showMessageDialog(
                    parentComponent, panel, title, messageType);
        } else {
            // Call method again from the Event Dispatch Thread
            try {
                SwingUtilities.invokeAndWait(new Runnable() {
                    @Override
                    public void run() {
                        showMessageDialog(
                                parentComponent, message, title,
                                detailsText, messageType);
                    }
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /**
     * Asks the user a binary yes or no question.
     *
     * @param parentComponent the component
     * @param message the message to display
     * @param title the title string for the dialog
     * @return whether 'yes' was selected
     */
    public static boolean confirmDialog(final Component parentComponent,
                                        @NonNull final String message,
                                        @NonNull final String title) {
        Object[] dialog_options = {SharedLocale.tr("dialogYes"), SharedLocale.tr("dialogNo")};
        if (SwingUtilities.isEventDispatchThread()) {
            return JOptionPane.showOptionDialog(
                    parentComponent, message, title, JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, dialog_options, dialog_options[0]) ==
                    JOptionPane.YES_OPTION;
        } else {
            // Use an AtomicBoolean to pass the result back from the
            // Event Dispatcher Thread
            final AtomicBoolean yesSelected = new AtomicBoolean();

            try {
                SwingUtilities.invokeAndWait(new Runnable() {
                    @Override
                    public void run() {
                        yesSelected.set(confirmDialog(parentComponent, message, title));
                    }
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                throw new RuntimeException(e);
            }

            return yesSelected.get();
        }
    }

    /**
     * Equalize the width of the given components.
     *
     * @param component component
     */
    public static void equalWidth(Component ... component) {
        double widest = 0;
        for (Component comp : component) {
            Dimension dim = comp.getPreferredSize();
            if (dim.getWidth() > widest) {
                widest = dim.getWidth();
            }
        }

        for (Component comp : component) {
            Dimension dim = comp.getPreferredSize();
            comp.setPreferredSize(new Dimension((int) widest, (int) dim.getHeight()));
        }
    }

    /**
     * Remove all the opaqueness of the given components and child components.
     *
     * @param components list of components
     */
    public static void removeOpaqueness(@NonNull Component ... components) {
        for (Component component : components) {
            if (component instanceof JComponent) {
                JComponent jComponent = (JComponent) component;
                jComponent.setOpaque(false);
                removeOpaqueness(jComponent.getComponents());
            }
        }
    }

    public static Image createImage(Class<?> clazz, String name) {
        URL resource = clazz.getResource(name);
        if (resource != null) {
            return Toolkit.getDefaultToolkit().createImage(resource);
        } else {
            log.log(Level.WARNING, "Failed to read image from resource: " + name);
            return null;
        }
    }

    public static Icon createIcon(Class<?> clazz, String name) {
        Image image = createImage(clazz, name);
        if (image != null) {
            return new ImageIcon(image);
        } else {
            return new EmptyIcon(16, 16);
        }
    }

    public static Icon createIcon(Class<?> clazz, String name, int width, int height) {
        Image image = createImage(clazz, name);
        if (image != null) {
            return new ImageIcon(image.getScaledInstance(width, height, Image.SCALE_SMOOTH));
        } else {
            return new EmptyIcon(width, height);
        }
    }

    public static BufferedImage readBufferedImage(Class<?> clazz, String path) {
        InputStream in = null;
        try {
            in = clazz.getResourceAsStream(path);
            if (in != null) {
                return ImageIO.read(in);
            }
        } catch (IOException e) {
        } finally {
            closeQuietly(in);
        }
        return null;
    }

    public static void setFrameIcon(JFrame frame, Class<?> clazz, String path) {
        BufferedImage image = readBufferedImage(clazz, path);
        if (image != null) {
            frame.setIconImage(image);
        }
    }

    /**
     * Focus a component.
     *
     * <p>The focus call happens in {@link javax.swing.SwingUtilities#invokeLater(Runnable)}.</p>
     *
     * @param component the component
     */
    public static void focusLater(@NonNull final Component component) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (component instanceof JTextComponent) {
                    ((JTextComponent) component).selectAll();
                }
                component.requestFocusInWindow();
            }
        });
    }

    public static void flattenJSplitPane(JSplitPane splitPane) {
        splitPane.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        BasicSplitPaneUI flatDividerSplitPaneUI = new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                return new BasicSplitPaneDivider(this) {
                    @Override
                    public void setBorder(Border b) {
                    }
                };
            }
        };
        splitPane.setUI(flatDividerSplitPaneUI);
        splitPane.setBorder(null);
    }

    public static void addErrorDialogCallback(final Window owner, ListenableFuture<?> future) {
        addErrorDialogCallback(owner, future, null);
    }

    /** {@code own}: true, якщо цю помилку вже показано своїм вікном. Викликається в потоці інтерфейсу. */
    public static void addErrorDialogCallback(final Window owner, ListenableFuture<?> future,
                                              final java.util.function.Predicate<Throwable> own) {
        Futures.addCallback(future, new FutureCallback<Object>() {
            @Override
            public void onSuccess(Object result) {
            }

            @Override
            public void onFailure(Throwable t) {
                if (t instanceof InterruptedException || t instanceof CancellationException) {
                    return;
                }
                if (own != null && own.test(t)) return;

                String message;
                if (t instanceof LauncherException) {
                    message = t.getLocalizedMessage();
                    t = t.getCause();
                } else {
                    message = t.getLocalizedMessage();
                    if (message == null) {
                        message = SharedLocale.tr("errors.genericError");
                    }
                }
                log.log(Level.WARNING, "Task failed", t);
                SwingHelper.showErrorDialog(owner, message, SharedLocale.tr("errorTitle"), t);
            }
        }, SwingExecutor.INSTANCE);
    }

    public static Component alignTabbedPane(Component component) {
        JPanel container = new JPanel();
        container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));
        container.add(component);
        container.add(new Box.Filler(new Dimension(0, 0), new Dimension(0, 10000), new Dimension(0, 10000)));
        SwingHelper.removeOpaqueness(container);
        return container;
    }

    public static void setTextAndResetCaret(JTextComponent component, String text) {
        component.setText(text);
        component.setCaretPosition(0);
    }

    public static JScrollPane wrapScrollPane(Component component) {
        JScrollPane scrollPane = new JScrollPane(component);
        scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        return scrollPane;
    }

    public static String listToLines(List<String> lines) {
        return SwingHelper.NEW_LINE_JOINER.join(lines);
    }

    public static List<String> linesToList(String text) {
        String[] tokens = text.replace("\r", "\n").split("\n");
        List<String> values = Lists.newArrayList();
        for (String token : tokens) {
            String value = token.trim();
            if (!value.isEmpty()) {
                values.add(value);
            }
        }
        return values;
    }

    public static void addActionListeners(AbstractButton button, ActionListener[] listeners) {
        for (ActionListener listener : listeners) {
            button.addActionListener(listener);
        }
    }

    public static boolean setLookAndFeel(String lookAndFeel) {
        try {
            UIManager.setLookAndFeel(lookAndFeel);
            return true;
        } catch (Exception e) {
            log.log(Level.WARNING, "Failed to set look and feel to " + lookAndFeel, e);
            return false;
        }
    }

    public static void setSwingProperties(String appName) {
        UIManager.getDefaults().put("SplitPane.border", BorderFactory.createEmptyBorder());
        System.setProperty("com.apple.mrj.application.apple.menu.about.name", appName);
        System.setProperty("apple.laf.useScreenMenuBar", "true");
    }

}
