/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.LauncherException;

import javax.net.ssl.SSLException;
import java.io.File;
import java.io.FileNotFoundException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.util.Locale;

/**
 * Людське пояснення помилки лаунчера (з 1.32): за ланцюжком винятків визначає типову причину (немає інтернету,
 * антивірус перехоплює HTTPS, немає місця, файл зайнятий) і повертає ключ тексту в lang ({@code errors.why.<key>}).
 * null: причина невідома, лишається текст самої помилки.
 */
public final class ErrorExplainer {

    private static final java.util.regex.Pattern RUN_DENIED = java.util.regex.Pattern.compile("error=5(?![0-9])");

    private ErrorExplainer() {
    }

    public static String explain(Throwable t) {
        // 29.12.2026 (тікет #745): годинник ПК відставав на 17 годин, сертифікат для нього «ще не діє», і лаунчер звинувачував
        // антивірус. Справжня причина лежить на дні ланцюжка, під SSLException, тому шукається до решти
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof java.security.cert.CertificateNotYetValidException || c instanceof java.security.cert.CertificateExpiredException) {
                return "clock";
            }
        }
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            String m = String.valueOf(c.getMessage()).toLowerCase(Locale.ROOT);
            // 19.11.2026: перевірка місця до завантаження знає, скільки треба і скільки є
            if (c instanceof com.gummer.launcher.install.DiskSpaceException) {
                return "diskNeed";
            }
            // 27.11.2026 (тікети #134, #138): Windows не дав поставити Java; лаунчер уже перемкнув теку Java чи ні
            if (c instanceof com.gummer.launcher.install.JavaBlockedException) {
                return ((com.gummer.launcher.install.JavaBlockedException) c).moved ? "javaMoved" : "javaBlocked";
            }
            // 19.11.2026 (власник: «Антивірус заблокував файл. -- го»): Windows прямо каже, що антивірус заблокував
            // файл (ERROR_VIRUS_INFECTED 225, ERROR_VIRUS_DELETED 226): при записі, відкритті чи запуску Java
            // («CreateProcess error=225»). Лише за цими текстами, без вгадування за зниклими файлами
            if (m.contains("error=225") || m.contains("error=226") || m.contains("contains a virus")
                    || m.contains("potentially unwanted software") || m.contains("містить вірус")
                    || m.contains("потенційно небажане")) {
                return "virus";
            }
            // 05.12.2026 (тікет #245): «Cannot run program ...\java: CreateProcess error=5, Access is denied». У того гравця
            // так само не запускались C:\WINDOWS\System32\reg.exe і powershell: антивірус (360 Total Security) не дає
            // лаунчеру запускати жодних програм. Це не запис файлу і не тека: перенесення даних не допоможе
            // 08.12.2026: саме код 5, а не 50-59 чи 577 (інші причини). Заборона самої Windows (захист від експлойтів) дає
            // 367, Захисник 225, групова політика 1260, тож 5 це майже завжди сторонній антивірус
            if (m.contains("cannot run program") && RUN_DENIED.matcher(m).find()) {
                return "runBlocked";
            }
            if (m.contains("not enough space") || m.contains("no space left") || m.contains("disk full")) {
                return "disk";
            }
            // 08.12.2026 (тікети #182, #305): адресу не знайшов DNS. Браузер при цьому часто працює (Chrome і Edge мають свій
            // захищений DNS), тож «Немає інтернету» гравець не сприймає: окремий текст з назвою хоста і порадами про DNS
            if (c instanceof UnknownHostException) {
                return "dns";
            }
            if (c instanceof NoRouteToHostException) {
                return "offline";
            }
            if (c instanceof ConnectException || c instanceof SocketTimeoutException
                    || m.contains("connection reset") || m.contains("timed out")) {
                return "network";
            }
            if (c instanceof SSLException || m.contains("pkix path") || m.contains("unable to find valid certification path")) {
                return "ssl";
            }
            // 08.12.2026 (тікет #307): тека даних в OneDrive, і OneDrive не дав записати файл («Доступ к облачному файлу
            // запрещен», ERROR_CLOUD_FILE_ACCESS_DENIED; «The cloud file provider is not running»). Допомагає перенесення
            // теки даних поза OneDrive, а не винятки антивірусу
            if (m.contains("cloud file") || m.contains("облачн") || m.contains("хмарн")) {
                return "cloud";
            }
            if (c instanceof AccessDeniedException || m.contains("access is denied") || m.contains("відмовлено в доступі")) {
                return "access";
            }
            if (c instanceof FileSystemException && m.contains("used by another process")
                    || m.contains("being used by another process") || m.contains("використовується іншим процесом")) {
                return "locked";
            }
            if (c instanceof FileNotFoundException && m.contains("(access is denied)")) {
                return "access";
            }
            // 04.12.2026 (тікет #214): «Контрольований доступ до папок» мовчки не дає створити теку, і Java пише «The system
            // cannot find the path specified» про файл у ній. Лише коли теки справді немає (запис у неї не вдався)
            if ((c instanceof FileNotFoundException || c instanceof java.nio.file.NoSuchFileException)
                    && (m.contains("cannot find the path specified") || m.contains("не вдається знайти вказаний шлях")
                    || m.contains("не удается найти указанный путь")) && parentMissing(c.getMessage())) {
                return "access";
            }
            // 29.12.2026 (тікет #759): той самий захист для файлу в наявній теці: Windows каже «файл не знайдено» (createLink
            // дає NoSuchFileException без пояснення), і гравець бачив лише два шляхи. Чи пишеться туди, видно з проби
            if ((c instanceof FileNotFoundException || c instanceof java.nio.file.NoSuchFileException) && writeBlocked(c)) {
                return "access";
            }
            // 19.12.2026: обірване завантаження архіву (jar мода, бібліотеки, Java) дає биту структуру zip
            if (m.contains("checksum") || m.contains("hash mismatch") || m.contains("sha1") && m.contains("mismatch")
                    || c instanceof java.util.zip.ZipException && (m.contains("end header") || m.contains("cen header")
                    || m.contains("loc header") || m.contains("zip file is empty") || m.contains("error in opening zip file"))) {
                return "corrupt";
            }
        }
        return null;
    }

    /** Заголовок пояснення. 08.12.2026 (тікет #313): «runBlocked» з назвою антивіруса, якщо вона відома. */
    public static String title(String why) {
        String av = "runBlocked".equals(why) ? com.gummer.launcher.util.WindowsSecurityInfo.otherAntivirus() : null;
        return av != null ? com.skcraft.launcher.util.SharedLocale.tr("errors.why.runBlocked.titleNamed", av)
                : com.skcraft.launcher.util.SharedLocale.tr("errors.why." + why + ".title");
    }

    /** Текст пояснення: для «diskNeed» з числами (скільки треба, скільки вільно, диск), решта як є. */
    public static String text(String why, Throwable t) {
        if ("diskNeed".equals(why)) {
            for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
                if (c instanceof com.gummer.launcher.install.DiskSpaceException) {
                    com.gummer.launcher.install.DiskSpaceException d = (com.gummer.launcher.install.DiskSpaceException) c;
                    String gb = com.skcraft.launcher.util.SharedLocale.tr("settings.danger.gb");
                    String mb = com.skcraft.launcher.util.SharedLocale.tr("settings.danger.mb");
                    return com.skcraft.launcher.util.SharedLocale.tr("errors.why.diskNeed",
                            com.gummer.launcher.install.DiskSpaceException.human(d.getNeed(), gb, mb),
                            com.gummer.launcher.install.DiskSpaceException.human(d.getFree(), gb, mb), d.getDrive());
                }
            }
        }
        if ("javaMoved".equals(why) || "javaBlocked".equals(why)) {
            for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
                if (c instanceof com.gummer.launcher.install.JavaBlockedException) {
                    com.gummer.launcher.install.JavaBlockedException j = (com.gummer.launcher.install.JavaBlockedException) c;
                    return com.skcraft.launcher.util.SharedLocale.tr("errors.why." + why, String.valueOf(j.dir),
                            j.to != null ? String.valueOf(j.to) : "");
                }
            }
        }
        if ("runBlocked".equals(why)) {
            String av = com.gummer.launcher.util.WindowsSecurityInfo.otherAntivirus();
            if (av != null) return com.skcraft.launcher.util.SharedLocale.tr("errors.why.runBlocked.named", av);
        }
        // 29.12.2026 (тікет #759): захист увімкнено за реєстром: точний крок замість «Windows або антивірус»
        if ("access".equals(why) && Boolean.TRUE.equals(com.gummer.launcher.util.WindowsSecurityInfo.cfaEnabled())) {
            return com.skcraft.launcher.util.SharedLocale.tr("errors.why.access.cfa");
        }
        if ("clock".equals(why)) {
            return com.skcraft.launcher.util.SharedLocale.tr("errors.why.clock", now(java.time.ZonedDateTime.now()));
        }
        if ("dns".equals(why)) {
            for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
                if (c instanceof UnknownHostException && c.getMessage() != null) {
                    return com.skcraft.launcher.util.SharedLocale.tr("errors.why.dns", c.getMessage().trim());
                }
            }
            return com.skcraft.launcher.util.SharedLocale.tr("errors.why.dns", "?");
        }
        return com.skcraft.launcher.util.SharedLocale.tr("errors.why." + why);
    }

    /** Дата, час і пояс, як їх бачить цей ПК: гравець одразу помітить, що не так. */
    static String now(java.time.ZonedDateTime t) {
        return t.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm, 'GMT'xxx", Locale.ROOT));
    }

    /** Чи пишеться в теку; тести підставляють своє. */
    static java.util.function.Predicate<File> writable = com.gummer.launcher.util.DataDirCheck::probeWrite;

    /** Файлу немає, і в найближчу наявну теку над ним не пишеться. Корінь диска не рахується: файли туди не дають і без захисту. */
    static boolean writeBlocked(Throwable t) {
        String path = t instanceof java.nio.file.NoSuchFileException ? ((java.nio.file.NoSuchFileException) t).getFile() : t.getMessage();
        if (path == null) return false;
        int cut = path.lastIndexOf(" (");
        if (cut > 0 && path.endsWith(")")) path = path.substring(0, cut);
        File f = new File(path.trim());
        if (!f.isAbsolute() || f.exists()) return false;
        File dir = f.getParentFile();
        while (dir != null && !dir.isDirectory()) dir = dir.getParentFile();
        return dir != null && dir.getParentFile() != null && !writable.test(dir);
    }

    /** «C:\...\instance.json (The system cannot find the path specified)»: чи немає теки, де мав лежати файл. */
    static boolean parentMissing(String message) {
        if (message == null) return false;
        int cut = message.indexOf(" (");
        String path = cut > 0 ? message.substring(0, cut) : message;
        File parent = new File(path.trim()).getParentFile();
        return parent != null && parent.isAbsolute() && !parent.isDirectory();
    }

    /** 27.11.2026: причини, де Windows чи антивірус не дає доступу до файлів: у вікні кнопки захисту Windows і перенесення. */
    public static boolean isAccess(String why) {
        return "access".equals(why) || "javaMoved".equals(why) || "javaBlocked".equals(why) || "cloud".equals(why);
    }

    /**
     * 19.12.2026 (гаммер: помилки встановлення «взагалі не доходять до вікна вильоту і Помічника», «кнопки там немає»):
     * чи допоможе «Спробувати ще раз» без інших дій гравця. Мережа, зайнятий чи битий файл, невідома причина (null).
     * Не допоможе, доки гравець не звільнить місце чи не дасть доступ: там спершу своя кнопка.
     */
    public static boolean retryHelps(String why) {
        return why == null || "offline".equals(why) || "dns".equals(why) || "network".equals(why) || "locked".equals(why)
                || "corrupt".equals(why) || "ssl".equals(why) || "clock".equals(why);
    }

    /** 19.12.2026: місце на диску: кнопка «Звільнити місце». */
    public static boolean isDisk(String why) {
        return "disk".equals(why) || "diskNeed".equals(why);
    }

    /** Чи є в повідомленні вже людський текст від лаунчера (LauncherException), тоді пояснення не потрібне. */
    public static boolean isHumanMessage(Throwable t) {
        return t instanceof LauncherException;
    }
}
