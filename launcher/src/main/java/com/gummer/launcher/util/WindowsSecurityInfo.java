/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import lombok.extern.java.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 27.11.2026 (тікети #134, #138, власник: «Діагностика в логах для підтримки»): які антивіруси стоять і чи увімкнено
 * «Контрольований доступ до папок» (захист Windows від програм-вимагачів). З цим одразу видно, хто не дав лаунчеру
 * доступу до «Документів», без розпитувань гравця. Читається через PowerShell без прав адміністратора
 * ({@code root/SecurityCenter2 AntiVirusProduct}, {@code Get-MpPreference}). Лише на Windows, лише коли треба (звернення
 * в підтримку, помилка встановлення Java), не частіше разу за запуск лаунчера; до 8 секунд, інакше «невідомо».
 *
 * <p>08.12.2026 (тікети #245, #293, #313): антивірус, який не дає лаунчеру запускати програми, не дає і PowerShell, тож
 * саме тоді тут було «?». Запасний шлях: список антивірусів Центру безпеки з реєстру, лише читання, без жодного процесу.</p>
 */
@Log
public final class WindowsSecurityInfo {

    private static volatile String cached;

    private WindowsSecurityInfo() {
    }

    /** Рядки для system.txt і логу: «Антивіруси: ...», «Контрольований доступ до папок: ...». Не Windows: порожньо. */
    public static String lines() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return "";
        String c = cached;
        if (c != null) return c;
        String av = "?";
        String cfa = "?";
        try {
            String script = "$ErrorActionPreference='SilentlyContinue';[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
                    + "$a=(Get-CimInstance -Namespace root/SecurityCenter2 -ClassName AntiVirusProduct | ForEach-Object { $_.displayName }) -join ', ';"
                    + "$c=(Get-MpPreference).EnableControlledFolderAccess;"
                    + "Write-Output ('AV=' + $a); Write-Output ('CFA=' + $c)";
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script)
                    .redirectErrorStream(true).start();
            p.getOutputStream().close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            final InputStream in = p.getInputStream();
            Thread reader = new Thread(() -> {
                byte[] buf = new byte[4096];
                int n;
                try {
                    while ((n = in.read(buf)) > 0) {
                        synchronized (out) {
                            out.write(buf, 0, n);
                        }
                    }
                } catch (Exception ignored) {
                    // процес закрито
                }
            }, "windows-security-info");
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(8, TimeUnit.SECONDS)) p.destroyForcibly();
            reader.join(1000);
            String text;
            synchronized (out) {
                text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
            for (String line : text.split("\\r?\\n")) {
                line = line.trim();
                if (line.startsWith("AV=")) av = line.substring(3).isEmpty() ? "-" : line.substring(3);
                if (line.startsWith("CFA=")) cfa = cfaText(line.substring(4));
            }
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.info("Windows security info unavailable: " + e);
        }
        if ("?".equals(av)) {
            java.util.List<String> names = antiviruses();
            if (!names.isEmpty()) av = String.join(", ", names);
        }
        if ("?".equals(cfa)) cfa = cfaFromRegistry();
        String res = "Антивіруси: " + av + "\nКонтрольований доступ до папок: " + cfa + "\n";
        if (!"?".equals(av) || !"?".equals(cfa)) cached = res;
        return res;
    }

    private static final String AV_KEY = "SOFTWARE\\Microsoft\\Security Center\\Provider\\Av";
    private static final String CFA_KEY = "SOFTWARE\\Microsoft\\Windows Defender\\Windows Defender Exploit Guard\\Controlled Folder Access";

    /** Антивіруси, які знає Центр безпеки Windows, з реєстру (миттєво, можна з потоку інтерфейсу). Не вдалось: порожньо. */
    public static java.util.List<String> antiviruses() {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (!System.getProperty("os.name", "").startsWith("Windows")) return new java.util.ArrayList<String>();
        try {
            int wow = com.sun.jna.platform.win32.WinNT.KEY_WOW64_64KEY;
            com.sun.jna.platform.win32.WinReg.HKEY root = com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE;
            for (String id : com.sun.jna.platform.win32.Advapi32Util.registryGetKeys(root, AV_KEY, wow)) {
                try {
                    String name = com.sun.jna.platform.win32.Advapi32Util.registryGetStringValue(root, AV_KEY + "\\" + id, "DISPLAYNAME", wow);
                    if (name != null && !name.trim().isEmpty()) out.add(name.trim());
                } catch (RuntimeException ignored) {
                    // запис без назви: наступний
                }
            }
        } catch (Throwable t) {
            log.info("Antivirus list from the registry unavailable: " + t);
        }
        return new java.util.ArrayList<String>(out);
    }

    /**
     * Антивірус, крім вбудованого Захисника Windows (той є завжди і на блокування запуску дає інший код, 225), або null:
     * невідомо, їх кілька чи є лише Захисник.
     */
    public static String otherAntivirus() {
        return otherAntivirus(antiviruses());
    }

    static String otherAntivirus(java.util.List<String> names) {
        String found = null;
        for (String n : names) {
            if (n.toLowerCase(java.util.Locale.ROOT).contains("defender")) continue;
            if (found != null) return null;
            found = n;
        }
        return found;
    }

    private static final String CFA_POLICY_KEY = "SOFTWARE\\Policies\\Microsoft\\Windows Defender\\Windows Defender Exploit Guard\\Controlled Folder Access";

    /**
     * 09.12.2026: чи «Контрольований доступ до папок» справді блокує (значення 1; 2 і 4 лише аудит, 3 лише диски). З
     * реєстру, миттєво, без PowerShell; групова політика має перевагу. null: невідомо (немає значення, не Windows, інший
     * антивірус замість Захисника, реєстр не прочитався).
     */
    public static Boolean cfaEnabled() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return null;
        String test = System.getProperty("gummer.test.cfa"); // проби: 1 / 0
        if (test != null && !test.isEmpty()) return "1".equals(test.trim());
        try {
            int wow = com.sun.jna.platform.win32.WinNT.KEY_WOW64_64KEY;
            com.sun.jna.platform.win32.WinReg.HKEY root = com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE;
            for (String key : new String[]{CFA_POLICY_KEY, CFA_KEY}) {
                if (!com.sun.jna.platform.win32.Advapi32Util.registryKeyExists(root, key, wow)) continue;
                if (!com.sun.jna.platform.win32.Advapi32Util.registryValueExists(root, key, "EnableControlledFolderAccess", wow)) continue;
                return com.sun.jna.platform.win32.Advapi32Util.registryGetIntValue(root, key, "EnableControlledFolderAccess", wow) == 1;
            }
        } catch (Throwable t) {
            log.info("Controlled folder access state unavailable: " + t);
        }
        return null;
    }

    private static String cfaFromRegistry() {
        try {
            int wow = com.sun.jna.platform.win32.WinNT.KEY_WOW64_64KEY;
            com.sun.jna.platform.win32.WinReg.HKEY root = com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE;
            if (!com.sun.jna.platform.win32.Advapi32Util.registryValueExists(root, CFA_KEY, "EnableControlledFolderAccess", wow)) return "?";
            return cfaText(String.valueOf(com.sun.jna.platform.win32.Advapi32Util.registryGetIntValue(root, CFA_KEY,
                    "EnableControlledFolderAccess", wow)));
        } catch (Throwable t) {
            return "?";
        }
    }

    /**
     * Теки для винятків антивіруса: установка лаунчера (exe і його Java), дані лаунчера, Java гри, якщо вона окремо.
     * Вкладені одна в одну не повторюються.
     */
    public static java.util.List<String> folders(com.skcraft.launcher.Launcher launcher) {
        java.util.List<java.io.File> all = new java.util.ArrayList<java.io.File>();
        java.io.File home = new java.io.File(System.getProperty("java.home", ""));
        // вбудована Java: <установка>/app/jre, портативний лаунчер: <тека>/jre; чужа Java з Program Files сюди не йде
        if (home.getName().equalsIgnoreCase("jre") && home.getParentFile() != null
                && new java.io.File(home.getParentFile(), "GummerCraft.exe").isFile()) {
            java.io.File app = home.getParentFile();
            java.io.File up = app.getParentFile();
            all.add(app.getName().equalsIgnoreCase("app") && up != null && up.getName().equalsIgnoreCase("GummerCraft") ? up : app);
        }
        if (launcher != null) {
            all.add(launcher.getBaseDir());
            all.add(JavaPlace.root(launcher));
        }
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (java.io.File f : all) {
            java.nio.file.Path p = f.getAbsoluteFile().toPath().normalize();
            boolean inside = false;
            for (java.io.File o : all) {
                java.nio.file.Path q = o.getAbsoluteFile().toPath().normalize();
                if (!p.equals(q) && p.startsWith(q)) inside = true;
            }
            if (!inside && !out.contains(p.toString())) out.add(p.toString());
        }
        return out;
    }

    /** EnableControlledFolderAccess: 0 вимкнено, 1 увімкнено, 2 лише аудит, 3 і 4 захист дисків, порожньо: невідомо. */
    static String cfaText(String v) {
        switch (v.trim()) {
            case "0": return "вимкнено";
            case "1": return "УВІМКНЕНО";
            case "2": return "лише аудит";
            case "3": return "захист дисків";
            case "4": return "аудит дисків";
            default: return v.trim().isEmpty() ? "невідомо (не Захисник Windows?)" : v.trim();
        }
    }
}
