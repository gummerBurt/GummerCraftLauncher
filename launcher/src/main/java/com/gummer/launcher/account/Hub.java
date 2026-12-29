/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongConsumer;

/**
 * 20.12.2026 (гаммер: «Збірки як ігри в стім ... Кожна збірка - як плитка де автор пише назву, опис, скріни, гравці можуть
 * ставити на них лайки і коменти і ставити собі однією кнопкою. Ту ж майстерню куди гравці будуть викладати свої
 * кастомізації інтерфейсів»): публікації спільноти трьох видів, збірки ({@link #BUILD}), інтерфейси ({@link #LOOK}) і з
 * 22.12.2026 схематики ({@link #SCHEM}: один файл .litematic, .schem, .schematic чи .nbt).
 * Дивитись можуть усі, публікувати, ставити вподобайки і писати коментарі ті, хто ввійшов в акаунт GummerCraft.
 *
 * <p>Моди збірки лише посиланнями на Modrinth і CurseForge: чужих файлів модів на сервері немає. Завантажений файл
 * лаунчер ще раз перевіряє сам ({@link FriendPackCheck}), як збірку від друга.</p>
 */
public final class Hub {

    public static final String BUILD = "build", LOOK = "look", SCHEM = "schem", SKIN = "skin";
    /** Межі сервера. */
    public static final long BUILD_MAX = 50L * 1024 * 1024, LOOK_MAX = 30L * 1024 * 1024, SCHEM_MAX = com.gummer.launcher.schem.Schem.MAX_BYTES;
    public static final int SHOTS = 6, TITLE = 60, ABOUT = 2000, COMMENT = 500, NEWS = 600, SHOT_BYTES = 6 * 1024 * 1024;

