/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.skcraft.launcher.util.SimpleLogFormatter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * 16.11.2026: лог лаунчера у файл {@code <тека даних>/logs/launcher.log}. До того лог жив лише в пам'яті
 * ({@link SupportLogBuffer}) і зникав із закриттям вікна, тож «зависло на 66%» уночі потім ніхто не міг розібрати.
 *
 * <p>При кожному старті попередній лог стає {@code launcher-1.log}, ще старіший {@code launcher-2.log} (далі
 * видаляються). Один файл не росте понад {@link #MAX_BYTES}: далі пишеться лише рядок про обрізання. Токени
 * входу ховаються так само, як у буфері для підтримки. Помилки запису мовчки ігноруються: лог не має заважати.</p>
 */
public final class LauncherLogFile extends Handler {

    static final long MAX_BYTES = 8L * 1024 * 1024;
    static final int KEEP = 2;
    private static LauncherLogFile instance;

    private File file;
    private OutputStream out;
    private long written;
    private boolean truncatedNoticeWritten;

    private LauncherLogFile(File file) throws IOException {
        this.file = file;
        this.out = new FileOutputStream(file, false);
        setFormatter(new SimpleLogFormatter());
    }

    /** Поставити один раз при старті. */
    public static synchronized void install(File baseDir) {
        if (instance != null || baseDir == null) return;
        try {
            File dir = new File(baseDir, "logs");
            dir.mkdirs();
            // 17.12.2026 (тест 1.46): два лаунчери одночасно можна (дві гри, АФК-ферма), але другий обрізав
            // launcher.log першого (Windows не дає перейменувати відкритий файл, і другий відкривав його з нуля:
            // 905 455 з 919 988 байт стали нулями). Тепер перший тримає замок і пише launcher.log, наступні пишуть
            // свої launcher-also-N.log і нічого чужого не чіпають.
            int slot = lockSlot(dir);
            File log;
            if (slot == 0) {
                rotate(dir);
                log = new File(dir, "launcher.log");
            } else {
                log = new File(dir, "launcher-also-" + slot + ".log");
            }
            instance = new LauncherLogFile(log);
            Logger.getLogger("").addHandler(instance);
            if (slot != 0) {
                Logger.getLogger(LauncherLogFile.class.getName()).info("Another launcher is running with this data folder, this one logs to " + log.getName());
            }
            // 17.12.2026 (тест 1.46: бекап о 18:40 за ПК дістав у назві «17-40»): часовий пояс процесу в журнал
            Logger.getLogger(LauncherLogFile.class.getName()).info("Time zone: " + java.util.TimeZone.getDefault().getID()
                    + ", now " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(new java.util.Date()));
        } catch (Throwable t) {
            // без файлу лаунчер працює як раніше
        }
    }

    /** 01.01.2027: тека даних переїхала на ходу: журнал цього запуску продовжується там. */
    public static synchronized void follow(File baseDir) {
        LauncherLogFile l = instance;
        if (l == null) return;
        try {
            File dir = new File(baseDir, "logs");
            dir.mkdirs();
            int slot = lockSlot(dir);
            File to = new File(dir, slot == 0 ? "launcher.log" : "launcher-also-" + slot + ".log");
            synchronized (l) {
                if (l.out != null) l.out.close();
                java.nio.file.Files.copy(l.file.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                l.out = new FileOutputStream(to, true);
                l.file = to;
            }
        } catch (IOException | RuntimeException e) {
            // без файлу журналу лаунчер працює як раніше
        }
    }

    /** Замки тримаються до кінця процесу, щоб їх не прибрав збирач сміття. */
    private static final java.util.List<Object> HELD = new java.util.ArrayList<Object>();

    /** 0: цей лаунчер перший і пише launcher.log; 1..4: уже працює інший, у цього свій лог. Замок не вдався: 0, як раніше. */
    static int lockSlot(File dir) {
        for (int slot = 0; slot <= 4; slot++) {
            File f = new File(dir, slot == 0 ? "launcher.lock" : "launcher-also-" + slot + ".lock");
            try {
                java.nio.channels.FileChannel ch = new java.io.RandomAccessFile(f, "rw").getChannel();
                java.nio.channels.FileLock lock = ch.tryLock();
                if (lock != null) {
                    HELD.add(ch);
                    HELD.add(lock);
                    return slot;
                }
                ch.close();
            } catch (java.nio.channels.OverlappingFileLockException e) {
                // цей же процес: такого не буває, install кличеться раз
            } catch (Throwable t) {
                return 0; // замок не вдався (тека лише для читання тощо): як раніше
            }
        }
        return 0;
    }

    /** 22.12.2026 (тікет #590): поруч відкрито ще один лаунчер, і гру міг запускати він; його лог (null: цей лаунчер один). */
    public static File otherLog(File baseDir) {
        LauncherLogFile l = instance;
        if (l == null || "launcher.log".equals(l.file.getName())) return null;
        File f = new File(new File(baseDir, "logs"), "launcher.log");
        return f.isFile() ? f : null;
    }

    /** Файл попереднього запуску (null, якщо його немає). */
    public static File previousLog(File baseDir) {
        File f = new File(new File(baseDir, "logs"), "launcher-1.log");
        return f.isFile() ? f : null;
    }

    static void rotate(File dir) {
        File oldest = new File(dir, "launcher-" + KEEP + ".log");
        oldest.delete();
        for (int i = KEEP - 1; i >= 1; i--) {
            File from = new File(dir, "launcher-" + i + ".log");
            if (from.isFile()) from.renameTo(new File(dir, "launcher-" + (i + 1) + ".log"));
        }
        File current = new File(dir, "launcher.log");
        if (current.isFile()) current.renameTo(new File(dir, "launcher-1.log"));
    }

    @Override
    public synchronized void publish(LogRecord record) {
        if (out == null || record == null || !isLoggable(record)) return;
        try {
            String s = SupportLogBuffer.redact(getFormatter().format(record));
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            if (written + b.length > MAX_BYTES) {
                if (!truncatedNoticeWritten) {
                    out.write("... лог обрізано: файл досягнув 8 МБ\n".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    truncatedNoticeWritten = true;
                }
                return;
            }
            out.write(b);
            written += b.length;
            out.flush(); // світло може зникнути будь-коли: краще кожен рядок одразу на диск
        } catch (Throwable t) {
            // ігноруємо
        }
    }

    @Override
    public synchronized void flush() {
        try {
            if (out != null) out.flush();
        } catch (IOException ignored) {
            // ігноруємо
        }
    }

    @Override
    public synchronized void close() {
        try {
            if (out != null) out.close();
        } catch (IOException ignored) {
            // ігноруємо
        }
        out = null;
    }
}
