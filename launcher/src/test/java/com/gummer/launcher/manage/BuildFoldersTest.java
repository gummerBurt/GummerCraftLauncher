package com.gummer.launcher.manage;

import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

/** Без LauncherPrefs.init: налаштування лише в пам'яті, файлу немає. */
public class BuildFoldersTest {

    @Test
    public void folders() {
        LauncherPrefs.set("buildFolders", "");
        assertNull(BuildFolders.create("  ", Collections.<String>emptyList()));
        String a = BuildFolders.create("Виживання", Arrays.asList("x", "y"));
        String b = BuildFolders.create("Дуже довга назва папки для збірок гравця", Arrays.asList("y", "z"));
        assertNotEquals(a, b);
        assertEquals("[x]", BuildFolders.byId(a).builds.toString()); // збірка лише в одній папці
        assertEquals("[y, z]", BuildFolders.byId(b).builds.toString());
        assertTrue(BuildFolders.byId(b).name.length() <= BuildFolders.MAX_NAME);
        BuildFolders.put("x", b, "z");
        assertEquals("[y, x, z]", BuildFolders.byId(b).builds.toString());
        BuildFolders.setBuilds(b, Arrays.asList("z", "y", "чужа"));
        assertEquals("[z, y, x]", BuildFolders.byId(b).builds.toString());
        BuildFolders.setOrder(Arrays.asList("f:" + b, "b:q", "f:" + a));
        assertEquals(b, BuildFolders.list().get(0).id); // меню в тій самій послідовності
        BuildFolders.move(a, b);
        assertEquals(a, BuildFolders.list().get(0).id);
        assertEquals("[f:" + a + ", b:q, f:" + b + "]", BuildFolders.order().toString());
        LauncherPrefs.set("desktopPinned", "q\nz");
        BuildFolders.renamed("z", "z2");
        BuildFolders.renamed("q", "q2");
        assertEquals("[z2, y, x]", BuildFolders.byId(b).builds.toString());
        assertTrue(BuildFolders.order().contains("b:q2"));
        assertEquals("q2\nz2", LauncherPrefs.getString("desktopPinned", ""));
        BuildFolders.put("y", null, null);
        assertNull(BuildFolders.folderOf("y"));
        BuildFolders.delete(b);
        assertNull(BuildFolders.byId(b));
        assertNull(BuildFolders.folderOf("z2"));
        assertEquals(1, BuildFolders.list().size());
        assertTrue(BuildFolders.starred("z2"));
        assertFalse(BuildFolders.starred("z"));
        BuildFolders.moveSection(Arrays.asList("fabric", "forge", "neoforge"), "neoforge", "fabric");
        BuildFolders.moveSection(Arrays.asList("neoforge", "forge"), "neoforge", null); // fabric зараз не встановлено
        assertEquals("[fabric, forge, neoforge]", BuildFolders.sections().toString());
        assertEquals(1, BuildFolders.list().size());
        BuildFolders.resetSections();
        assertTrue(BuildFolders.sections().isEmpty());
        LauncherPrefs.set("buildFolders", "{зіпсовано");
        assertTrue(BuildFolders.list().isEmpty());
        LauncherPrefs.set("buildFolders", "");
    }

    /** 16.12.2026: папки і розділи меню в одному порядку; нова папка, якої ще немає в порядку, не стрибає в кінець. */
    @Test
    public void mixedOrder() {
        LauncherPrefs.set("buildFolders", "");
        String a = BuildFolders.create("A", Collections.<String>emptyList());
        String b = BuildFolders.create("B", Collections.<String>emptyList());
        BuildFolders.moveSection(Arrays.asList("forge", "neoforge", "fabric"), "neoforge", "forge"); // збережено без папок
        // на екрані: папки над розділами; B між Forge і Fabric
        BuildFolders.moveSection(Arrays.asList("folder:" + a, "folder:" + b, "neoforge", "forge", "fabric"), "folder:" + b, "fabric");
        assertEquals("[folder:" + a + ", neoforge, forge, folder:" + b + ", fabric]", BuildFolders.sections().toString());
        BuildFolders.delete(a);
        assertEquals("[neoforge, forge, folder:" + b + ", fabric]", BuildFolders.sections().toString());
        LauncherPrefs.set("buildFolders", "");
    }

    /** 16.12.2026: порядок збірок у звичайному розділі. */
    @Test
    public void insideSection() {
        LauncherPrefs.set("buildFolders", "");
        String a = BuildFolders.create("A", Arrays.asList("w"));
        BuildFolders.moveInside("fabric", Arrays.asList("x", "y", "z"), "z", "x");
        assertEquals("[z, x, y]", BuildFolders.inside("fabric").toString());
        assertTrue(BuildFolders.inside("forge").isEmpty());
        BuildFolders.moveInside("fabric", Arrays.asList("z", "y"), "z", null); // x зараз у папці: лишається біля сусіда
        assertEquals("[x, y, z]", BuildFolders.inside("fabric").toString());
        BuildFolders.moveInside("fabric", Arrays.asList("x", "y", "z"), "w", "y"); // з папки на місце
        assertEquals("[x, w, y, z]", BuildFolders.inside("fabric").toString());
        assertNull(BuildFolders.folderOf("w"));
        BuildFolders.renamed("y", "y2");
        assertEquals("[x, w, y2, z]", BuildFolders.inside("fabric").toString());
        BuildFolders.setColor(a, "#112233"); // інша зміна порядку не стирає
        assertEquals("[x, w, y2, z]", BuildFolders.inside("fabric").toString());
        BuildFolders.resetInside("fabric");
        assertTrue(BuildFolders.inside("fabric").isEmpty());
        LauncherPrefs.set("buildFolders", "");
    }

    /** 16.12.2026: колір і значок папки, сховані збірки, нотатки. */
    @Test
    public void look() {
        LauncherPrefs.set("buildFolders", "");
        String a = BuildFolders.create("Виживання", Arrays.asList("x", "y"));
        BuildFolders.setColor(a, "#e5484d");
        BuildFolders.setIcon(a, "SWORD");
        BuildFolders.rename(a, "Хардкор");
        assertEquals("#E5484D", BuildFolders.byId(a).color); // назва змінилась, колір і значок лишились
        assertEquals("SWORD", BuildFolders.byId(a).icon);
        BuildFolders.setColor(a, "червоний");
        assertNull(BuildFolders.byId(a).color);
        BuildFolders.setIcon(a, null);
        assertNull(BuildFolders.byId(a).icon);

        BuildFolders.setHidden("x", true);
        assertTrue(BuildFolders.hidden("x"));
        assertEquals("[y]", BuildFolders.byId(a).builds.toString()); // схована збірка виходить з папки
        assertEquals(1, BuildFolders.hiddenCount());
        BuildFolders.renamed("x", "x2");
        assertTrue(BuildFolders.hidden("x2"));
        BuildFolders.setHidden("x2", false);
        assertFalse(BuildFolders.hidden("x2"));

        BuildFolders.setNote("y", "  з   Мішею,  хардкор, день 47 і ще дуже багато слів понад сорок знаків  ");
        String json = LauncherPrefs.getString("buildFolders", "");
        assertTrue(json, json.contains("\"y\":\"з Мішею, хардкор, день 47 і ще дуже бага\"")); // 40 знаків
        BuildFolders.renamed("y", "y2");
        assertTrue(LauncherPrefs.getString("buildFolders", "").contains("\"y2\":"));
        BuildFolders.setNote("y2", "   ");
        assertFalse(LauncherPrefs.getString("buildFolders", "").contains("\"y2\":"));
        LauncherPrefs.set("buildFolders", "");
    }
}
