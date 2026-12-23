/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Launcher;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 21.12.2026 (гаммер схвалив: «Чернетка публікації»): незавершена публікація у «Спільноті». Закрив форму: назва, опис,
 * категорії, збірка і скріншоти лежать у теці лаунчера {@code drafts/<ключ>}, і наступного разу форма відкривається з ними.
 * Опубліковано чи «Почати заново»: теки немає.
 */
final class HubDraft {

    private static final Logger log = Logger.getLogger(HubDraft.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static final String FILE = "draft.json";
    /** Ще пишуться на диск: відкрита знову форма бере їх з пам'яті. */
    private static final Map<String, Kept> WRITING = new HashMap<String, Kept>();

    static final class Kept {
        String title = "", about = "", tags = "", build = "", utags = "";
        BufferedImage[] shots = new BufferedImage[0];
        /** Скріншот підставлено автоматично. */
        boolean[] auto = new boolean[0];
        private File[] files = new File[0];

        boolean pictures() {
            for (BufferedImage b : shots) if (b != null) return true;
            for (File f : files) if (f != null) return true;
            return false;
        }

        /** Прочитати картинки з диска (не потік інтерфейсу). */
        void load() throws IOException {
            for (int i = 0; i < files.length; i++) if (files[i] != null && shots[i] == null) shots[i] = LookPack.picture(Files.readAllBytes(files[i].toPath()));
        }
    }

    private final String key;
    private final File dir;

    HubDraft(String key) {
        this.key = key;
        Launcher l = BuildShare.launcher;
        this.dir = l == null ? null : new File(new File(l.getBaseDir(), "drafts"), key);
    }

    /** Чернетка без картинок (їх читає {@link Kept#load}) або null. */
    Kept read() {
        synchronized (WRITING) {
            if (WRITING.containsKey(key)) return WRITING.get(key);
        }
        File f = dir == null ? null : new File(dir, FILE);
        if (f == null || !f.isFile()) return null;
        try {
            JsonNode n = MAPPER.readTree(f);
            Kept k = new Kept();
            k.title = n.path("title").asText("");
            k.about = n.path("about").asText("");
            k.tags = n.path("tags").asText("");
            k.utags = n.path("utags").asText("");
            k.build = n.path("build").asText("");
            int c = Math.min(20, n.path("shots").size());
            k.shots = new BufferedImage[c];
            k.auto = new boolean[c];
            k.files = new File[c];
            for (int i = 0; i < c; i++) {
                String s = n.path("shots").get(i).asText("");
                k.auto[i] = "auto".equals(s);
                File p = new File(dir, "shot-" + i + ".jpg");
                if (!s.isEmpty() && p.isFile()) k.files[i] = p;
            }
            return k;
        } catch (IOException e) {
            log.log(Level.INFO, "Unreadable publication draft " + key, e);
            return null;
        }
    }

    void write(final Kept k) {
        if (dir == null) return;
        synchronized (WRITING) {
            WRITING.put(key, k);
        }
        CommunityDock.background(() -> {
            synchronized (HubDraft.class) {
                synchronized (WRITING) {
                    if (WRITING.get(key) != k) return null; // уже новіша чи форму опубліковано
                }
                clear();
                dir.mkdirs();
                ObjectNode n = MAPPER.createObjectNode();
                n.put("title", k.title);
                n.put("about", k.about);
                n.put("tags", k.tags);
                n.put("utags", k.utags);
                n.put("build", k.build);
                com.fasterxml.jackson.databind.node.ArrayNode a = n.putArray("shots");
                for (int i = 0; i < k.shots.length; i++) {
                    a.add(k.shots[i] == null ? "" : k.auto[i] ? "auto" : "own");
                    if (k.shots[i] != null) Files.write(new File(dir, "shot-" + i + ".jpg").toPath(), HubPublish.jpeg(k.shots[i]));
                }
                MAPPER.writeValue(new File(dir, FILE), n);
                synchronized (WRITING) {
                    if (WRITING.get(key) == k) WRITING.remove(key);
                    else clear(); // поки писали, чернетку прибрали
                }
            }
            return null;
        }, r -> {
        }, ex -> log.log(Level.INFO, "Could not save the publication draft " + key, ex));
    }

    void drop() {
        if (dir == null) return;
        synchronized (WRITING) {
            WRITING.remove(key);
        }
        clear();
    }

    private void clear() {
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) if (f.isFile() && (f.getName().equals(FILE) || f.getName().startsWith("shot-"))) f.delete();
        dir.delete();
    }
}
