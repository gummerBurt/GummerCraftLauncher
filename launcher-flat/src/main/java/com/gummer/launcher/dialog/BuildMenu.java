/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.MenuIcon;
import com.gummer.launcher.manage.InstanceMods;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.ActionListeners;

import javax.swing.*;
import java.awt.*;
import java.io.File;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026: групи в меню правої кнопки по збірці, спільні для трьох виглядів. Меню було на 20 пунктів, гаммер: «там все
 * потрібне», тож пункти лишились, а рідкісні зібрано у два підменю: «Відкрити теку» і «Оновлення та файли».
 */
final class BuildMenu {

    private BuildMenu() {
    }

    /** «Відкрити теку»: уся збірка, моди, ресурспаки, скріншоти, краш-репорти. */
    static JMenu folders(Component owner, Instance in) {
        JMenu m = new JMenu(tr("instance.menuFolders"));
        m.setIcon(MenuIcon.FOLDER);
        folder(m, owner, in, "build", "", MenuIcon.FOLDER);
        if (in.isLoaderPack() || in.isMrpack()) folder(m, owner, in, "mods", "mods", MenuIcon.FOLDER);
        // StalDayZ: сторонні ресурспаки заборонені
        if (!InstanceMods.packModsLocked(in)) folder(m, owner, in, "resourcepacks", "resourcepacks", MenuIcon.WIDGET);
        folder(m, owner, in, "screenshots", "screenshots", MenuIcon.IMAGE);
        folder(m, owner, in, "crashes", "crash-reports", MenuIcon.CRASH);
        return m;
    }

    private static void folder(JMenu m, Component owner, Instance in, String key, String dir, Icon icon) {
        JMenuItem i = new JMenuItem(tr("instance.folder." + key), icon);
        i.addActionListener(ActionListeners.browseDir(owner, dir.isEmpty() ? in.getContentDir() : new File(in.getContentDir(), dir), true));
        m.add(i);
    }

    /** «Оновлення та файли»: перевірити оновлення, перевстановити, видалити. Пункти додає вигляд. */
    static JMenu care() {
        JMenu m = new JMenu(tr("instance.menuCare"));
        m.setIcon(MenuIcon.REFRESH);
        return m;
    }

    /** Роздільник перед пунктами, доданими після {@code from}; нічого не додано: роздільника немає. */
    static void separate(JPopupMenu popup, int from) {
        if (from > 0 && popup.getComponentCount() > from) popup.insert(new JPopupMenu.Separator(), from);
    }
}
