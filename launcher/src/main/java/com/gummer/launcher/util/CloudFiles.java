package com.gummer.launcher.util;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * 23.12.2026 (тікети #594, #603, Windows 11, тека гри в OneDrive): синхронізований OneDrive файл лежить на диску точкою
 * повторного аналізу, і Java каже про нього {@code isRegularFile() == false, isOther() == true}, хоча {@link java.io.File#isFile}
 * каже правду. Те саме з теками ({@code isDirectory() == true, isOther() == true}). Лаунчер через це не показував моди, які
 * є в збірці («бракує create», а create лежить у mods і гра його вантажить), а теки приймав за посилання (junction) і
 * пропускав їх під час копіювання світу чи імпорту збірки. Відтворено через Cloud Files API; Windows 10 такі файли
 * маскує, тому там цього не видно.
 */
public final class CloudFiles {

    private CloudFiles() {
    }

    /** Файл, а не тека чи посилання: звичайний або синхронізований хмарою. */
    public static boolean isFile(Path p, BasicFileAttributes a) {
        if (a.isRegularFile()) return true;
        return a.isOther() && !a.isDirectory() && p.toFile().isFile();
    }

    /**
     * Посилання: symlink або junction. Тека OneDrive посиланням не є: справжній шлях junction веде в інше місце, а теки
     * хмари лишається тим самим. Не вдалось дізнатись: вважаємо посиланням, щоб не вийти за межі теки.
     */
    public static boolean isLink(Path p, BasicFileAttributes a) {
        if (a.isSymbolicLink()) return true;
        if (!a.isOther()) return false;
        if (!a.isDirectory()) return !p.toFile().isFile();
        try {
            Path abs = p.toAbsolutePath().normalize(), parent = abs.getParent();
            if (parent == null || abs.getFileName() == null) return true;
            Path real = abs.toRealPath(), realParent = parent.toRealPath();
            return !realParent.equals(real.getParent()) || !real.getFileName().toString().equalsIgnoreCase(abs.getFileName().toString());
        } catch (IOException | RuntimeException e) {
            return true;
        }
    }
}
