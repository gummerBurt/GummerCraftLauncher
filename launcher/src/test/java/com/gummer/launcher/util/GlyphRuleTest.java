package com.gummer.launcher.util;

import org.junit.Test;

import java.awt.Font;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * 29.12.2026: у чаті замість «▸» малювалась рамка: такого символу в Inter немає, а запасний шрифт у кожній системі свій.
 * Символи в написах (не емодзі, їх малює Emoji картинками) мають бути в самому шрифті лаунчера.
 */
public class GlyphRuleTest {
    // без повтору вибору «знак або екранований знак»: той заходить у себе на кожен знак і на довгому рядку переповнює стек
    private static final Pattern TEXT = Pattern.compile("\"[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+\"");

    @Test
    public void signsAreInOurFont() throws Exception {
        File ttf = new File("../launcher-flat/src/main/resources/com/gummer/launcher/fonts/Inter-Regular.ttf");
        assumeTrue(ttf.isFile());
        Font inter = Font.createFont(Font.TRUETYPE_FONT, ttf);
        List<String> bad = new ArrayList<String>();
        int files = 0;
        for (String root : new String[]{"../launcher-flat/src/main/java", "src/main/java", "src/main/resources/com/gummer/launcher/lang"}) {
            File dir = new File(root);
            assumeTrue(dir.isDirectory());
            List<Path> all;
            try (Stream<Path> s = Files.walk(dir.toPath())) {
                all = s.filter(p -> p.toString().endsWith(".java") || p.toString().endsWith("_uk_ua.properties") || p.toString().endsWith("_en_us.properties"))
                        .collect(Collectors.toList());
            }
            for (Path p : all) {
                files++;
                boolean java = p.toString().endsWith(".java");
                int n = 0;
                for (String l : new String(Files.readAllBytes(p), StandardCharsets.UTF_8).split("\n")) {
                    n++;
                    String head = l.trim();
                    if (java && (head.startsWith("*") || head.startsWith("/*") || head.startsWith("//"))) continue;
                    StringBuilder t = new StringBuilder();
                    if (!java) t.append(l);
                    else for (Matcher m = TEXT.matcher(l); m.find(); ) t.append(m.group());
                    for (int i = 0; i < t.length(); i++) {
                        char c = t.charAt(i);
                        // стрілки, фігури, значки; емодзі поза основною площиною і знак варіанта сюди не входять
                        if (c >= 0x2010 && c < 0x2e00 && !inter.canDisplay(c)) bad.add(p.getFileName() + ":" + n + " " + c);
                    }
                }
            }
        }
        assertEquals("Цих символів немає в Inter, гравець побачить рамку: " + bad, 0, bad.size());
        assertTrue(files > 100);
    }
}
