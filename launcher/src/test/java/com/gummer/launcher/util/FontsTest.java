package com.gummer.launcher.util;

import org.junit.Test;

import java.awt.Font;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class FontsTest {

    @Test
    public void sameFontOnce() {
        Font base = new Font(Font.DIALOG, Font.PLAIN, 13);
        Font bold = Fonts.derive(base, Font.BOLD, 14f);
        assertSame(bold, Fonts.derive(new Font(Font.DIALOG, Font.PLAIN, 13), Font.BOLD, 14f));
        assertEquals(base.deriveFont(Font.BOLD, 14f), bold);
        assertEquals(base.deriveFont(Font.BOLD), Fonts.derive(base, Font.BOLD));
        assertNotSame(bold, Fonts.derive(base, Font.BOLD, 15f));
        assertEquals(base.deriveFont(12f), Fonts.derive(base, Font.PLAIN, 12f));
    }

    /** 25.12.2026: deriveFont з жирністю на кожне малювання робив новий складений шрифт (ривки і пам'ять). Лише через Fonts. */
    @Test
    public void nobodyDerivesStyleDirectly() throws Exception {
        List<String> bad = new ArrayList<String>();
        for (String root : new String[]{"src/main/java", "../launcher-flat/src/main/java"}) {
            Path r = Paths.get(root);
            if (!Files.isDirectory(r)) continue;
            List<Path> files;
            try (Stream<Path> s = Files.walk(r)) {
                files = s.filter(p -> p.toString().endsWith(".java") && !p.endsWith("Fonts.java")).collect(Collectors.toList());
            }
            for (Path p : files) {
                for (String line : new String(Files.readAllBytes(p), StandardCharsets.UTF_8).split("\n")) {
                    int i = line.indexOf(".deriveFont(");
                    if (i < 0 || line.contains("createFont(")) continue;
                    if (line.substring(i).matches("\\.deriveFont\\([^,)]*Font\\.(BOLD|PLAIN|ITALIC).*")) bad.add(p.getFileName() + ": " + line.trim());
                }
            }
        }
        assertTrue("через Fonts.derive: " + bad, bad.isEmpty());
    }
}
