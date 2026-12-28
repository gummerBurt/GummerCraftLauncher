/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.util.RecycleBin;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.LauncherException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 28.12.2026 (гаммер: «підтримую»): збірка видаляється повз кошик (вона важка і завантажиться знову), а її світи ні. Кожен
 * світ окремо йде в кошик; якщо туди не можна (немає кошика, світ завеликий, занадто довгий шлях), переноситься в теку
 * {@code deleted-worlds} поруч зі збірками. Не вдалось і це: збірка не видаляється зовсім.
 */
public final class DeletedWorlds {
    private static final Logger log = Logger.getLogger(DeletedWorlds.class.getName());
    static final String KEPT = "deleted-worlds";

    private DeletedWorlds() {
    }

    /** Світи збірки: непорожні теки в saves, без посилань (те, на що вони вказують, видалення не зачепить). */
    static List<File> of(File content) {
        List<File> out = new ArrayList<File>();
        File saves = new File(content, "saves");
        File[] kids = link(saves) ? null : saves.listFiles(File::isDirectory);
        if (kids != null) for (File k : kids) {
            String[] in = link(k) ? null : k.list();
            if (in != null && in.length > 0) out.add(k);
        }
        return out;
    }

    /** Рядок для питання «видалити збірку?»: що буде зі світами, або порожньо, якщо їх немає. */
    public static String line(Instance i) {
        List<File> l = of(i.getContentDir());
        return l.isEmpty() ? "" : "\n" + (l.size() == 1 ? tr("instance.delete.world", l.get(0).getName()) : tr("instance.delete.worlds", l.size()));
    }

    private static boolean link(File f) {
        try {
            return com.gummer.launcher.util.CloudFiles.isLink(f.toPath(),
                    Files.readAttributes(f.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS));
        } catch (IOException e) {
            return !f.exists();
        }
    }

    /**
     * Прибрати світи збірки перед її видаленням.
     *
     * @return тека, куди перенесено світи, яким не місце в кошику, або null, якщо всі в кошику
     */
    public static File save(Instance i) throws LauncherException {
        return save(i.getContentDir(), new File(i.getDir().getAbsoluteFile().getParentFile().getParentFile(), KEPT), i.getTitle());
    }

    static File save(File content, File kept, String title) throws LauncherException {
        List<File> worlds = of(content);
        // спершу перевірка всіх: відкритий у грі світ не дасть видалити збірку, поки інші ще на місці
        for (File w : worlds) if (WorldImport.isOpen(w)) throw new LauncherException("World is open: " + w, tr("instance.delete.worldOpen", w.getName()));
        File used = null;
        long bin = 0;
        for (File w : worlds) {
            long size = Uninstall.size(w);
            // разом, а не кожен окремо: щойно видалені світи витіснили б з кошика один одного
            if (RecycleBin.fits(w, bin + size) && GamePrevious.toTrash(w) && !w.exists()) {
                bin += size;
                log.info("World to the recycle bin: " + w);
                continue;
            }
            if (!w.exists()) continue;
            String name = title.replaceAll("[^0-9A-Za-zА-Яа-яІіЇїЄєҐґ _.-]", "_").trim().replaceAll("[. ]+$", "");
            File dir = new File(kept, name.isEmpty() ? "world" : name), to = new File(dir, w.getName());
            for (int n = 2; to.exists(); n++) to = new File(dir, w.getName() + " (" + n + ")");
            try {
                Files.createDirectories(dir.toPath());
                Files.move(w.toPath(), to.toPath());
            } catch (IOException e) {
                log.warning("Cannot keep the world " + w + ": " + e);
                throw new LauncherException(e, tr("instance.delete.worldStuck", w.getName()));
            }
            used = dir;
            log.info("World kept, no place for it in the recycle bin: " + w + " -> " + to);
        }
        return used;
    }
}