    /** Розширення, яких сервер не приймає у файлі публікації (LH_BAD_EXT): у збірку такі файли не кладуться. */
    public static final java.util.regex.Pattern BAD_FILE = java.util.regex.Pattern.compile(
            "\\.(jar|zip|class|exe|bat|cmd|ps1|psm1|vbs|vbe|jse|wsf|wsh|hta|scr|pif|com|cpl|msi|msp|lnk|reg|sh|command|app|dll|so|dylib|jnilib|rar|7z|iso|html|htm|php|svg|url)$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private static final int TIMEOUT_MS = 15000;

    public static final class By {
        /** {@code lang}: мова його лаунчера, {@code uk} чи {@code en}; порожньо: невідома. */
        public final String nick, uuid, avatar, lang;
        public final List<String> badges;

        /** 25.12.2026: ці слова написав він ({@link com.gummer.launcher.manage.DescTranslate#wrote}). */
        By wrote(String... texts) {
            com.gummer.launcher.manage.DescTranslate.wrote(lang, texts);
            return this;
        }

        By(JsonNode n) {
            lang = n.path("lang").asText("");
            nick = n.path("nick").asText("");
            uuid = n.path("uuid").asText("");
            avatar = n.path("avatar").asText("");
            badges = Cosmetics.learn(nick, Community.badgesOf(n.path("b")));
        }

        public boolean mine() {
            ServerAccount.Login l = ServerAccount.saved();
            return l != null && l.nick.equalsIgnoreCase(nick);
        }
    }

    /** Схематика з файлу на ПК у тому ж вигляді, що й публікація. */
    public static Item schem(String title, com.gummer.launcher.schem.Schem s, long size) {
        return Item.file(title, s, size);
    }

    public static final class Item {
        public final String id, kind, title, about, mc, loader, sha, state;
        /** Скільки модів (0: невідомо). */
        public final int mods;
        /** Вигляд лаунчера для інтерфейсу; моди, яких немає на сайтах (через кому); версія модлоадера. */
        public final String look, missing, loaderVersion;
        /** Схематика: формат файлу, розміри, кількість блоків, моди, чиї блоки в ній є, і чи є командні блоки. */
        public final String format;
        public final int w, h, l, blocks;
        public final List<String> needs;
        public final boolean commands;
        /** 27.12.2026: скін з тонкими руками. */
        public final boolean slim;
        public final long size, created, updated;
        public final int[] shots;
        public final int likes, got, comments;
        /** 22.12.2026: перегляди, по одному з адреси (клік по публікації). */
        public final int views;
        /** 22.12.2026: інтерфейс з рухомими картинками; коли знято його анімацію для сторінки (0: немає, {@link Hub#clip}). */
        public final boolean moving;
        public final long clip;
        /** 21.12.2026: середня оцінка (0: ще ніхто) і скільки оцінок. */
        public final double rating;
        public final int votes;
        /** 21.12.2026: номер версії файлу, росте з кожним «Оновити збірку» автора. */
        public final int ver;
        /** Категорії збірки ({@link Find#TAGS}). */
        public final List<String> tags;
        /** 21.12.2026: теги, які написав сам автор (у збірок і в інтерфейсів). */
        public final List<String> utags;
        public final By by;

        /** 29.12.2026: схематика з файлу на ПК, а не з сервера: для «Додати в збірку». */
        private static Item file(String title, com.gummer.launcher.schem.Schem s, long size) {
            com.fasterxml.jackson.databind.node.ObjectNode n = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            n.put("id", "file-" + Integer.toHexString((title + size).hashCode())).put("kind", SCHEM).put("title", title).put("mc", s.gameVersion()).put("size", size);
            n.putObject("by").put("nick", "");
            n.putObject("meta").put("fmt", s.format).put("w", s.w).put("h", s.h).put("l", s.l).put("blocks", s.blocks)
                    .put("ns", String.join(",", s.mods)).put("cmd", s.commands ? "1" : "");
            return new Item(n);
        }

        Item(JsonNode n) {
            id = n.path("id").asText("");
            kind = n.path("kind").asText(BUILD);
            title = n.path("title").asText("");
            about = n.path("about").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            sha = n.path("sha").asText("");
            state = n.path("state").asText("live");
            JsonNode m = n.path("meta");
            mods = m.path("mods").asInt(0);
            look = m.path("look").asText("");
            missing = m.path("missing").asText("");
            loaderVersion = m.path("loaderv").asText("");
            format = m.path("fmt").asText("");
            w = m.path("w").asInt(0);
            h = m.path("h").asInt(0);
            l = m.path("l").asInt(0);
            blocks = m.path("blocks").asInt(0);
            List<String> ns = new ArrayList<String>();
            for (String x : m.path("ns").asText("").split(",")) if (x.matches("[a-z0-9_.-]{1,64}")) ns.add(x);
            needs = Collections.unmodifiableList(ns);
            commands = "1".equals(m.path("cmd").asText(""));
            slim = "1".equals(m.path("slim").asText(""));
            size = n.path("size").asLong(0);
            created = n.path("created").asLong(0);
            updated = n.path("updated").asLong(0);
            shots = new int[n.path("shots").size()];
            for (int i = 0; i < shots.length; i++) shots[i] = n.path("shots").get(i).asInt(0);
            likes = n.path("likes").asInt(0);
            got = n.path("got").asInt(0);
            comments = n.path("comments").asInt(0);
            views = n.path("views").asInt(0);
            moving = n.path("anim").asInt(0) == 1;
            clip = n.path("clip").asLong(0);
            rating = n.path("rating").asDouble(0);
            votes = n.path("votes").asInt(0);
            ver = n.path("ver").asInt(1);
            List<String> t = new ArrayList<String>();
            for (JsonNode x : n.path("tags")) t.add(x.asText(""));
            tags = Collections.unmodifiableList(t);
            utags = Find.list(n.path("utags"));
            by = new By(n.path("by")).wrote(title, about);
        }

        public boolean isLook() {
            return LOOK.equals(kind);
        }

        public boolean isSchem() {
            return SCHEM.equals(kind);
        }

        /** Збірка: у неї є моди, версії та «Грати». */
        public boolean isBuild() {
            return !isLook() && !isSchem() && !isSkin();
        }

        /** 27.12.2026: скін гравця. */
        public boolean isSkin() {
            return SKIN.equals(kind);
        }

        public boolean hidden() {
            return "hidden".equals(state);
        }

        /** Під яким номером пам'ятається моя збірка, встановлена з цієї публікації ({@link FriendJoin}). */
        public String key() {
            return "pub-" + id;
        }

        /** Як запрошення від автора: та сама перевірка і встановлення, що в збірки від друга. */
        public Friends.Invite toInvite() {
            return toInvite(key());
        }

        /** {@code key}: під яким номером запам'ятати встановлену збірку. */
        public Friends.Invite toInvite(String key) {
            Friends.Invite i = new Friends.Invite(key, by.nick, title, "", mc, loader, 0, 0, "accepted", false, null);
            i.packReady = true;
            i.packSize = size;
            i.packSha = sha;
            return i;
        }
    }

    public static final class Comment {
        public final long cid, at;
        public final String text;
        public final By by;

        Comment(JsonNode n) {
            cid = n.path("cid").asLong(0);
            at = n.path("at").asLong(0);
            text = n.path("text").asText("");
            by = new By(n.path("by")).wrote(text);
        }
    }

    /** Версія публікації і що про неї написав автор ({@link #news} порожньо: нічого). */
    public static final class Version {
        public final int ver;
        public final long at;
        public final String news, mc, loader;

        Version(JsonNode n) {
            ver = n.path("ver").asInt(1);
            at = n.path("at").asLong(0);
            news = n.path("news").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
        }
    }

    private static List<Version> versionList(JsonNode arr) {
        List<Version> l = new ArrayList<Version>();
        for (JsonNode v : arr) l.add(new Version(v));
        return Collections.unmodifiableList(l);
    }

    /** Остання версія публікації з даними її файлу і список версій від новішої. */
    public static final class Versions {
        public final int ver;
        public final long size, at;
        public final String sha, mc, loader;
        public final List<Version> list;

        Versions(JsonNode n) {
            ver = n.path("ver").asInt(1);
            size = n.path("size").asLong(0);
            at = n.path("at").asLong(0);
            sha = n.path("sha").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            list = versionList(n.path("versions"));
        }
    }

    /** Мод збірки на її сторінці: назва і проєкт на Modrinth чи CurseForge (null і 0: невідомо). */
    public static final class Mod {
        public final String name, project;
        public final int curse;

        public Mod(String name, String project, int curse) {
            this.name = name;
            this.project = project;
            this.curse = curse;
        }
    }

    public static final class Page {
        public final List<Item> items;
        public final int total;
        public final boolean more;
        /** «Вибір редакції» цієї вкладки (лише з першою сторінкою без пошуку), null: не обрано. */
        public final Item pick;
        /** Значення фільтрів і скільки їх (лише з першою сторінкою), інакше null. */
        public final java.util.Map<String, List<Find.Facet>> facets;

        Page(JsonNode n) {
            facets = Find.facets(n);
            pick = n.path("pick").isObject() ? new Item(n.path("pick")) : null;
            items = items(n.path("items"));
            total = n.path("total").asInt(items.size());
            more = n.path("more").asBoolean(false);
        }
    }

    public static final class Info {
        public final Item item;
        public final List<Comment> comments;
        /** Це зараз «Вибір редакції». */
        public final boolean pick;
        /** Версії від новішої. */
        public final List<Version> versions;

        Info(JsonNode n) {
            versions = versionList(n.path("versions"));
            pick = n.path("pick").asBoolean(false);
            item = new Item(n.path("pub"));
            List<Comment> l = new ArrayList<Comment>();
            for (JsonNode c : n.path("list")) l.add(new Comment(c));
            comments = Collections.unmodifiableList(l);
        }
    }

    /** Мої публікації (і сховані) та те, що я вподобав. */
    public static final class Mine {
        public final List<Item> items;
        public final Set<String> liked = new HashSet<String>();
        /** 21.12.2026: мої оцінки, id → зірки. */
        public final java.util.Map<String, Integer> rated = new java.util.HashMap<String, Integer>();
        /** 21.12.2026: що лежить у «Моїй колекції». */
        public final Set<String> saved = new HashSet<String>();

        Mine(JsonNode n) {
            items = items(n.path("items"));
            for (JsonNode l : n.path("liked")) liked.add(l.asText());
            for (JsonNode l : n.path("saved")) saved.add(l.asText());
            java.util.Iterator<java.util.Map.Entry<String, JsonNode>> it = n.path("rated").fields();
            while (it.hasNext()) {
                java.util.Map.Entry<String, JsonNode> e = it.next();
                rated.put(e.getKey(), e.getValue().asInt(0));
            }
        }
    }

    private Hub() {
    }

    private static List<Item> items(JsonNode arr) {
        List<Item> l = new ArrayList<Item>();
        for (JsonNode i : arr) l.add(new Item(i));
        return Collections.unmodifiableList(l);
    }

    public static Page list(String kind, Find f, int page) throws IOException {
        String[] a = f.args(kind, page);
        return new Page(f.login() ? Friends.ask("pub_find", a) : Friends.api().socialPublic("pub_list", TIMEOUT_MS, a));
    }

    public static Info info(String id) throws IOException {
        return info(id, false);
    }

    /** 22.12.2026: {@code view} - гравець клацнув по публікації, сервер зарахує перегляд (один з адреси). */
    public static Info info(String id, boolean view) throws IOException {
        return new Info(view ? Friends.api().socialPublic("pub_info", TIMEOUT_MS, "id", id, "view", "1")
                : Friends.api().socialPublic("pub_info", TIMEOUT_MS, "id", id));
    }

    /**
     * 21.12.2026: «Моя колекція». Збережене залишається, навіть коли автор видалить публікацію ({@link Item#state}
     * {@code gone}: її немає в пошуку, але встановити можна) чи модератор прибере ({@code hidden}: встановити не можна).
     */
    public static boolean save(String id, boolean on) throws IOException {
        return Friends.ask("pub_save", "id", id, "on", on ? "1" : "0").path("saved").asBoolean(false);
    }

    public static List<Item> saved() throws IOException {
        return items(Friends.ask("pub_saved").path("items"));
    }

    /** Сторінка збереженої публікації, і тієї, якої вже немає в «Спільноті». */
    public static Info infoSaved(String id) throws IOException {
        return new Info(Friends.ask("pub_info_c", "id", id, "view", "1"));
    }

    /** Версії публікації, без входу: їх питає і збірка, встановлена зі «Спільноти» ({@code HubPack}). */
    public static Versions versions(String id) throws IOException {
        return new Versions(Friends.api().socialPublic("pub_vers", TIMEOUT_MS, "id", id));
    }

    public static List<Mod> mods(String id) throws IOException {
        List<Mod> l = new ArrayList<Mod>();
        for (JsonNode m : Friends.api().socialPublic("pub_mods", TIMEOUT_MS, "id", id).path("mods")) {
            l.add(new Mod(m.path("n").asText(""), m.path("p").asText(null), m.path("c").asInt(0)));
        }
        return l;
    }

    /** «Що змінилось» для наступного {@link #upload} цієї ж публікації. */
    public static void next(String id, String news) throws IOException {
        Friends.ask("pub_next", "id", id, "news", news);
    }

    /** Автор побачив сповіщення про коментарі до цих номерів; {@code likes}: і підсумок вподобайок. */
    public static void seen(long pubs, long shots, long wall, long wallSaid, boolean likes) throws IOException {
        Friends.ask("pub_seen", "c", String.valueOf(pubs), "s", String.valueOf(shots), "w", String.valueOf(wall), "wc", String.valueOf(wallSaid), "l", likes ? "1" : "0");
    }

    public static Mine mine() throws IOException {
        return new Mine(Friends.ask("pub_mine"));
    }

    /** Зробити публікацію «Вибором редакції» своєї вкладки чи зняти (лише той, хто пише новини, {@link Forum#newsWriter()}). */
    public static void pick(String id, boolean on) throws IOException {
        Friends.ask("pub_pick", "id", id, "on", on ? "1" : "0");
    }

    /** Картинка публікації (JPEG); {@code thumb}: мініатюра до 640x400. */
    public static byte[] image(String id, int n, boolean thumb) throws IOException {
        return FriendTransfer.bytes("pub_img", 8 * 1024 * 1024, "id", id, "n", String.valueOf(n), "t", thumb ? "1" : "0");
    }

    /** Номер «скріншота» для {@link #shot}, під яким іде GIF: як рухається інтерфейс. Лише після {@link #upload}. */
    public static final int CLIP = 90;
    /** Більший GIF сервер не прийме (LH_CLIP_BYTES). */
    public static final int CLIP_MAX = 4 << 20;

    /** Анімація інтерфейсу (GIF), якщо {@link Item#clip} не 0. */
    public static byte[] clip(String id) throws IOException {
        return FriendTransfer.bytes("pub_img", CLIP_MAX, "id", id, "m", "1");
    }

    /** Чернетка; далі {@link #upload}, {@link #shot} і {@link #done}. */
    public static String create(String kind, String title, String about, String mc, String loader, int mods, String look, String missing,
                                String loaderVersion, String tags, String utags) throws IOException {
        return Friends.ask("pub_new", "kind", kind, "title", title, "about", about, "tags", tags, "utags", utags, "mc", mc == null ? "" : mc,
                "loader", loader == null ? "" : loader, "meta", meta(mods, look, missing, loaderVersion)).path("id").asText("");
    }

    /** Нові дані файлу після {@link #upload} у вже опубліковану збірку чи інтерфейс (текст лишається). */
    public static void refreshMeta(Item i, String mc, String loader, int mods, String look, String missing, String loaderVersion) throws IOException {
        Friends.ask("pub_edit", "id", i.id, "title", i.title, "about", i.about, "mc", mc == null ? "" : mc,
                "loader", loader == null ? "" : loader, "meta", meta(mods, look, missing, loaderVersion));
    }

    /** Чернетка схематики; далі так само {@link #upload}, {@link #shot} і {@link #done}. */
    public static String createSchem(String title, String about, String mc, com.gummer.launcher.schem.Schem s, String tags, String utags) throws IOException {
        return Friends.ask("pub_new", "kind", SCHEM, "title", title, "about", about, "tags", tags, "utags", utags, "mc", mc == null ? "" : mc,
                "loader", "", "meta", meta(s)).path("id").asText("");
    }

    /**
     * 27.12.2026: опублікувати скін ({@code png} 64x64). Сервер записує файл заново і сам малює картинку публікації, тож
     * {@link #shot} тут не потрібен. Повертає номер публікації.
     */
    public static String publishSkin(String title, String about, boolean slim, String tags, String utags, byte[] png, File temp) throws IOException, InterruptedException {
        temp.mkdirs();
        File f = File.createTempFile("skin", ".png", temp);
        String id = "";
        boolean ok = false;
        try {
            java.nio.file.Files.write(f.toPath(), png);
            id = Friends.ask("pub_new", "kind", SKIN, "title", title, "about", about, "tags", tags, "utags", utags, "mc", "", "loader", "",
                    "meta", slim ? "{\"slim\":\"1\"}" : "{}").path("id").asText("");
            if (id.isEmpty()) throw FriendTransfer.error("server_error");
            FriendTransfer.upload("pub_upload", id, f, SKIN_MAX, "skin_invalid", n -> {
            });
            done(id);
            ok = true;
            return id;
        } finally {
            f.delete();
            if (!ok && !id.isEmpty()) {
                try {
                    delete(id); // чернетка без файла нікому не потрібна
                } catch (IOException ignored) {
                    // сервер прибере покинуту чернетку за добу
                }
            }
        }
    }

    static final int SKIN_MAX = 65536;

    /** PNG скіна для фігурки: «вдягнув» не рахується. */
    public static byte[] skin(String id) throws IOException {
        return FriendTransfer.bytes("pub_img", SKIN_MAX * 2, "id", id, "p", "1");
    }

    /** PNG скіна, який гравець вдягає, скачує чи забирає у «Мої скіни»: автор побачить це в лічильнику. */
    public static byte[] takeSkin(String id) throws IOException {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) throw FriendTransfer.error("token_invalid");
        return FriendTransfer.bytes("pub_get", SKIN_MAX * 2, "id", id, "token", l.token);
    }

