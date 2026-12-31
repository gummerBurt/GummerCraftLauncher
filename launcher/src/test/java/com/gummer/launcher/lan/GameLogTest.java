/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/** 31.12.2026, тікет #791: на Forge 1.20.1 рядків агента немає в latest.log, і адреса світу не доходила до друзів. */
public class GameLogTest {
    private static final String SERVING = "[31груд.2026 03:26:17.254] [Render thread/INFO] [net.minecraft.client.server.IntegratedServer/]: Started serving on 62670\n";
    private static final String ADDRESS = "[GummerLAN] Domain assigned: email-joyfully.eu.e4mc.link\n";
    /** Fabric: гра переписує вивід агента у свій журнал (#730). */
    private static final String WRAPPED = "[14:36:53] [GummerLAN tunnel/INFO]: [STDOUT]: " + ADDRESS;

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-gamelog").toFile();
        assertTrue(new File(dir, "minecraft/logs").mkdirs());
        Instance i = new Instance();
        i.setName("gamelog-" + dir.getName());
        i.setDir(dir);
        return i;
    }

    private static File log(Instance i, String name) {
        return new File(new File(i.getContentDir(), "logs"), name);
    }

    private static void add(File f, String s) throws Exception {
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static List<String> events(GameLog said) {
        final List<String> out = new ArrayList<String>();
        HostWatch w = HostWatch.start(null, (e, v) -> out.add(e + " " + v));
        for (String l : said.lines()) w.scan(l);
        return out;
    }

    @Test
    public void forgeAddressComesFromTheAgentFile() throws Exception {
        Instance i = build();
        long start = System.currentTimeMillis();
        File agent = GameLog.fresh(i);
        add(log(i, "latest.log"), SERVING);
        GameLog said = new GameLog(i, start);
        assertEquals(Arrays.asList("LAN_OPEN 62670"), events(said));
        add(agent, ADDRESS);
        assertEquals(Arrays.asList("ADDRESS email-joyfully.eu.e4mc.link"), events(said));
        assertEquals(Collections.emptyList(), said.lines());
        add(agent, "[GummerLAN] the world is no longer publicly hosted\n");
        assertEquals(Arrays.asList("WORLD_CLOSED "), events(said));
    }

    /**
     * Запобіжник: e4mc.link лежить, адресу дає наш ретранслятор. Її каже лише агент, тож на Forge і NeoForge вона є тільки в
     * його файлі; так само нова адреса після обриву посеред гри.
     */
    @Test
    public void ownRelayAddressOnForge() throws Exception {
        Instance i = build();
        long start = System.currentTimeMillis();
        File agent = GameLog.fresh(i);
        add(log(i, "latest.log"), SERVING);
        GameLog said = new GameLog(i, start);
        add(agent, "[GummerLAN] no internet address yet, trying again: java.net.ConnectException: Connection refused: getsockopt\n"
                + "[GummerLAN] Domain assigned: upheld-clammy.world.gummercraft.fun\n");
        assertEquals(Arrays.asList("LAN_OPEN 62670", "ADDRESS_LOST ", "ADDRESS upheld-clammy.world.gummercraft.fun"), events(said));
        add(agent, "[GummerLAN] relay connection lost, trying again: timeout\n[GummerLAN] Domain reassigned: other-name.world.gummercraft.fun\n");
        assertEquals(Arrays.asList("ADDRESS_LOST ", "ADDRESS other-name.world.gummercraft.fun"), events(said));
    }

    /**
     * Рядки агента шукати лише через {@link GameLog}: хто читає latest.log сам, той на Forge від 1.17, NeoForge і
     * Minecraft 1.8 - 1.10 їх не побачить (#734, #791).
     */
    @Test
    public void agentLinesAreReadOnlyThroughGameLog() throws Exception {
        File src = new File("src/main/java");
        if (!src.isDirectory()) src = new File("launcher/src/main/java");
        assertTrue("no sources at " + src.getAbsolutePath(), src.isDirectory());
        List<String> wrong = new ArrayList<String>();
        try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(src.toPath())) {
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) all::iterator) {
                if (!p.toString().endsWith(".java") || p.endsWith("GameLog.java")) continue;
                String code = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
                boolean agent = code.contains("GummerLAN\\") || code.contains("[GummerLAN]") || code.contains("OPENED.matcher(") || code.contains("assigned: ");
                if (agent && code.contains("\"latest.log\"")) wrong.add(p.getFileName().toString());
            }
        }
        assertEquals("read the agent lines through GameLog", Collections.emptyList(), wrong);
    }

    private static final String MOD = "[03:26:18] [e4mc-init/INFO] (e4mc) Domain assigned: from-the-mod.eu.e4mc.link\n";
    private static final String SPARE = "[GummerLAN] Domain assigned: spare-way.world.gummercraft.fun\n";

    private static String opened(Instance i, String game, String agent) throws Exception {
        File a = GameLog.fresh(i);
        Files.write(log(i, "latest.log").toPath(), game.getBytes(StandardCharsets.UTF_8));
        if (agent != null) add(a, agent);
        return new GameLog(i, System.currentTimeMillis()).opened();
    }

    /** Лаунчер відкрили, коли гра вже йде: адреса світу, відкритого до цього, хто б її не дав. */
    @Test
    public void worldOpenedBeforeTheLauncher() throws Exception {
        Instance i = build();
        String on = "[GummerLAN] agent on\n", gone = "[GummerLAN] the world is no longer publicly hosted\n", stop = "[Server thread/INFO]: Stopping server\n";
        assertEquals("agent", "email-joyfully.eu.e4mc.link", opened(i, SERVING, on + ADDRESS));
        assertEquals("the world is closed", null, opened(i, SERVING + stop, on + ADDRESS + gone));
        assertEquals("the mod", "from-the-mod.eu.e4mc.link", opened(i, SERVING + MOD, on));
        assertEquals("no agent", "from-the-mod.eu.e4mc.link", opened(i, SERVING + MOD, null));
        assertEquals("the mod failed later", "spare-way.world.gummercraft.fun", opened(i, SERVING + MOD, on + SPARE));
        assertEquals("next world, the mod works again", "from-the-mod.eu.e4mc.link", opened(i, SERVING + stop + SERVING + MOD, on + SPARE + gone));
        assertEquals("nothing opened", null, opened(i, "[main/INFO]: Setting user: A\n", on));
    }

    /** Журнал модпака на кілька мегабайтів, адреса на початку; далі приходить лише нове. */
    @Test
    public void addressAtTheStartOfABigLog() throws Exception {
        Instance i = build();
        StringBuilder sb = new StringBuilder(MOD);
        while (sb.length() < 3 << 20) sb.append("[main/WARN]: Шум мода, рядок ").append(sb.length()).append('\n');
        Files.write(log(i, "latest.log").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        GameLog said = new GameLog(i, System.currentTimeMillis());
        assertEquals("from-the-mod.eu.e4mc.link", said.opened());
        assertEquals(Collections.emptyList(), said.lines());
        add(log(i, "latest.log"), SERVING);
        assertEquals(Arrays.asList("LAN_OPEN 62670"), events(said));
    }

    /** Порт світу, відкритого гравцем через Esc, на кожному поколінні гри. */
    @Test
    public void worldOpenedByHandOnOldVersions() throws Exception {
        for (String s : new String[]{"[03:26:17] [Client thread/INFO]: Started on 62670", "[03:26:17] [Server thread/INFO]: Started serving on 62670",
                "[03:26:17] [Render thread/INFO]: Published LAN server on port 62670"}) {
            Instance i = build();
            GameLog said = new GameLog(i, System.currentTimeMillis());
            add(log(i, "latest.log"), s + "\n[03:26:18] [Web/INFO]: Webserver started on 8123\n");
            assertEquals(Arrays.asList("LAN_OPEN 62670"), events(said));
        }
    }

    /** Де рядок є в обох файлах, подія одна. Без файла агента працює latest.log. */
    @Test
    public void fabricAddressComesOnce() throws Exception {
        Instance i = build();
        long start = System.currentTimeMillis();
        add(log(i, "latest.log"), WRAPPED);
        assertEquals(Arrays.asList("ADDRESS email-joyfully.eu.e4mc.link"), events(new GameLog(i, start)));
        add(GameLog.fresh(i), ADDRESS);
        assertEquals(Arrays.asList("ADDRESS email-joyfully.eu.e4mc.link"), events(new GameLog(i, start)));
    }

    /** Рядки минулого запуску не беруться, а недописаний рядок чекає кінця. */
    @Test
    public void oldRunAndHalfLine() throws Exception {
        Instance i = build();
        add(log(i, GameLog.AGENT_FILE), ADDRESS);
        assertTrue(log(i, "latest.log").createNewFile());
        assertTrue(log(i, "latest.log").setLastModified(System.currentTimeMillis() - 60_000));
        GameLog said = new GameLog(i, System.currentTimeMillis());
        assertFalse(said.started());
        assertEquals(Collections.emptyList(), said.lines());
        File agent = GameLog.fresh(i);
        assertFalse(agent.exists());
        add(log(i, "latest.log"), "Started serv");
        assertEquals(Collections.emptyList(), said.lines());
        add(log(i, "latest.log"), "ing on 55001\n");
        assertEquals(Arrays.asList("LAN_OPEN 55001"), events(said));
    }

    /** Гість на Forge: «світ не відкрився» і «гра пішла за адресою» теж з файла агента. */
    @Test
    public void guestOnForge() throws Exception {
        Instance i = build();
        add(log(i, "latest.log"), "Setting user: A\n");
        assertFalse(EarlyJoin.closed(i));
        add(log(i, GameLog.AGENT_FILE), "[GummerLAN] the game is ready, waiting for the friend's world\n[GummerLAN] the friend's world is open, joining a:1\n");
        assertEquals(1, EarlyJoin.state(GameLog.text(i)));
        add(log(i, GameLog.AGENT_FILE), "[GummerLAN] closing the game\n");
        assertTrue(EarlyJoin.closed(i));
    }
}
