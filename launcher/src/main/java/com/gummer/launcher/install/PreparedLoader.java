package com.gummer.launcher.install;

import com.gummer.launcher.util.Uninstall;
import com.google.common.hash.Hashing;
import com.skcraft.launcher.util.FileUtils;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.zip.ZipFile;

/**
 * 23.12.2026 (зйомка збірок: гра на NeoForge вилетіла з «NoClassDefFoundError: LandRandomPos», щойно лаунчер почав
 * готувати другу збірку): установник NeoForge не каже, які файли мають вийти (поле outputs порожнє), тож кожна нова чи
 * оновлена збірка тієї ж версії перезбирала спільний client-srg.jar заново, просто під запущеною грою.
 *
 * <p>Після вдалого кроку записуємо sha1 усіх його файлів (вхідних і готових). Наступного разу крок із тими самими
 * файлами пропускаємо. Запису ще немає (файли готував старіший лаунчер), а гра запущена: беремо готові файли як є.
 */
@Log
public final class PreparedLoader {
    private final File stamp;
    private final List<File> files = new ArrayList<File>();

    /**
     * @param dir де тримати записи (тека бібліотек)
     * @param temp тимчасова тека лаунчера: шлях у ній щоразу інший, тож у ключ іде вміст файла, а не шлях
     */
    public PreparedLoader(File dir, File temp, String jar, List<String> args) throws IOException {
        Path tmp = temp.getAbsoluteFile().toPath().normalize();
        StringBuilder key = new StringBuilder(jar);
        for (String a : args) {
            key.append('\n');
            File f = new File(a);
            if (!f.isAbsolute()) {
                key.append(a);
                continue;
            }
            Path p = f.toPath().normalize();
            if (p.startsWith(tmp)) {
                key.append(f.isFile() ? FileUtils.getShaHash(f) : "-");
                continue;
            }
            key.append(p);
            files.add(p.toFile());
        }
        stamp = new File(new File(dir, ".prepared"), Hashing.sha1().hashString(key, StandardCharsets.UTF_8) + ".txt");
    }

    /** Цей крок уже виконувався, і кожен його файл досі такий самий. */
    public boolean ready() {
        if (!stamp.isFile()) return false;
        try {
            List<String> lines = Files.readAllLines(stamp.toPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty()) return false;
            for (String l : lines) {
                int i = l.indexOf(' ');
                File f = new File(l.substring(i + 1));
                if (i < 0 || !f.isFile() || !FileUtils.getShaHash(f).equals(l.substring(0, i))) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Запису немає, але гра запущена, а всі файли кроку на місці і цілі: під грою їх не переписуємо. */
    public boolean busy() {
        return Uninstall.RUNNING_GAMES.get() > 0 && !stamp.isFile() && whole();
    }

    boolean whole() {
        if (files.isEmpty()) return false;
        for (File f : files) {
            if (!f.isFile() || f.length() == 0) return false;
            String n = f.getName();
            if (!n.endsWith(".jar") && !n.endsWith(".zip")) continue;
            try (ZipFile z = new ZipFile(f)) {
                if (z.size() == 0) return false;
            } catch (IOException e) {
                return false;
            }
        }
        return true;
    }

    /** Крок виконано: запам'ятати його файли. Не вдалось записати, то наступного разу крок просто виконається знову. */
    public void save() {
        try {
            List<String> lines = new ArrayList<String>();
            for (File f : files) if (f.isFile()) lines.add(FileUtils.getShaHash(f) + " " + f.getPath());
            if (lines.isEmpty()) return;
            Files.createDirectories(stamp.getParentFile().toPath());
            Files.write(stamp.toPath(), lines, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not remember the prepared loader files", e);
        }
    }
}
