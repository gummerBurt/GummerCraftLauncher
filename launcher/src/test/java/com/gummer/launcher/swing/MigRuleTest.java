package com.gummer.launcher.swing;

import net.miginfocom.layout.LC;
import net.miginfocom.swing.MigLayout;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** 25.12.2026: звичайний {@code new MigLayout} після кожної розкладки рахує розмір усього вікна. Розкладки створює лише {@link Mig}. */
public class MigRuleTest {

    private static final Pattern RAW = Pattern.compile("new\\s+(?:net\\.miginfocom\\.swing\\.)?MigLayout\\s*\\(|\\.setLayoutConstraints\\s*\\(");

    @Test
    public void onlyMigMakesLayouts() throws Exception {
        List<String> bad = new ArrayList<String>();
        int files = 0;
        for (String root : new String[]{"../launcher-flat/src/main/java", "src/main/java"}) {
            File dir = new File(root);
            assumeTrue(dir.isDirectory());
            List<Path> all;
            try (Stream<Path> s = Files.walk(dir.toPath())) {
                all = s.filter(p -> p.toString().endsWith(".java") && !p.endsWith("Mig.java")).collect(Collectors.toList());
            }
            for (Path p : all) {
                files++;
                int n = 0;
                for (String l : new String(Files.readAllBytes(p), StandardCharsets.UTF_8).split("\n")) {
                    n++;
                    if (RAW.matcher(l).find()) bad.add(p.getFileName() + ":" + n);
                }
            }
        }
        assertEquals("Розкладку створювати через swing.Mig.of, міняти через Mig.layout: " + bad, 0, bad.size());
        assertTrue(files > 100);
    }

    /** Після оновлення бібліотеки поля можуть зватись інакше: тоді вада мовчки повернулась би. */
    @Test
    public void windowIsNotMeasured() throws Exception {
        MigLayout m = Mig.of("insets 0, wrap 1", "[grow]", "[]");
        noPack(m);
        assertEquals("рядок обмежень залишається рядком", "insets 0, wrap 1", m.getLayoutConstraints());
        assertEquals("[grow]", m.getColumnConstraints());
        Mig.layout(m, "insets 4");
        assertEquals("insets 4", m.getLayoutConstraints());
        noPack(m);
        noPack(Mig.of("insets 0"));
        noPack(Mig.of("insets 0", "[]"));
    }

    private static void noPack(MigLayout m) throws Exception {
        Field f = MigLayout.class.getDeclaredField("lc");
        f.setAccessible(true);
        LC lc = (LC) f.get(m);
        assertNull(lc.getPackWidth());
        assertNull(lc.getPackHeight());
    }
}
