/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 27.12.2026 (тікет #717): файл версії на Modrinth, який справді є модом. Лаунчер брав той, що позначено {@code primary}, а
 * автор Forgematica 0.4.3 для 1.21.1 позначив так {@code forgematica-0.4.3+mc1.21.1-sources.jar} (лише код мода, жодного
 * класу), сам мод у версії другим. У збірку ставився код, і схематики не працювали. Тепер {@code -sources}, {@code -javadoc}
 * і {@code -dev} беруться, лише якщо іншого jar у версії немає, а вже поставлені «Помічник» замінює на мод.
 */
public final class SourcesJar {

    private static final Pattern AUX = Pattern.compile("[-_.](sources?|javadocs?|dev)\\.jar$");

    private SourcesJar() {
    }

    /** Додатковий файл автора за назвою: код, документація, збірка для розробників. */
    static boolean auxiliary(String fileName) {
        return fileName != null && AUX.matcher(fileName.toLowerCase(Locale.ROOT)).find();
    }

    /** Головний файл версії Modrinth: {@code primary} чи перший, а якщо це додатковий файл, то сам мод. null: файлів немає. */
    public static JsonNode mainFile(JsonNode version) {
        JsonNode main = null, mod = null;
        for (JsonNode f : version.path("files")) {
            if (main == null || f.path("primary").asBoolean(false) && !main.path("primary").asBoolean(false)) main = f;
            String n = f.path("filename").asText("");
            if (mod == null && n.toLowerCase(Locale.ROOT).endsWith(".jar") && !auxiliary(n)) mod = f;
        }
        return main != null && mod != null && auxiliary(main.path("filename").asText("")) ? mod : main;
    }

    /** Jar з кодом чи документацією замість мода: назва додаткового файлу і жодного класу всередині. */
    static boolean noClasses(File jar) {
        if (!auxiliary(jar.getName())) return false;
        try (ZipFile z = new ZipFile(jar)) {
            boolean code = false;
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                String n = en.nextElement().getName();
                if (n.endsWith(".class") || n.endsWith(".jar")) return false;
                code |= n.endsWith(".java") || n.endsWith(".kt") || n.endsWith(".html");
            }
            return code;
        } catch (IOException | RuntimeException e) {
            return false; // битий jar: це BROKEN_JAR
        }
    }

    /** Увімкнені моди гравця, замість яких стоїть лише їхній код. */
    static List<InstanceMods.Mod> find(Instance instance) {
        List<InstanceMods.Mod> out = new ArrayList<InstanceMods.Mod>();
        if (!BuildDoctor.supported(instance)) return out;
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (m.enabled && !m.locked && m.source != InstanceMods.Source.PACK && m.file.isFile() && noClasses(m.file)) out.add(m);
        }
        return out;
    }
}
