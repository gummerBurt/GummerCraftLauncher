/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.stats;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 28.12.2026: де саме впала гра, коли причину не визначено (14% збоїв модпаків) або вікно помилок модів виду {@code other}
 * (7%). З тексту помилки береться лише клас винятку і пакет коду, з якого він вилетів, наприклад
 * {@code java.lang.NullPointerException} і {@code net.coderbot.iris}: за ними видно, для чого писати правило
 * {@link com.gummer.launcher.crash.CrashAnalyzer}. Тексту повідомлення, шляхів, назв файлів і ніків тут немає: клас і
 * пакет мають складатись лише з літер, цифр, крапок і підкреслень, інакше поле порожнє.
 */
final class ErrorSpot {

    /** Повна назва класу винятку на початку рядка, після «Caused by: » чи після заголовка рядка лога. */
    private static final Pattern HEAD = Pattern.compile(
            "(?:^|[\\s\\]:])((?:[a-z_][A-Za-z0-9_]{0,40}\\.){1,10}[A-Z][A-Za-z0-9_$]{0,60}(?:Exception|Error|Throwable|Failure|Crash))(?=[:\\s]|$)");
    /** «at TRANSFORMER/tacz@1.1.6/com.tacz.guns.X.y(X.java:87)»: пакет без назви модуля, класу і методу. */
    private static final Pattern FRAME = Pattern.compile(
            "^\\s*at (?:[^\\s()]*/)?((?:[a-z_][A-Za-z0-9_]*\\.)+)[A-Za-z_$][^\\s(]*\\([^)]*\\)?");
    private static final Pattern ANY_FRAME = Pattern.compile("^\\s*at \\S+\\(");
    /** Код гри, модлоадера, Java і спільних бібліотек: винний майже завжди хтось інший вище. */
    private static final String[] COMMON = {"java.", "javax.", "jdk.", "sun.", "com.sun.", "net.minecraft.", "com.mojang.",
            "net.minecraftforge.", "net.neoforged.", "net.fabricmc.loader.", "org.quiltmc.loader.", "cpw.mods.", "org.spongepowered.",
            "com.llamalad7.", "org.lwjgl.", "org.objectweb.", "com.google.", "it.unimi.", "io.netty.", "org.apache.", "org.slf4j.",
            "org.joml.", "oshi.", "org.multimc.", "com.electronwill."};
    /** Рядки, з яких модлоадер починає розповідь про справжню причину: помилка поруч з ними важливіша за решту в лозі. */
    private static final Pattern FATAL = Pattern.compile("---- Minecraft Crash Report ----|has failed to load correctly|Failed to create mod instance"
            + "|Could not execute entrypoint|Exception caught during firing event|encountered an error during the|Mixin apply (?:for mod \\S+ )?failed"
            + "|Mixin transformation of|Failed to load a jar file|Failed to start|Exception in thread \"main\"|Unreported exception thrown"
            + "|Failure message:|Uncaught exception in thread|Game crashed", Pattern.CASE_INSENSITIVE);
    /** Збої, яких повно в журналі справної гри: оновлення модів, скіни, перевірка акаунта. */
    private static final Pattern NOISE = Pattern.compile("java[.]net[.]|javax[.]net[.]|javax[.]naming[.]|authlib|realmsclient"
            + "|HttpTimeout|UnknownHost|MinecraftClientHttp|ClosedByInterrupt|MicrophoneException");

    /** Клас винятку, наприклад {@code java.lang.NullPointerException}, або порожньо. */
    final String error;
    /** Пакет до трьох частин, наприклад {@code net.coderbot.iris}, або порожньо. */
    final String place;

    private ErrorSpot(String error, String place) {
        this.error = error;
        this.place = place;
    }

    /** Один виняток зі своїм стеком; {@code cause}: рядок «Caused by», продовження попереднього. */
    private static final class Trace {
        String error;
        boolean cause, fatal;
        /** Останній рядок стека в тексті. */
        int end;
        String mod, any;
    }

