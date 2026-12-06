/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.shared.BootstrapConfig;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.logging.Level;

/**
 * 20.11.2026 (тікет #88, власник: «можна якось "помічником" зафіксити цю проблему з вандрайвом?»): тека даних, з якої
 * гра не може запуститись. Лише Windows.
 *
 * <p><b>Що ловимо:</b> шлях з літерами, яких немає в кодовій сторінці Windows для програм ({@code sun.jnu.encoding},
 * наприклад «Документи» при Cp1252). Java отримує такий шлях з «?» замість літер і не знаходить файли, гра закривається
 * з кодом 1 ще до першого рядка логу. Так у гравця з тікета #88: {@code OneDrive\?????????\GummerCraft} у лозі лаунчера.
 * Сам OneDrive (Документи в OneDrive з латинськими літерами) гру не ламає, тож його не чіпаємо.</p>
 *
 * <p><b>Коли:</b> лише після справжнього вильоту ({@code CrashAnalyzer.badLettersPath}, кнопка у вікні вильоту), не перед
 * кожним запуском (власник: «змушувати міняти теку з документів в appdata я б не дуже хотів без нагальної потреби»).
 * Гравці, у яких гра з Документів іде, цього ніколи не побачать.</p>
 *
 * <p><b>Перехід</b> ({@link #offerMove}): з 05.12.2026 повне перенесення ({@link DataDirMoveUi#moveTo}) на безпечну
 * ({@code %LOCALAPPDATA%\GummerCraft\data} поруч з установкою лаунчера, якщо шлях підходить, інакше
 * {@code C:\GummerCraft}): усі збірки, світи, Java, акаунт, налаштування, з розміром, поступом, «Скасувати», відкатом і
 * перезапуском. До того лише дрібні файли гравця і нова тека, а модпаки і свої збірки лишались у старій теці (лаунчер
 * відкривався без них). Портативний лаунчер (тека не з {@code bootstrap.yml}) не чіпається: лише порада.</p>
 */
@Log
public final class DataDirCheck {

    /** Дрібні файли гравця, які переносяться в нову теку (решту лаунчер докачає). */
    static final String[] CARRY = {"accounts.dat", "config.json", "launcher-ui.json", "stats-id.txt", "support.json",
            "game-prefs.json", "news-cache.json", "packages_cache.json"};

    private DataDirCheck() {
    }

    /** Чи Windows передасть цей шлях Java без втрат (кодова сторінка для програм не Unicode). */
    public static boolean encodable(String path) {
        try {
            String enc = System.getProperty("sun.jnu.encoding");
            if (enc == null || enc.isEmpty()) return true;
            return Charset.forName(enc).newEncoder().canEncode(path);
        } catch (RuntimeException e) {
            return true; // невідома кодова сторінка: не вигадуємо
        }
    }

    /**
     * 06.12.2026 (гравець переніс гру в «D:\Gummercraft Minecraft 06.12.2026 3;29 16,6MB», бо Windows не дає двокрапку в
     * назві, і гра падала з «Error occurred during initialization of VM»): знак, з яким Java з цієї теки не запуститься,
     * або null. Крапка з комою (на Linux і macOS двокрапка) розділяє шляхи у списках Java: і її власний шлях до своїх
     * бібліотек ({@code jimage.dll}), і classpath гри ріжуться на ній навпіл. Перевірено: java.exe з теки «a;b» не
     * стартує. Знак оклику ламає адреси файлів усередині jar ({@code jar:file:...!/}), моди і Forge з такої теки не
     * знаходять свої файли.
     */
    public static String badChar(String path) {
        if (path == null) return null;
        if (path.indexOf(File.pathSeparatorChar) >= 0) return String.valueOf(File.pathSeparatorChar);
        if (path.indexOf('!') >= 0) return "!";
        return null;
    }

    /** OneDrive: сам по собі не причина, але нову теку туди не ставимо. */
    static boolean inOneDrive(String path) {
        String p = path.toLowerCase(Locale.ROOT).replace('/', '\\');
        if (p.contains("\\onedrive\\") || p.endsWith("\\onedrive") || p.contains("\\onedrive - ")) return true;
        for (String env : new String[]{"OneDrive", "OneDriveConsumer", "OneDriveCommercial"}) {
            String v = System.getenv(env);
            if (v == null || v.trim().isEmpty()) continue;
            String root = new File(v.trim()).getAbsolutePath().toLowerCase(Locale.ROOT);
            if (p.equals(root) || p.startsWith(root + "\\")) return true;
        }
        return false;
    }

