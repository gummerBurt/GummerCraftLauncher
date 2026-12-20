package com.gummer.launcher.util;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

/**
 * 19.12.2026 (гаммер: «ця проблема була вже з іншими обводками мільйон разів»): на масштабі 125% і 150% рамка, намальована
 * {@code drawRoundRect}, втрачає край. Рамки малює лише {@code look.Edge}. Виняток позначається в рядку «edge-ok: чому».
 */
public class EdgeRuleTest {

    private static final Pattern RAW = Pattern.compile(
            "drawRoundRect\\s*\\(|drawOval\\s*\\(|\\.draw\\(\\s*new\\s+(?:java\\.awt\\.geom\\.)?(?:RoundRectangle2D|Ellipse2D)");

    @Test
    public void onlyEdgeDrawsOutlines() throws Exception {
        List<String> bad = new ArrayList<String>();
        int files = 0;
        for (String root : new String[]{"../launcher-flat/src/main/java", "src/main/java"}) {
            File dir = new File(root);
            assumeTrue(dir.isDirectory());
            List<Path> all;
            try (Stream<Path> s = Files.walk(dir.toPath())) {
                all = s.filter(p -> p.toString().endsWith(".java") && !p.endsWith("Edge.java")).collect(Collectors.toList());
            }
            for (Path p : all) {
                files++;
                int n = 0;
                for (String l : new String(Files.readAllBytes(p), StandardCharsets.UTF_8).split("\n")) {
                    n++;
                    String t = l.trim();
                    if (t.startsWith("*") || t.startsWith("//") || l.contains("edge-ok")) continue;
                    if (RAW.matcher(l).find()) bad.add(p.getFileName() + ":" + n);
                }
            }
        }
        assertEquals("Рамку малювати через look.Edge.pill: " + bad, 0, bad.size());
        assertEquals(true, files > 100);
    }
}