    /** Скільки рядків від кінця журналу помилка ще може бути причиною (далі гра жила і після неї). */
    private static final int NEAR_END = 40;

    /**
     * Помилка з тексту, або null: жодної, що схожа на причину. {@code report}: це звіт про збій. У журналі повно винятків
     * справної гри, тому там береться лише помилка поруч з фатальним рядком ({@link #FATAL}) або в самому кінці.
     */
    static ErrorSpot of(String text, boolean report) {
        if (text == null || text.isEmpty()) return null;
        String[] lines = text.split("\\r?\\n");
        List<Trace> all = traces(lines);
        int best = -1, bestScore = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).cause) continue;
            boolean noise = NOISE.matcher(all.get(i).error).find();
            for (int k = i + 1; k < all.size() && all.get(k).cause; k++) noise |= NOISE.matcher(all.get(k).error).find();
            if (noise || !report && !all.get(i).fatal && all.get(i).end < lines.length - NEAR_END) continue;
            int score = all.get(i).fatal ? 2 : 1;
            // з важливих перша: далі сиплються її наслідки; з решти остання, вона найближча до кінця гри
            if (score > bestScore || score == bestScore && score < 2) {
                best = i;
                bestScore = score;
            }
        }
        if (best < 0) return null;
        // найглибша причина: зовнішні винятки лише обгортка модлоадера
        int last = best;
        while (last + 1 < all.size() && all.get(last + 1).cause) last++;
        String place = "";
        for (int i = last; i >= best && place.isEmpty(); i--) if (all.get(i).mod != null) place = all.get(i).mod;
        if (place.isEmpty() && all.get(last).any != null) place = all.get(last).any;
        return new ErrorSpot(all.get(last).error, place);
    }

    private static List<Trace> traces(String[] lines) {
        List<Trace> out = new ArrayList<Trace>();
        int fatalAt = -100;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (FATAL.matcher(line).find()) fatalAt = i;
            if (line.length() > 4000 || ANY_FRAME.matcher(line).find()) continue;
            Matcher m = HEAD.matcher(line);
            if (!m.find()) continue;
            // стек починається одразу або після кількох рядків повідомлення
            int at = i + 1;
            while (at < lines.length && at <= i + 12 && !ANY_FRAME.matcher(lines[at]).find()) {
                if (HEAD.matcher(lines[at]).find()) break;
                at++;
            }
            if (at >= lines.length || !ANY_FRAME.matcher(lines[at]).find()) continue;
            Trace t = new Trace();
            t.error = m.group(1);
            t.cause = line.trim().startsWith("Caused by:") && !out.isEmpty();
            t.fatal = i - fatalAt <= 8;
            for (; at < lines.length && ANY_FRAME.matcher(lines[at]).find(); at++) {
                Matcher f = FRAME.matcher(lines[at]);
                if (!f.find()) continue;
                String pack = f.group(1);
                boolean common = false;
                for (String c : COMMON) common |= pack.startsWith(c);
                if (!common && t.mod == null) t.mod = three(pack);
                else if (t.any == null && !pack.startsWith("java.") && !pack.startsWith("jdk.") && !pack.startsWith("sun.")) t.any = three(pack);
            }
            t.end = at;
            out.add(t);
            i = at - 1;
        }
        return out;
    }

    /** «net.coderbot.iris.pipeline.» -> «net.coderbot.iris». */
    private static String three(String pack) {
        String[] p = pack.split("\\.");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < p.length && i < 3; i++) b.append(i == 0 ? "" : ".").append(p[i]);
        return b.length() > 80 ? b.substring(0, 80) : b.toString();
    }

    /** Для запиту: {@code &ec=клас&ep=пакет}. {@code report}: текст звіту про збій або null, {@code log}: журнал гри. */
    static String query(String report, String log) {
        ErrorSpot s = of(report, true);
        if (s == null) s = of(log, false);
        if (s == null) return "&ec=none";
        return "&ec=" + s.error.replace('$', '_') + (s.place.isEmpty() ? "" : "&ep=" + s.place);
    }
}