    /** Нові дані файлу опублікованої схематики. */
    public static void refreshSchem(Item i, String mc, com.gummer.launcher.schem.Schem s) throws IOException {
        Friends.ask("pub_edit", "id", i.id, "title", i.title, "about", i.about, "mc", mc == null ? "" : mc, "loader", "", "meta", meta(s));
    }

    private static String meta(com.gummer.launcher.schem.Schem s) {
        ObjectNode m = new ObjectMapper().createObjectNode();
        m.put("w", String.valueOf(s.w));
        m.put("h", String.valueOf(s.h));
        m.put("l", String.valueOf(s.l));
        if (s.blocks > 0) m.put("blocks", String.valueOf(s.blocks));
        StringBuilder ns = new StringBuilder();
        for (String x : s.mods) if (ns.length() + x.length() < 290) ns.append(ns.length() > 0 ? "," : "").append(x);
        if (ns.length() > 0) m.put("ns", ns.toString());
        return m.toString();
    }

    private static String meta(int mods, String look, String missing, String loaderVersion) {
        ObjectNode m = new ObjectMapper().createObjectNode();
        if (mods > 0) m.put("mods", String.valueOf(mods));
        if (look != null && !look.isEmpty()) m.put("look", look);
        if (missing != null && !missing.isEmpty()) m.put("missing", missing);
        if (loaderVersion != null && !loaderVersion.isEmpty()) m.put("loaderv", loaderVersion);
        return m.toString();
    }

