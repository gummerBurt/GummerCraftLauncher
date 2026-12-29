/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.account.LoginTicket;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.IOException;
import java.util.Locale;
import java.util.logging.Level;

/**
 * 29.12.2026 (гравці: «доки не видалити тлаунчер, наші скіни в грі не видно»): мод TLSkinCape, який TLauncher кладе у свої
 * збірки, тож він приїжджає в лаунчер разом з імпортом. Він бере скін за ніком з auth.tlauncher.org і показує його замість
 * нашого.
 *
 * <p>Файл зветься по-різному: {@code tlskincape_1.12.2-1.4.jar} і {@code tl_skin_cape_fabric_26.4.1-1.39.jar}. Перша назва
 * була в списку модів на скіни ({@link GameSkins#SKIN_MODS}) і вимикала наші скіни в збірці зовсім, і чужі теж; друга ні.
 * Тепер обидві однакові: агент працює, а перед грою лаунчер питає, чи вимкнути мод, якщо в гравця є наш скін.</p>
 */
@Log
public final class TlSkins {

    private static final String KEEP = "tlSkins.keep.";

    private TlSkins() {
    }

    /** Чи це мод скінів TLauncher (за назвою файла). */
    static boolean is(String file) {
        String n = file.toLowerCase(Locale.ROOT);
        return n.replaceAll("[^a-z0-9]", "").contains("tlskincape") || n.startsWith("tlauncher");
    }

    private static InstanceMods.Mod find(Instance instance) {
        for (InstanceMods.Mod m : InstanceMods.list(instance)) if (m.enabled && !m.locked && is(m.name)) return m;
        return null;
    }

    /** Мод увімкнено, і гравець ще не вирішив залишити його в цій збірці. */
    public static boolean asks(Instance instance) {
        return !LoginTicket.isStalDayZ(instance) && find(instance) != null && !LauncherPrefs.getBoolean(KEEP + instance.getName(), false);
    }

    public static void keep(Instance instance) {
        log.info("Skins: the player keeps the TLauncher skin mod in " + instance.getName());
        LauncherPrefs.set(KEEP + instance.getName(), true);
    }

    /** Вимкнути (файл залишається з .disabled, «Моди» вмикають його назад). */
    public static void disable(Instance instance) {
        for (InstanceMods.Mod m = find(instance); m != null; m = find(instance)) {
            try {
                InstanceMods.setEnabled(instance, m, false);
                log.info("Skins: turned off the TLauncher skin mod " + m.name + " in " + instance.getName());
            } catch (IOException e) {
                log.log(Level.WARNING, "Skins: could not turn off " + m.name, e);
                return;
            }
        }
    }
}
