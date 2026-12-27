package com.skcraft.launcher.persistence;

import com.google.common.io.ByteSink;
import lombok.extern.java.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * 27.12.2026: файл замінюється цілим. Раніше {@code instance.json}, {@code config.json} і {@code accounts.dat} писались
 * прямо поверх старого: ПК вимкнувся посеред запису, і назва збірки, налаштування чи вхід зникали. Тепер запис іде в
 * сусідній {@code .tmp}, а попередній вміст лишається в {@code .bak}: після збою живлення Windows може віддати новий файл
 * нулями, і тоді {@link Persistence#load} бере попередній. Для акаунтів копії немає навмисно: у ній лишався б ключ
 * акаунта, з якого гравець вийшов.
 */
@Log
class SafeFileSink extends ByteSink {

    static final String PREVIOUS = ".bak";
    private static final Object LOCK = new Object();

    private final File file;
    private final boolean keepPrevious;

    SafeFileSink(File file, boolean keepPrevious) {
        this.file = file;
        this.keepPrevious = keepPrevious;
    }

    static File previous(File file) {
        return new File(file.getPath() + PREVIOUS);
    }

    @Override
    public OutputStream openStream() {
        return new ByteArrayOutputStream() {
            private boolean closed;

            @Override
            public void close() throws IOException {
                if (closed) return;
                closed = true;
                if (size() > 0) save(toByteArray()); // порожньо: запис обірвався помилкою, старий файл лишається
            }
        };
    }

    private void save(byte[] data) throws IOException {
        synchronized (LOCK) {
            File dir = file.getParentFile();
            if (dir != null) dir.mkdirs();
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(data);
                if (!keepPrevious) out.getFD().sync(); // акаунти: копії немає, тож одразу на диск; пишуться рідко
            } finally {
                out.close();
            }
            if (keepPrevious && whole(file)) {
                try {
                    Files.copy(file.toPath(), previous(file).toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    log.info("Could not keep the previous " + file.getName() + ": " + e);
                }
            }
            replace(tmp, data);
        }
    }

    private void replace(File tmp, byte[] data) throws IOException {
        for (int i = 0; i < 5; i++) {
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (IOException e) {
                try {
                    Thread.sleep(10); // файл саме читає антивірус чи інший лаунчер
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        Files.write(file.toPath(), data); // замінити не дають: як раніше, поверх
        Files.deleteIfExists(tmp.toPath());
    }

    /** Чи є в файлі що берегти: не порожній і не нулі після збою живлення. */
    private static boolean whole(File f) {
        if (!f.isFile() || f.length() == 0) return false;
        try (FileInputStream in = new FileInputStream(f)) {
            return in.read() > 0;
        } catch (IOException e) {
            return false;
        }
    }
}
