/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.GameScreen;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;

/**
 * 23.12.2026 (гаммер: «під оверлеєм видно майнкрафт, але він сповільнюється і наче в 1 фпс»). Гру сповільнює не лаунчер, а
 * мод Dynamic FPS (є в збірці ГК, Fabulously Optimized і багатьох інших): вікно без фокуса він типово малює раз на
 * секунду, а фокус під час оверлею в лаунчера. Перед запуском у його налаштуваннях для вікна без фокуса ставиться
 * {@link #FPS}, якщо там типове число. Число, яке гравець обрав сам, не міняється; згорнута гра і далі не малюється
 * зовсім. Оверлей вимкнено: повертається те, що було.
 */
@Log
public final class OverlayFps {

    static final int FPS = 30, MOD_DEFAULT = 1;
    private static final String STATES = "states", UNFOCUSED = "unfocused", TARGET = "frame_rate_target";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private OverlayFps() {
    }

    /** Помилка тут гри не зупиняє. */
    public static void beforeLaunch(Instance instance) {
        if (!GameScreen.supported()) return; // оверлей лише на Windows
        try {
            apply(instance.getContentDir(), LauncherPrefs.getBoolean("overlay.on", true));
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Dynamic FPS settings were left as they are", e);
        }
    }

    /** true: файл змінено. */
    static boolean apply(File content, boolean overlay) throws IOException {
        File f = new File(content, "config/dynamic_fps.json"), mark = new File(content, ".gummer/overlay-fps");
        if (!f.isFile() && !(overlay && hasMod(new File(content, "mods")))) return false;
        ObjectNode root = MAPPER.createObjectNode();
        if (f.isFile() && f.length() > 0) {
            JsonNode n = MAPPER.readTree(f);
            if (n == null || !n.isObject()) return false; // зіпсований файл мод замінить сам
            root = (ObjectNode) n;
        }
        JsonNode states = root.path(STATES), un = states.path(UNFOCUSED);
        if (!states.isMissingNode() && !states.isObject() || !un.isMissingNode() && !un.isObject()) return false;
        int now = un.path(TARGET).asInt(MOD_DEFAULT);
        if (overlay ? now != MOD_DEFAULT : !(mark.isFile() && now == FPS)) return false;
        ObjectNode s = states.isObject() ? (ObjectNode) states : root.putObject(STATES);
        ObjectNode u = un.isObject() ? (ObjectNode) un : s.putObject(UNFOCUSED);
        u.put(TARGET, overlay ? FPS : MOD_DEFAULT);
        Files.createDirectories(f.getParentFile().toPath());
        File tmp = new File(f.getParentFile(), "dynamic_fps.json.tmp");
        Files.write(tmp.toPath(), MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root).getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (overlay) {
            Files.createDirectories(mark.getParentFile().toPath());
            Files.write(mark.toPath(), String.valueOf(FPS).getBytes(StandardCharsets.UTF_8));
        }
        log.info("Dynamic FPS: the game draws " + (overlay ? FPS : MOD_DEFAULT) + " FPS under the overlay");
        return true;
    }

    private static boolean hasMod(File mods) {
        String[] all = mods.list();
        if (all != null) for (String n : all) if (n.toLowerCase(java.util.Locale.ROOT).matches("dynamic[-_ ]?fps.*[.]jar")) return true;
        return false;
    }
}
