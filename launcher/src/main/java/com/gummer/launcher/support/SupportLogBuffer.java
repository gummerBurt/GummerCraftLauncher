/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.skcraft.launcher.util.SimpleLogFormatter;

import java.util.ArrayDeque;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Останні рядки лога лаунчера в пам'яті: лаунчер не пише лог у файл, а для звернення в підтримку він потрібен.
 * Ставиться один раз при старті, тримає до {@link #MAX_LINES} записів.
 *
 * <p>08.12.2026 (тікет #313): рядки про окремі файли (завантаження і встановлення, їх бувають тисячі) мають свою межу
 * {@link #MAX_FILE_LINES}: далі витісняють найстаріші такі самі рядки, а не старт лаунчера і решту лога.</p>
 */
public final class SupportLogBuffer extends Handler {

    private static final int MAX_LINES = 3000;
    private static final int MAX_FILE_LINES = 400;
    /** Початки повідомлень про один файл (HttpDownloader, FileMover, FileCopy, InstallLogFileMover, FileVerify, BaseUpdater). */
    private static final String[] FILE_LINES = {"Downloading ", "Installing to ", "Copying to ", "Moving to ", "Verifying file ", "Fetching "};
    private static final java.util.regex.Pattern TOKEN = java.util.regex.Pattern.compile(
            "(?i)((?:--accessToken|accessToken|access_token|refreshToken|refresh_token|--session)[\"'=:,\\s]+)[A-Za-z0-9._\\-]{16,}");
    private static SupportLogBuffer instance;
    private final ArrayDeque<String> lines = new ArrayDeque<String>();
    /** Ті самі об'єкти рядків з {@link #lines}, що про окремі файли, від найстарішого. */
    private final ArrayDeque<String> fileLines = new ArrayDeque<String>();
    private int fileLinesDropped;

    private SupportLogBuffer() {
        setFormatter(new SimpleLogFormatter());
    }

    public static synchronized void install() {
        if (instance == null) {
            instance = new SupportLogBuffer();
            Logger.getLogger("").addHandler(instance);
        }
    }

    /** Увесь збережений лог (порожньо, якщо буфер не ставили). */
    public static synchronized String text() {
        if (instance == null) return "";
        synchronized (instance.lines) {
            StringBuilder sb = new StringBuilder();
            if (instance.fileLinesDropped > 0)
                sb.append("(пропущено рядків про завантаження і встановлення окремих файлів: ").append(instance.fileLinesDropped).append(")\n");
            for (String l : instance.lines) sb.append(l);
            return sb.toString();
        }
    }

    /** Сховати токени входу (accessToken тощо) у тексті лога. */
    public static String redact(String s) {
        return TOKEN.matcher(s).replaceAll("$1<hidden>");
    }

    @Override
    public void publish(LogRecord record) {
        if (record == null || !isLoggable(record)) return;
        String s;
        try {
            s = getFormatter().format(record);
        } catch (RuntimeException e) {
            return;
        }
        s = redact(s); // запобіжник: токени входу в лог не потрапляють
        synchronized (lines) {
            if (isFileLine(record)) {
                s = new String(s); // свій об'єкт: нижче шукаємо саме його
                fileLines.addLast(s);
                if (fileLines.size() > MAX_FILE_LINES) {
                    String oldest = fileLines.removeFirst();
                    // з початку до найстарішого рядка про файл лише решта лога, тож пошук короткий
                    for (java.util.Iterator<String> it = lines.iterator(); it.hasNext(); ) {
                        if (it.next() == oldest) {
                            it.remove();
                            fileLinesDropped++;
                            break;
                        }
                    }
                }
            }
            lines.addLast(s);
            while (lines.size() > MAX_LINES) {
                if (lines.removeFirst() == fileLines.peekFirst()) fileLines.removeFirst();
            }
        }
    }

    private static boolean isFileLine(LogRecord record) {
        String m = record.getMessage();
        if (m == null || record.getThrown() != null || record.getLevel().intValue() > java.util.logging.Level.INFO.intValue()) return false;
        for (String p : FILE_LINES) if (m.startsWith(p)) return true;
        return false;
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }
}