    /** Свою публікацію; модератор (сервер перевіряє) будь-чию. */
    public static void edit(String id, String title, String about, String tags, String utags) throws IOException {
        Friends.ask("pub_edit", "id", id, "title", title, "about", about, "tags", tags, "utags", utags);
    }

    public static void delete(String id) throws IOException {
        Friends.ask("pub_delete", "id", id);
    }

    public static void upload(String id, String kind, File f, LongConsumer progress) throws IOException, InterruptedException {
        FriendTransfer.upload("pub_upload", id, f, LOOK.equals(kind) ? LOOK_MAX : SCHEM.equals(kind) ? SCHEM_MAX : BUILD_MAX, "pub_too_big", progress);
    }

    public static void shot(String id, int n, byte[] data) throws IOException {
        FriendTransfer.post("pub_shot", id, n, data);
    }

    public static void shotDelete(String id, int n) throws IOException {
        Friends.ask("pub_shot_del", "id", id, "n", String.valueOf(n));
    }

    public static void done(String id) throws IOException {
        Friends.ask("pub_done", "id", id);
    }

    public static void download(Item i, File target, LongConsumer progress) throws IOException, InterruptedException {
        download(i.id, i.size, i.sha, target, progress);
    }

    public static void download(String id, long size, String sha, File target, LongConsumer progress) throws IOException, InterruptedException {
        FriendTransfer.download("pub_get", id, size, sha, target, progress);
    }

    /** 21.12.2026: оцінка 1-5, 0 знімає. */
    public static Rating rate(String id, int stars) throws IOException {
        return Rating.of(Friends.ask("pub_rate", "id", id, "stars", String.valueOf(stars)));
    }

    public static int like(String id, boolean on) throws IOException {
        return Friends.ask("pub_like", "id", id, "on", on ? "1" : "0").path("likes").asInt(0);
    }

    public static void comment(String id, String text) throws IOException {
        Friends.ask("pub_comment", "id", id, "text", text);
    }

    public static void commentDelete(long cid) throws IOException {
        Friends.ask("pub_comment_del", "cid", String.valueOf(cid));
    }

    public static void report(String id, String reason) throws IOException {
        Friends.ask("pub_report", "id", id, "reason", reason);
    }

    public static void reportComment(long cid, String reason) throws IOException {
        Friends.ask("pub_report", "cid", String.valueOf(cid), "reason", reason);
    }

    /** Модератор: сховати публікацію від усіх чи повернути. */
    public static void modHide(String id, boolean hide) throws IOException {
        Friends.ask("pub_mod", "id", id, "op", hide ? "hide" : "unhide");
    }
}
