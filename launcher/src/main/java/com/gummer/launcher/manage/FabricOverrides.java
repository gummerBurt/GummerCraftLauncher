/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 20.12.2026 (тікет #521, Prominence II: Hasturian Era 4.2.0): {@code config/fabric_loader_dependencies.json}, яким
 * автор модпака сам змінює залежності модів, і Fabric Loader слухає саме його. У Prominence II там
 * {@code create_questing: -depends ftbquests}, а лаунчер читав лише jar.
 * <p>
 * 21.12.2026 (тікет #557, та сама збірка): гра без FTB Quests НЕ йде. Create Questing на старті завжди звертається до
 * FTB Library ({@code ThemeSetup.setup}), і без неї вона падає; у #521 вона запускалась лише тому, що Помічник Create
 * Questing вимкнув. Тому такі перевірені в jar залежності ({@link #HARD}) лаунчер вважає обов'язковими завжди.
 * <p>
 * Формат Fabric: {@code overrides.<id мода>.<depends|breaks|...>}: без знака замінює весь список, {@code -} прибирає
 * названі id, {@code +} додає. Quilt цього файлу не читає. Битий файл: наче його немає (Fabric з ним гру не запустить
 * і скаже про це сам).
 */
public final class FabricOverrides {

    static final FabricOverrides NONE = new FabricOverrides(null);
    private static final String FILE = "config/fabric_loader_dependencies.json";
    private static final long MAX = 1024 * 1024;
    /** шлях -> {час зміни, розмір, прочитане}: вікно «Моди» питає на кожну літеру пошуку. */
    private static final Map<String, Object[]> CACHE = new ConcurrentHashMap<String, Object[]>();

    /** Мод -> залежність, без якої він валить гру на старті, навіть якщо автор модпака її зняв (перевірено в коді мода). */
    private static final Map<String, String> HARD = java.util.Collections.singletonMap("create_questing", "ftbquests");

    /** Справді обов'язкова залежність цього мода (id) або null. */
    public static String hard(String modId) {
        return modId == null ? null : HARD.get(modId.toLowerCase(Locale.ROOT));
    }

    private final JsonNode mods;

    private FabricOverrides(JsonNode mods) {
        this.mods = mods;
    }

    public static FabricOverrides of(Instance instance, String loader) {
        if (instance == null || !"fabric".equals(loader) || instance.peekDir() == null) return NONE;
        File f = new File(instance.peekContentDir(), FILE); // лише читання
        long time = f.lastModified(), size = f.length();
        if (!f.isFile() || size == 0 || size > MAX) return NONE;
        Object[] c = CACHE.get(f.getPath());
        if (c != null && (Long) c[0] == time && (Long) c[1] == size) return (FabricOverrides) c[2];
        FabricOverrides out = NONE;
        try {
            JsonNode n = com.gummer.launcher.util.Json.newMapper().readTree(f).path("overrides");
            if (n.isObject() && n.size() > 0) out = new FabricOverrides(n);
        } catch (IOException | RuntimeException e) {
            // битий файл: перевіряємо за описами модів, як раніше
        }
        CACHE.put(f.getPath(), new Object[]{time, size, out});
        return out;
    }

    private JsonNode node(ModInfo mi, String key) {
        if (mods == null || mi == null || mi.id == null) return com.fasterxml.jackson.databind.node.MissingNode.getInstance();
        return mods.path(mi.id).path(key);
    }

    private static boolean has(JsonNode n, String id) {
        for (Iterator<String> it = n.fieldNames(); it.hasNext(); ) if (it.next().trim().equalsIgnoreCase(id)) return true;
        return false;
    }

    /** Обов'язкові залежності мода після змін автора модпака. */
    Set<String> depends(ModInfo mi, Set<String> own) {
        JsonNode all = node(mi, "depends"), less = node(mi, "-depends"), more = node(mi, "+depends");
        if (!all.isObject() && !less.isObject() && !more.isObject()) return own;
        Set<String> out = new LinkedHashSet<String>();
        if (all.isObject()) add(out, all);
        else out.addAll(own);
        for (Iterator<String> it = out.iterator(); it.hasNext(); ) if (has(less, it.next())) it.remove();
        add(out, more);
        String must = hard(mi.id);
        if (must != null && own.contains(must)) out.add(must);
        return out;
    }

    private static void add(Set<String> out, JsonNode n) {
        for (Iterator<String> it = n.fieldNames(); it.hasNext(); ) {
            String id = it.next().trim().toLowerCase(Locale.ROOT);
            if (!id.isEmpty() && !ModInfo.isSystem(id)) out.add(id);
        }
    }

    /**
     * Чи змінив автор модпака умову {@code kind} («depends», «breaks») цього мода на мод {@code id}: тоді версія з jar
     * вже не та, яку перевірить Fabric, і лаунчер за нею нічого не каже.
     */
    boolean changed(ModInfo mi, String kind, String id) {
        return node(mi, kind).isObject() || has(node(mi, "-" + kind), id) || has(node(mi, "+" + kind), id);
    }
}
