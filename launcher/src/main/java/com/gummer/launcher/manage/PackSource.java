/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.awt.image.BufferedImage;
import java.io.IOException;

/**
 * 27.12.2026 (гаммер: «якщо клацати (якщо вони з курса або модрінта) відкривало їх у каталозі»): звідки модпак гравця.
 * Рядок для сервера і назад: {@code mr:<номер>} Modrinth, {@code cf:<номер>} CurseForge, порожньо: власна збірка.
 */
public final class PackSource {

    private PackSource() {
    }

    public static String of(Instance instance) {
        com.fasterxml.jackson.databind.JsonNode info = instance != null && instance.isMrpack() ? MrpackPacks.info(instance) : null;
        return info == null ? "" : of(info.path("projectId").asText(""), "curseforge".equals(info.path("source").asText("")));
    }

    static String of(String projectId, boolean curse) {
        // імпорт zip з диска номера не знає
        if (CurseBrowse.isCurseId(projectId)) {
            String n = projectId.substring(CurseBrowse.ID_PREFIX.length());
            return n.matches("[0-9]{3,10}") ? "cf:" + n : "";
        }
        return !curse && projectId.matches("[A-Za-z0-9]{6,12}") ? "mr:" + projectId : "";
    }

    public static boolean known(String src) {
        return src != null && src.matches("mr:[A-Za-z0-9]{6,12}|cf:[0-9]{3,10}");
    }

    public static boolean curse(String src) {
        return src.startsWith("cf:");
    }

    /**
     * Модпак для картки каталогу. Мережа, не з потоку інтерфейсу.
     *
     * @return null: у каталозі його немає (прибрав автор або це вже не модпак)
     * @throws IOException каталог не відповів
     */
    public static ModrinthBrowse.Hit find(Launcher launcher, String src) throws IOException, InterruptedException {
        if (!known(src)) return null;
        String id = src.substring(3);
        ModrinthBrowse.Hit h = curse(src) ? CurseBrowse.modpack(launcher, CurseBrowse.ID_PREFIX + id) : ModrinthBrowse.modpack(id);
        if (h != null) h.installed = MrpackPacks.hasProject(launcher, h.id);
        return h;
    }

    /** Іконка модпака або null. Мережа. */
    public static BufferedImage icon(Launcher launcher, String src) throws IOException, InterruptedException {
        if (!known(src)) return null;
        if (!curse(src)) return ModrinthBrowse.projectIcon(src.substring(3));
        ModrinthBrowse.Hit h = launcher == null ? null : CurseBrowse.modpack(launcher, CurseBrowse.ID_PREFIX + src.substring(3));
        return h == null ? null : ModrinthBrowse.icon(h.iconUrl);
    }
}