    /** Безпечна тека для даних або null, якщо такої не знайшлось. Нічого не створює. */
    static File safeDir() {
        String local = System.getenv("LOCALAPPDATA");
        if (local != null && !local.trim().isEmpty()) {
            File data = new File(local.trim(), "GummerCraft" + File.separator + "data");
            if (usable(data)) return data;
        }
        String drive = System.getenv("SystemDrive");
        if (drive == null || !drive.matches("[A-Za-z]:")) drive = "C:";
        File root = new File(drive + File.separator + "GummerCraft");
        if (usable(root)) return root;
        return null;
    }

    /** Без запису на диск: чи підходить шлях і чи тека (або найближча наявна батьківська) наша і доступна. */
    static boolean usable(File dir) {
        String path = dir.getAbsolutePath();
        if (!encodable(path) || badChar(path) != null || inOneDrive(path)) return false;
        if (dir.isDirectory()) {
            String[] names = dir.list();
            // чужа непорожня тека: не наша (немає config.json чи instances) - не беремо
            if (names != null && names.length > 0 && !new File(dir, "config.json").isFile() && !new File(dir, "instances").isDirectory()) {
                return false;
            }
            return Files.isWritable(dir.toPath());
        }
        if (dir.exists()) return false; // файл з такою назвою
        File parent = dir.getAbsoluteFile().getParentFile();
        while (parent != null && !parent.exists()) parent = parent.getParentFile();
        return parent != null && parent.isDirectory();
    }

    /**
     * 04.12.2026 (тікет #214): на старті (потік інтерфейсу) перевірити, що в теку даних можна писати. «Контрольований доступ
     * до папок» Windows мовчки не дає створити теку в «Документах», Java потім пише лише «The system cannot find the path
     * specified», налаштування не зберігаються, а збірки «не встановлено». Тоді одразу вікно доступу (ErrorExplainer
     * «access») з кнопками «Відкрити захист Windows» і «Перевстановити до нової теки».
     */
    public static void warnIfNotWritable(Window owner, Launcher launcher) {
        File base = launcher.getBaseDir();
        if (writable(base)) return;
        log.warning("Data dir is not writable: " + base);
        com.gummer.launcher.crash.CrashDialog.launcher = launcher;
        com.skcraft.launcher.swing.SwingHelper.showErrorDialog(owner, SharedLocale.tr("datadir.notWritable", base.getAbsolutePath()),
                SharedLocale.tr("errorTitle"), new java.nio.file.AccessDeniedException(base.getAbsolutePath()));
    }

    /** Тека є (чи створилась) і в неї записується тимчасовий файл. */
    static boolean writable(File dir) {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return false;
        try {
            File probe = File.createTempFile(".write-check", ".tmp", dir);
            if (!probe.delete()) probe.deleteOnExit();
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    /** З вікна вильоту «шлях з літерами, яких Java не бачить» (потік інтерфейсу). */
    public static void offerMove(Window owner, Launcher launcher) {
        offerMove(owner, launcher, true);
    }

    /**
     * Перенести гру на безпечну теку. 05.12.2026: повним перенесенням ({@link DataDirMoveUi#moveTo}: усі збірки, світи,
     * Java, акаунт, з розміром, поступом, «Скасувати» і відкатом). Раніше тут перемикалась лише тека з акаунтом і
     * налаштуваннями, а модпаки і свої збірки гравця лишались у старій теці: лаунчер відкривався без них.
     *
     * @param badLetters true: з вікна вильоту (пояснення про літери в шляху); false: з вікна «Windows не дає писати в
     *                   теку» (пояснення вже у ньому)
     */
    public static void offerMove(Window owner, Launcher launcher, boolean badLetters) {
        final File base = launcher.getBaseDir();
        File configured = DataDirMoveUi.configuredDir();
        boolean viaBootstrap = configured != null && configured.getAbsoluteFile().equals(base.getAbsoluteFile());
        File target = viaBootstrap ? safeDir() : null;
        String why = badLetters ? SharedLocale.tr("datadir.badLetters", base.getAbsolutePath()) : null;
        if (target != null) {
            DataDirMoveUi.moveTo(owner, launcher, target, why);
            return;
        }

        String what = SharedLocale.tr("datadir.manual");
        JTextArea text = new JTextArea(why == null ? what : why + "\n\n" + what);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setEditable(false);
        text.setOpaque(false);
        text.setBorder(null);
        text.setFont(UIManager.getFont("Label.font"));
        text.setSize(new Dimension(460, 10));
        text.setPreferredSize(new Dimension(460, text.getPreferredSize().height));

        JOptionPane.showMessageDialog(owner, text, SharedLocale.tr("datadir.title"), JOptionPane.WARNING_MESSAGE);
    }
}
