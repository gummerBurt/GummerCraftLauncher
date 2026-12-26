/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.curseforge.CurseForge;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModInfo;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 26.12.2026 (тікети #696, #699, Better MC [FORGE] BMC4 v59): модпак на Modrinth не може містити моди, які є лише на
 * CurseForge, тому автор кладе в нього мод Missing Mods Checker і перелік {@value #FILE} (51 файл). Поки хоч одного
 * бракує, мод показує вікно зі списком, а коли його закрити, зупиняє гру з кодом 0. Лаунчер завантажує ці файли під час
 * встановлення та оновлення, а в уже встановленій збірці це робить Помічник. Назва файлу в переліку точна, номер файлу
 * CurseForge в адресі.
 */
public final class PackExtras {

    private static final Logger log = Logger.getLogger(PackExtras.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    public static final String FILE = "config/missing_mods_checker.json";
    private static final String MOD_ID = "missingmodschecker";
    private static final Pattern FILE_ID = Pattern.compile("^https://www[.]curseforge[.]com/.+/(?:download|files)/([0-9]{1,9})/?$");

    /** Файл, якого вимагає модпак. */
    public static final class Want {
        public final String name, file, folder;
        final int id;

        Want(String name, String file, String folder, int id) {
            this.name = name;
            this.file = file;
            this.folder = folder;
            this.id = id;
        }
    }

    private PackExtras() {
    }

    /** Перелік з файлу; рядки не з CurseForge чи з чужим шляхом пропускаються, непрочитаний файл це порожній перелік. */
    static List<Want> read(InputStream in) {
        List<Want> out = new ArrayList<Want>();
        JsonNode list;
        try {
            list = MAPPER.readTree(in);
        } catch (IOException e) {
            log.info(FILE + " is unreadable: " + e.getMessage());
            return out;
        }
        if (list == null || !list.isArray()) return out;
        for (JsonNode n : list) {
            String file = n.path("pattern").asText(""), folder = n.path("destination").asText("");
            if (folder.trim().isEmpty()) folder = "mods";
            Matcher m = FILE_ID.matcher(n.path("url").asText(""));
            if (!m.matches() || !folder.matches("mods|resourcepacks|shaderpacks|datapacks") || file.isEmpty()
                    || file.indexOf('/') >= 0 || file.indexOf((char) 92) >= 0 || file.startsWith(".")) continue;
            out.add(new Want(n.path("displayName").asText(file), file, folder, Integer.parseInt(m.group(1))));
        }
        return out;
    }

    static List<Integer> ids(List<Want> wants) {
        List<Integer> out = new ArrayList<Integer>();
        for (Want w : wants) if (!out.contains(w.id)) out.add(w.id);
        return out;
    }

    /** Чого з переліку немає в теці гри ({@code content}). Файл, який гравець вимкнув, сам мод теж вважає відсутнім. */
    static List<Want> missing(File content) {
        List<Want> out = new ArrayList<Want>();
        File f = new File(content, FILE);
        if (!f.isFile()) return out;
        List<Want> all;
        try (InputStream in = new FileInputStream(f)) {
            all = read(in);
        } catch (IOException e) {
            return out;
        }
        for (Want w : all) if (!new File(new File(content, w.folder), w.file).isFile()) out.add(w);
        return out;
    }

    /**
     * Чого бракує збірці, поки мод, який це перевіряє, увімкнено. Вимкнений гравцем файл не повертаємо: його вибір, а мод
     * перевірки можна вимкнути теж.
     */
    public static List<Want> missing(Instance instance) {
        List<Want> out = new ArrayList<Want>();
        File content = instance.getContentDir();
        if (!new File(content, FILE).isFile()) return out;
        boolean checker = false;
        for (InstanceMods.Mod m : InstanceMods.list(instance)) checker |= m.enabled && ModInfo.of(m.file).provides.contains(MOD_ID);
        if (!checker) return out;
        for (Want w : missing(content)) {
            if (!new File(new File(content, w.folder), w.file + InstanceMods.DISABLED).isFile()) out.add(w);
        }
        return out;
    }

    /**
     * Під час встановлення: завантажене йде в {@code todo}, заборонене авторами для лаунчерів у {@code blocked} (далі одне
     * вікно на всі). CurseForge не відповів: збірка встановлюється без них, і їх потім докачає Помічник.
     */
    static void install(MrpackPacks by, Launcher launcher, File content, List<CurseForge.FileInfo> todo,
                        List<CurseForge.Blocked> blocked) throws InterruptedException {
        List<Want> wants = missing(content);
        if (wants.isEmpty()) return;
        List<CurseForge.FileInfo> got = new ArrayList<CurseForge.FileInfo>();
        List<CurseForge.Blocked> hand = new ArrayList<CurseForge.Blocked>();
        try {
            by.cfDownload(launcher, ids(wants), content, got, hand, true);
            todo.addAll(got);
            blocked.addAll(hand);
            log.info("The modpack asks for " + wants.size() + " files from CurseForge: " + got.size() + " downloaded, " + hand.size() + " only on the site");
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            log.warning("The files the modpack asks for were not downloaded: " + e);
        }
    }

    /** Те саме у встановленій збірці (Помічник). Не з потоку інтерфейсу: вікно чекає гравця. */
    public static void fetch(Launcher launcher, Instance instance, List<String> done, List<String> failed) throws InterruptedException {
        List<Want> wants = missing(instance);
        if (wants.isEmpty()) return;
        File content = instance.getContentDir();
        MrpackPacks by = new MrpackPacks();
        List<CurseForge.FileInfo> todo = new ArrayList<CurseForge.FileInfo>();
        List<CurseForge.Blocked> blocked = new ArrayList<CurseForge.Blocked>();
        install(by, launcher, content, todo, blocked);
        by.cfBlocked(instance.getTitle(), blocked);
        try {
            record(instance.getDir(), todo, blocked);
        } catch (IOException e) {
            log.info("Pack files of " + instance.getName() + " not updated: " + e);
        }
        int left = missing(instance).size();
        if (wants.size() > left) done.add(SharedLocale.tr("helper.done.packExtras", wants.size() - left));
        if (left > 0) failed.add(SharedLocale.tr("helper.fail.packExtras", left));
    }

    /** Записати файли як частину модпака, щоб його оновлення замінило їх новими, а не залишило поруч два. */
    private static void record(File dir, List<CurseForge.FileInfo> todo, List<CurseForge.Blocked> blocked) throws IOException {
        File f = new File(dir, MrpackPacks.FILES);
        if (!f.isFile()) return;
        JsonNode root = MAPPER.readTree(f);
        if (!(root.path("files") instanceof ObjectNode)) return;
        MrpackPacks.cfManifest((ObjectNode) root.path("files"), new ArrayNode(MAPPER.getNodeFactory()), todo, blocked);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, root);
    }
}
