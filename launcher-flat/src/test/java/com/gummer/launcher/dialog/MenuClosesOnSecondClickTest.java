package com.gummer.launcher.dialog;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 02.01.2027 (гаммер, знову: «другий клац по кнопці "змінити" не закриває випадаюче меню, а закриває і знову відкриває. Вже це
 * фіксили мільйон разів»). Меню під кнопкою без {@link Emoji#again} завжди має цю ваду, тож такий код не проходить збірку:
 * меню ставиться через {@code DockUi.popup}, {@code menuLater} або з {@code Emoji.again} перед показом. Меню правої кнопки
 * (координати події миші) не рахуються.
 */
public class MenuClosesOnSecondClickTest {

    private static final Pattern SHOW = Pattern.compile("\\b(?:(\\w+)\\.show|DockUi\\.place)\\((.*)\\);");
    /** Місце показу, а не сама кнопка: повторний клік рахує той, хто кличе (перевірено 02.01.2027). */
    private static final Set<String> CHECKED = new HashSet<String>(Arrays.asList(
            "DockUi.java", // place: спільний показ
            "FolderMenu.java", "LauncherFrameFlat.java", "LauncherFrameFlat2.java", "LauncherFrameFlat3.java", // меню правої кнопки
            "UiPlace.java", // showMenu: toggleable на кнопці одразу після показу
            "MapInstall.java")); // друге меню після вікна вибору версії

    @Test
    public void everyDropdownIsToggled() throws Exception {
        List<String> bad = new ArrayList<String>();
        int seen = 0;
        List<Path> files;
        try (Stream<Path> s = Files.walk(new File("src/main/java").toPath())) {
            files = s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }
        assertTrue(files.size() > 100);
        for (Path f : files) {
            String name = f.getFileName().toString();
            List<String> l = Files.readAllLines(f, StandardCharsets.UTF_8);
            for (int i = 0; i < l.size(); i++) {
                Matcher m = SHOW.matcher(l.get(i));
                if (!m.find() || m.group(2).split(",").length < 3 || l.get(i).contains("Toast.show") || l.get(i).contains(".getX()")) continue;
                String near = String.join("\n", l.subList(Math.max(0, i - 45), i + 1));
                boolean menu = m.group(1) == null || near.contains("PopupMenu " + m.group(1)) || near.contains("PopupMenu(") || near.contains("DockUi.menu()");
                if (!menu) continue;
                seen++;
                if (CHECKED.contains(name)) continue;
                if (!near.contains("again(") && !near.contains("watch(") && !near.contains("private void emptyMenu(") && !near.contains("Emoji.ask(") && !near.contains("Emoji.ready(") && !near.contains("bellSkip") && !near.contains("menuLater(")) {
                    bad.add(name + ":" + (i + 1) + " " + l.get(i).trim());
                }
            }
        }
        assertTrue("пошук нічого не знаходить, перевір шаблон: " + seen, seen >= 8);
        assertEquals("меню без захисту від другого кліку (Emoji.again)", "", String.join("\n", bad));
    }
}
