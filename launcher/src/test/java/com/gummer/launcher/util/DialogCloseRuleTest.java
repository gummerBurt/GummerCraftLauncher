package com.gummer.launcher.util;

import org.junit.Test;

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

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * 25.12.2026: хрестик {@code JDialog} типово лише ховає вікно, і воно лишається в пам'яті з кожним відкриттям (за день
 * двічі: спершу в одних вікнах, потім у «Грі з другом» і «Налаштуваннях збірки»). Кожен {@code new JDialog} каже, що
 * робити на хрестик; {@code look.SizedDialog} робить це сам. Виняток позначається в рядку «close-ok: чому».
 */
public class DialogCloseRuleTest {

    private static final Pattern SUB = Pattern.compile("class (\\w+) extends (?:javax\\.swing\\.)?JDialog\\b");
    private static final Pattern NEW = Pattern.compile("new (?:javax\\.swing\\.)?JDialog\\([^\\n]*");

    @Test
    public void everyDialogSaysWhatTheCrossDoes() throws Exception {
        List<String> bad = new ArrayList<String>();
        int seen = 0;
        for (String root : new String[]{"../launcher-flat/src/main/java", "src/main/java"}) {
            File dir = new File(root);
            assumeTrue(dir.isDirectory());
            List<Path> all;
            try (Stream<Path> s = Files.walk(dir.toPath())) {
                all = s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
            }
            for (Path p : all) {
                String t = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r", "");
                if (p.endsWith("SizedDialog.java")) assertTrue("SizedDialog закривається зовсім", t.contains("DISPOSE_ON_CLOSE"));
                Matcher sub = SUB.matcher(t);
                while (sub.find()) {
                    seen++;
                    if (!t.contains("_ON_CLOSE")) bad.add(p.getFileName() + " (клас " + sub.group(1) + ")");
                }
                Matcher m = NEW.matcher(t);
                while (m.find()) {
                    seen++;
                    int end = t.indexOf("\n    }\n", m.start()); // кінець методу
                    String body = t.substring(m.start(), end < 0 ? t.length() : end);
                    if (!body.contains("_ON_CLOSE") && !m.group().contains("close-ok")) {
                        bad.add(p.getFileName() + ":" + (t.substring(0, m.start()).split("\n", -1).length));
                    }
                }
            }
        }
        assertTrue("Вікну одразу setDefaultCloseOperation(DISPOSE_ON_CLOSE): " + bad, bad.isEmpty());
        assertTrue("вікон знайдено " + seen, seen > 5);
    }
}
