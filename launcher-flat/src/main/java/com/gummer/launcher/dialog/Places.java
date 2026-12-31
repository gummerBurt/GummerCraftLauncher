/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.awt.Window;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026 (гаммер: «3 топ», «4 топ»): усі місця лаунчера одним списком: розділи налаштувань, вкладки «Керування збіркою»,
 * каталоги, спільнота. Ним користуються пошук ({@link QuickFind}) і посилання в чаті: {@code #нова-збірка} стає посиланням,
 * яке відкриває це місце. Нове місце додавати сюди, воно з'явиться в обох.
 */
final class Places {

    /** Ключ місця (як у {@link QuickAccess.Item#key}), посилання українською та англійською, далі інші назви того самого.
     * Усі працюють будь-якою мовою, а підказка пропонує перші дві. */
    private static final String[][] TAGS = {
            {"build", "нова-збірка", "new-build"},
            {"downloads", "завантаження", "downloads"},
            {"mods", "моди", "mods"},
            {"packs", "модпаки", "modpacks"},
            {"maps", "мапи", "maps"},
            {"shaders", "шейдери", "shaders"},
            {"rps", "ресурспаки", "resourcepacks"},
            {"schems", "схематики", "schematics"},
            {"skin", "скін", "skin"},
            {"friend", "гра-з-другом", "play-with-friend"},
            {"myServer", "гк-хост", "gc-host", "мій-сервер", "my-server", "хост", "host"}, // 31.12.2026 (гаммер: «ти не додав # для хоста»)
            {"server", "створити-сервер", "create-server"},
            {"import", "імпорт", "import"},
            {"importFile", "збірка-з-файлу", "build-from-file"},
            {"friendLink", "посилання-друга", "friend-link"},
            {"myMods", "мої-моди", "my-mods"},
            {"myRps", "мої-ресурспаки", "my-resourcepacks"},
            {"myShaders", "мої-шейдери", "my-shaders"},
            {"worlds", "світи", "worlds"},
            {"shots", "скріншоти", "screenshots"},
            {"perf", "фпс", "fps"},
            {"versions", "версії", "versions"},
            {"impex", "експорт", "export"},
            {"mySchems", "мої-схематики", "my-schematics"},
            {"helper", "помічник", "helper"},
            {"memory", "оперативка", "memory"},
            {"settings", "налаштування", "settings"},
            {"notify", "сповіщення", "notifications"},
            {"privacy", "приватність", "privacy"},
            {"advanced", "додатково", "advanced"},
            {"support", "підтримка", "support"},
            {"chat", "чат", "chat"},
            {"people", "друзі", "friends"},
            {"party", "приватне-лобі", "private-lobby"},
            {"lobby", "публічні-лобі", "public-lobbies"},
            {"hub", "спільнота", "community"},
            {"forum", "обговорення", "discussions"},
            {"news", "новини", "news"},
            {"shop", "крамничка", "shop"},
            {"cosmetics", "прикраси", "cosmetics"},
    };

    private static final Map<String, String> BY_TAG = new LinkedHashMap<String, String>();

    static {
        for (String[] t : TAGS) for (int i = 1; i < t.length; i++) BY_TAG.put(t[i], t[0]);
    }

    private Places() {
    }

    /** Чи є таке місце: {@code #тег} без решітки. */
    static boolean known(String tag) {
        return BY_TAG.containsKey(tag.toLowerCase(Locale.ROOT));
    }

    static String keyOf(String tag) {
        return BY_TAG.get(tag.toLowerCase(Locale.ROOT));
    }

    /** Посилання на місце мовою лаунчера, з решіткою; null: посилання немає. */
    static String tag(String key) {
        boolean uk = "uk".equals(com.skcraft.launcher.util.SharedLocale.getLocale().getLanguage());
        for (String[] t : TAGS) if (t[0].equals(key)) return "#" + t[uk ? 1 : 2];
        return null;
    }

    private static Window owner() {
        return CommunityDock.mainWindow();
    }

    // ------------------------------------------------------------------ список

    /** Усе, що було в пошуку й раніше (плитки «Головної»), і решта місць. {@code recent}: збірки, остання запущена перша. */
    static List<QuickAccess.Item> all(List<Instance> recent) {
        List<QuickAccess.Item> out = usual(recent);
        out.addAll(rest(recent));
        return out;
    }

    /** Те, що пошук показує одразу, ще до першої літери. */
    static List<QuickAccess.Item> usual(List<Instance> recent) {
        List<QuickAccess.Item> out = QuickAccess.add();
        out.add(0, QuickAccess.build());
        out.addAll(QuickAccess.more(recent.subList(0, Math.min(4, recent.size()))));
        return out;
    }

    /** Місця, яких немає серед плиток «Головної». У пошуку видно, лише коли їх шукають. */
    static List<QuickAccess.Item> rest(List<Instance> recent) {
        List<QuickAccess.Item> out = new ArrayList<QuickAccess.Item>();
        out.add(new QuickAccess.Item(FunIcon.Kind.DOWNLOAD, "downloads", DownloadsPage::open));
        if (UiHooks.importPack != null) out.add(new QuickAccess.Item(FunIcon.Kind.FOLDER, "importFile", Places::importFile));
        if (BuildShare.launcher != null) {
            out.add(new QuickAccess.Item(FunIcon.Kind.FRIENDS, "friendLink", () -> HostGuest.paste(owner(), BuildShare.launcher)));
        }
        Instance in = build(recent);
        if (in != null && UiHooks.managePage != null) {
            String where = tr("quick.go.inBuild", LaunchBar.titleOf(in));
            manage(out, FunIcon.Kind.PICKAXE, "myMods", where, in, InstanceManageDialog.MODS);
            manage(out, FunIcon.Kind.PALETTE, "myRps", where, in, InstanceManageDialog.RESOURCEPACKS);
            manage(out, FunIcon.Kind.SUN, "myShaders", where, in, InstanceManageDialog.SHADERS);
            manage(out, FunIcon.Kind.GRASS, "worlds", where, in, InstanceManageDialog.WORLDS);
            manage(out, FunIcon.Kind.CAMERA, "shots", where, in, InstanceManageDialog.SCREENSHOTS);
            manage(out, FunIcon.Kind.BLUEPRINT, "mySchems", where, in, InstanceManageDialog.SCHEMS);
            manage(out, FunIcon.Kind.ROCKET, "perf", where, in, InstanceManageDialog.PERF);
            manage(out, FunIcon.Kind.COPY, "versions", where, in, InstanceManageDialog.VERSIONS);
            manage(out, FunIcon.Kind.SEND, "impex", where, in, InstanceManageDialog.IMPEX);
            if (UiHooks.openHelper != null) {
                out.add(new QuickAccess.Item(FunIcon.Kind.WRENCH, "helper", where, () -> UiHooks.openHelper.run(owner(), in)));
            }
        }
        settings(out, FunIcon.Kind.COMPUTER, "memory", ConfigurationDialogFlat.JAVA);
        settings(out, FunIcon.Kind.WRENCH, "settings", ConfigurationDialogFlat.GENERAL);
        settings(out, FunIcon.Kind.MAIL, "notify", ConfigurationDialogFlat.NOTIFY);
        settings(out, FunIcon.Kind.SHIELD, "privacy", ConfigurationDialogFlat.PRIVACY);
        settings(out, FunIcon.Kind.WRENCH, "advanced", ConfigurationDialogFlat.ADVANCED);
        if (UiHooks.support != null) {
            out.add(new QuickAccess.Item(FunIcon.Kind.BUOY, "support", () -> UiHooks.support.open(owner(), null, null)));
        }
        return out;
    }

    /**
     * 30.12.2026 (гаммер: «Додай в пошук: рамка, фон, шапка, колір повідомлення і всякі ключові слова котрі вестимуть в
     * крамничку»): сама «Крамничка» і кожен її розділ. Назви прикрас («корона», «сакура») теж слова пошуку.
     */
    static List<QuickAccess.Item> shop() {
        List<QuickAccess.Item> out = new ArrayList<QuickAccess.Item>();
        out.add(new QuickAccess.Item(FunIcon.Kind.SHOP, "shop", tr("shop.title"), tr("quick.section"), tr("quick.shop.all.words"), () -> Shop.open(owner(), null)));
        com.gummer.launcher.account.Cosmetics.Mine m = com.gummer.launcher.account.Cosmetics.mineNow();
        for (final String g : Wardrobe.GROUPS) {
            StringBuilder words = new StringBuilder(tr("quick.shop." + g + ".words"));
            if (m != null) for (com.gummer.launcher.account.Cosmetics.Item i : m.items) if (i.sale && Wardrobe.in(g, i)) words.append(' ').append(tr("cos.item." + i.id));
            out.add(new QuickAccess.Item(FunIcon.Kind.SHOP, "shop." + g, tr("cos.slot." + g), tr("shop.title"), words.toString(), () -> Shop.open(owner(), g)));
        }
        return out;
    }

    /** Збірка з .mrpack чи .zip: вибрати файл, далі як завжди. */
    private static void importFile() {
        java.io.File f = new com.gummer.launcher.swing.NativeFileDialog(owner()).title(tr("mrpack.chooseTitle"))
                .filter("Modrinth, CurseForge (.mrpack, .zip)", "mrpack", "zip").openFile();
        if (f != null) FriendInvite.trusted(owner(), BuildShare.launcher, f, x -> UiHooks.importPack.accept(x));
    }

    private static void manage(List<QuickAccess.Item> out, FunIcon.Kind icon, String key, String where, final Instance in, final int page) {
        out.add(new QuickAccess.Item(icon, key, where, () -> {
            DownloadsPage.close();
            UiHooks.managePage.open(in, page);
        }));
    }

    private static void settings(List<QuickAccess.Item> out, FunIcon.Kind icon, String key, final int page) {
        if (UiHooks.openSettings != null) out.add(new QuickAccess.Item(icon, key, tr("options.title"), () -> UiHooks.openSettings.accept(page)));
    }

    /** Збірка, про яку йдеться: обрана в головному вікні, інакше остання запущена. */
    private static Instance build(List<Instance> recent) {
        Instance s = LaunchBar.selected();
        if (s != null && s.isLocal() && s.isInstalled() && !com.skcraft.launcher.swing.InstanceTableModel.isBrowser(s)
                && !com.skcraft.launcher.swing.InstanceTableModel.isDesktopRow(s)) return s;
        return recent.isEmpty() ? null : recent.get(0);
    }

    /** Встановлені збірки, остання запущена перша. */
    static List<Instance> recent() {
        List<Instance> out = new ArrayList<Instance>();
        Launcher l = BuildShare.launcher;
        if (l == null) return out;
        synchronized (l.getInstances()) {
            for (Instance i : l.getInstances().getInstances()) if (i.isInstalled()) out.add(i);
        }
        Collections.sort(out, (a, b) -> Long.compare(at(b), at(a)));
        return out;
    }

    private static long at(Instance in) {
        return in.getLastAccessed() == null ? 0 : in.getLastAccessed().getTime();
    }

    // ------------------------------------------------------------------ перехід

    private static CommunityDock.Section section(String key) {
        switch (key) {
            case "chat": return CommunityDock.Section.CHAT;
            case "people": return CommunityDock.Section.PEOPLE;
            case "party": return CommunityDock.Section.PARTY;
            case "lobby": return CommunityDock.Section.LOBBY;
            case "hub": return CommunityDock.Section.HUB;
            case "forum": return CommunityDock.Section.FORUM;
            case "news": return CommunityDock.Section.NEWS;
            default: return null;
        }
    }

    /** Назва місця для підказки в чаті; null: зараз туди не потрапити. */
    static String title(String key, List<QuickAccess.Item> items) {
        CommunityDock.Section s = section(key);
        if (s != null) return tr(s.key("title"));
        if (key.equals("shop")) return Cosmetics.mineNow() == null ? null : tr("shop.title");
        if (key.equals("cosmetics")) return Cosmetics.mineNow() == null ? null : tr("cos.title");
        for (QuickAccess.Item i : items) if (i.key.equals(key)) return i.title;
        return null;
    }

    /** Клік по {@code #тегу} в чаті. Потік Swing. */
    static void go(String tag) {
        String key = keyOf(tag);
        if (key == null) return;
        CommunityDock.Section s = section(key);
        if (s != null) {
            CommunityDock.openSection(s);
            return;
        }
        if (RunningGame.any() && GameOverlay.showing()) { // вікна лаунчера під час гри не видно
            Toasts.quiet(FunIcon.Kind.HAND, tr("quick.go.later"), tr("quick.go.laterText"), null);
            return;
        }
        if (key.equals("shop") || key.equals("cosmetics")) {
            if (Cosmetics.mineNow() == null) CommunityDock.needLogin();
            else if (key.equals("shop")) Shop.open(owner());
            else Wardrobe.open(owner());
            return;
        }
        for (QuickAccess.Item i : all(recent())) {
            if (!i.key.equals(key)) continue;
            i.run.run();
            return;
        }
        // вкладка збірки, а збірки ще немає жодної
        Toasts.quiet(FunIcon.Kind.BOX, tr("quick.go.noBuild"), tr("quick.go.noBuildText"), BuildWizard::open);
    }

    /** Підказки до набраного після решітки: {тег, назва місця}. */
    static List<String[]> hints(String typed, int most) {
        String q = typed.toLowerCase(Locale.ROOT);
        List<QuickAccess.Item> items = all(recent());
        List<String[]> first = new ArrayList<String[]>(), rest = new ArrayList<String[]>();
        for (String[] t : TAGS) {
            String title = title(t[0], items);
            if (title == null) continue;
            String tag = tag(t[0]);
            boolean starts = false;
            for (int i = 1; i < t.length; i++) starts |= t[i].startsWith(q);
            if (starts) first.add(new String[]{tag, title});
            else if (q.length() > 1 && (tag.contains(q) || title.toLowerCase(Locale.ROOT).contains(q))) rest.add(new String[]{tag, title});
        }
        first.addAll(rest);
        return first.subList(0, Math.min(most, first.size()));
    }

    /** Для тестів: усі ключі, для яких є посилання. */
    static List<String> keys() {
        List<String> out = new ArrayList<String>();
        for (String[] t : TAGS) out.add(t[0]);
        return out;
    }
}
