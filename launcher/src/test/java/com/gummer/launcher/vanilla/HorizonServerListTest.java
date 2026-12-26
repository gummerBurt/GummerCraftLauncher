/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.vanilla;

import com.gummer.launcher.vanilla.VanillaDefaults.ListValue;
import com.gummer.launcher.vanilla.VanillaDefaults.Tag;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Список серверів «Vanilla (Rust)»: GummerCraft є, «Horizon Official» немає, записи гравця не чіпаються. */
public class HorizonServerListTest {

    private static final String GC = "GummerCraft=play.gummercraft.fun";
    private static final String OFFICIAL = "Horizon Official=play.playhorizon.dev";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void newBuildGetsOnlyGummerCraft() throws Exception {
        File dir = new File(tmp.getRoot(), "minecraft");
        VanillaDefaults.applyHorizonServer(dir);
        assertEquals(Collections.singletonList(GC), read(dir));
        // за цією позначкою Horizon вважає, що свій сервер уже пропонував
        assertEquals("play.playhorizon.dev\n",
                new String(Files.readAllBytes(new File(dir, "horizon_official_server.txt").toPath()), "UTF-8"));
    }

    @Test
    public void playedBuildLosesTheOfficialServerOnce() throws Exception {
        File dir = tmp.getRoot();
        write(dir, OFFICIAL, "Mine=127.0.0.1:2");
        VanillaDefaults.applyHorizonServer(dir);
        assertEquals(Arrays.asList(GC, "Mine=127.0.0.1:2"), read(dir));
        // гравець сам додав його знову, а наш видалив: це його вибір
        write(dir, OFFICIAL);
        VanillaDefaults.applyHorizonServer(dir);
        assertEquals(Collections.singletonList(OFFICIAL), read(dir));
    }

    @Test
    public void officialServerGoesEvenWhenGummerCraftIsThere() throws Exception {
        File dir = tmp.getRoot();
        write(dir, OFFICIAL, GC);
        VanillaDefaults.applyHorizonServer(dir);
        assertEquals(Collections.singletonList(GC), read(dir));
    }

    @Test
    public void entriesOfThePlayerStay() throws Exception {
        File dir = tmp.getRoot();
        write(dir, "SMP=play.playhorizon.dev", "Horizon Official=example.org");
        VanillaDefaults.applyHorizonServer(dir);
        assertEquals(Arrays.asList(GC, "SMP=play.playhorizon.dev", "Horizon Official=example.org"), read(dir));
    }

    @Test
    public void plainVanillaDoesNotTouchHorizon() throws Exception {
        File dir = tmp.getRoot();
        write(dir, OFFICIAL);
        VanillaDefaults.applyServer(dir);
        assertEquals(Arrays.asList(GC, OFFICIAL), read(dir));
        assertFalse(new File(dir, "horizon_official_server.txt").exists());
    }

    @Test
    public void playersOwnServerIsAddedOnce() throws Exception {
        File dir = tmp.getRoot();
        write(dir, GC);
        VanillaDefaults.addServer(dir, "Мій сервер", "my.host.gummercraft.fun:25699");
        VanillaDefaults.addServer(dir, "Інша назва", "my.host.gummercraft.fun:25699");
        assertEquals(Arrays.asList("Мій сервер=my.host.gummercraft.fun:25699", GC), read(dir));
    }

    @Test
    public void hiddenEntryOfTheGameBecomesVisible() throws Exception {
        File dir = tmp.getRoot();
        Map<String, Tag> e = new LinkedHashMap<String, Tag>();
        e.put("name", new Tag(VanillaDefaults.TAG_STRING, "Сервер Minecraft"));
        e.put("ip", new Tag(VanillaDefaults.TAG_STRING, "my.host.gummercraft.fun:25699"));
        e.put("hidden", new Tag(VanillaDefaults.TAG_BYTE, (byte) 1));
        List<Object> items = new ArrayList<Object>();
        items.add(e);
        save(dir, items);
        VanillaDefaults.addServer(dir, "Мій сервер", "my.host.gummercraft.fun:25699");
        assertEquals(Arrays.asList("Мій сервер=my.host.gummercraft.fun:25699"), read(dir));
        VanillaDefaults.addServer(dir, "Інша назва", "my.host.gummercraft.fun:25699");
        assertEquals(Arrays.asList("Мій сервер=my.host.gummercraft.fun:25699"), read(dir));
    }

    private static void write(File dir, String... servers) throws IOException {
        List<Object> items = new ArrayList<Object>();
        for (String s : servers) {
            Map<String, Tag> e = new LinkedHashMap<String, Tag>();
            e.put("ip", new Tag(VanillaDefaults.TAG_STRING, s.substring(s.indexOf('=') + 1)));
            e.put("name", new Tag(VanillaDefaults.TAG_STRING, s.substring(0, s.indexOf('='))));
            items.add(e);
        }
        save(dir, items);
    }

    private static void save(File dir, List<Object> items) throws IOException {
        Map<String, Tag> root = new LinkedHashMap<String, Tag>();
        root.put("servers", new Tag(VanillaDefaults.TAG_LIST, new ListValue(VanillaDefaults.TAG_COMPOUND, items)));
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(new File(dir, "servers.dat")))) {
            out.writeByte(VanillaDefaults.TAG_COMPOUND);
            out.writeUTF("");
            VanillaDefaults.writeCompound(out, root);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> read(File dir) throws IOException {
        List<String> out = new ArrayList<String>();
        try (DataInputStream in = new DataInputStream(new FileInputStream(new File(dir, "servers.dat")))) {
            in.readByte();
            in.readUTF();
            for (Object o : ((ListValue) VanillaDefaults.readCompound(in).get("servers").value).items) {
                Map<String, Tag> e = (Map<String, Tag>) o;
                out.add(e.get("name").value + "=" + e.get("ip").value);
            }
        }
        return out;
    }
}
