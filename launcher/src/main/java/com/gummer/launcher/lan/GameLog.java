/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.lan;

import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 31.12.2026 (тікет #791): нові рядки запущеної гри, з {@code logs/latest.log} і з файла нашого агента
 * ({@code logs/gummer-lan.log}). Рядки агента {@code [GummerLAN]} є в latest.log лише там, де гра переписує туди System.out
 * (Fabric, Quilt, Forge до 1.16, ваніль від 1.11). На Forge від 1.17, NeoForge і у ванілі 1.8 - 1.10 їх немає, тож адреси
 * відкритого світу, і від e4mc.link, і від нашого ретранслятора, лаунчер не бачив, друзі чекали на світ даремно (#734, #791).
 * Файл агента є: рядки агента беруться лише з нього, інакше кожен прийшов би двічі.
 */
@Log
public final class GameLog {

    static final String AGENT_FILE = "gummer-lan.log";
    private static final String AGENT = "[GummerLAN]";

    private final File game, agent;
    private final long since;
    private final Tail gameTail = new Tail(), agentTail = new Tail();

    /** @param since latest.log минулого запуску не читаємо: гра створює новий на старті */
    public GameLog(Instance instance, long since) {
        File dir = new File(instance.getContentDir(), "logs");
        this.game = new File(dir, "latest.log");
        this.agent = new File(dir, AGENT_FILE);
        this.since = since;
    }

    /** Файл агента для нового запуску, без рядків минулого; {@code null}: немає де. */
    static File fresh(Instance instance) {
        if (instance == null || instance.getContentDir() == null) return null;
        File f = new File(new File(instance.getContentDir(), "logs"), AGENT_FILE);
        try {
            Files.deleteIfExists(f.toPath());
            return f;
        } catch (IOException e) {
            log.info("Could not remove the old agent log, reading latest.log only: " + e);
            return null;
        }
    }

    /** Гра вже пише журнал цього запуску. */
    public boolean started() {
        return game.isFile() && game.lastModified() >= since - 2000L;
    }

    /** Нові повні рядки з минулого виклику, спершу гри, далі агента. */
    public List<String> lines() {
        List<String> out = new ArrayList<String>();
        if (!started()) return out;
        boolean own = agent.isFile();
        for (String s : gameTail.next(game)) if (!own || !s.contains(AGENT)) out.add(s);
        if (own) out.addAll(agentTail.next(agent));
        return out;
    }

    /**
     * Адреса світу, відкритого в цій грі до цієї миті, або null. Читає журнали з початку, далі {@link #lines} дає лише нове.
     * Агент називає і відкриття, і закриття свого тунелю, тож його слово перше; без нього адресу дав мод збірки.
     */
    public String opened() {
        if (!started()) return null;
        String theirs = gameTail.last(game, !agent.isFile()), ours = agentTail.last(agent, true);
        return ours != null ? ours : theirs;
    }

    /** Що сказав агент цієї гри; порожньо, якщо його файла немає. */
    static String agent(Instance instance) {
        File f = new File(new File(instance.getContentDir(), "logs"), AGENT_FILE);
        try {
            return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    /** Усе, що сказали гра і агент; порожньо, якщо журналу немає. */
    static String text(Instance instance) throws IOException {
        File dir = new File(instance.getContentDir(), "logs");
        StringBuilder sb = new StringBuilder();
        for (String n : new String[]{"latest.log", AGENT_FILE}) {
            File f = new File(dir, n);
            if (f.isFile()) sb.append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).append('\n');
        }
        return sb.toString();
    }

    private static final int CHUNK = 1 << 20;

    private static final class Tail {
        private long pos;
        private final StringBuilder rest = new StringBuilder();

        /** Адреса, яку файл назвав останньою і після якої світ не закривався. */
        String last(File f, boolean agentToo) {
            String open = null;
            for (long before = -1; f.isFile() && pos != before && pos < f.length(); ) {
                before = pos;
                for (String s : next(f, pos + CHUNK)) {
                    if (!agentToo && s.contains(AGENT)) continue;
                    java.util.regex.Matcher m = com.gummer.launcher.account.WorldWatch.OPENED.matcher(s);
                    if (m.find()) open = m.group(1).toLowerCase(java.util.Locale.ROOT);
                    else if (com.gummer.launcher.account.WorldWatch.CLOSED.matcher(s).find()) open = null;
                }
            }
            return open;
        }

        List<String> next(File f) {
            return next(f, Long.MAX_VALUE);
        }

        private List<String> next(File f, long upTo) {
            List<String> out = new ArrayList<String>();
            long len = Math.min(f.length(), upTo);
            if (len < pos) pos = 0; // новий файл
            if (len == pos) return out;
            rest.append(read(f, pos, len));
            pos = len;
            int nl = rest.lastIndexOf("\n");
            if (nl < 0) return out;
            for (String s : rest.substring(0, nl).split("\n")) out.add(s);
            rest.delete(0, nl + 1);
            return out;
        }

        /** Нові байти файлу, не більше 1 МБ за раз (лог з тисячами рядків на старті). */
        private static String read(File f, long from, long to) {
            long start = Math.max(from, to - CHUNK);
            try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                byte[] buf = new byte[(int) (to - start)];
                raf.seek(start);
                raf.readFully(buf);
                return new String(buf, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "";
            }
        }
    }
}
