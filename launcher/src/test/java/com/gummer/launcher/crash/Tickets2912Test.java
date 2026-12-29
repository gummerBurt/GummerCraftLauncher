package com.gummer.launcher.crash;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 29.12.2026 (тікети #757, #759): захист Windows, що каже «файл не знайдено», і вбудована графіка чипсетів Intel. */
public class Tickets2912Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final java.util.function.Predicate<File> real = ErrorExplainer.writable;

    @After
    public void restore() {
        ErrorExplainer.writable = real;
    }

    @Test
    public void protectedFolderSaysNotFound() {
        File icon = new File(tmp.getRoot(), "icons/icon_128x128.png");
        NoSuchFileException link = new NoSuchFileException(icon.getPath(), "C:/x/b62c", null);
        FileNotFoundException stream = new FileNotFoundException(new File(tmp.getRoot(), "instance.json.tmp") + " (The system cannot find the file specified)");
        assertNull(ErrorExplainer.explain(link)); // у теку пишеться: файлу справді немає
        assertNull(ErrorExplainer.explain(stream));
        ErrorExplainer.writable = d -> false;
        assertEquals("access", ErrorExplainer.explain(link));
        assertEquals("access", ErrorExplainer.explain(stream));
        assertNull(ErrorExplainer.explain(new FileNotFoundException("https://example.org/a.jar")));
    }

    @Test
    public void intelChipsets() {
        String ru = "\u0421\u0435\u043c\u0435\u0439\u0441\u0442\u0432\u043e Mobile Intel(R) 4 Series Express (WDDM 1.1)";
        assertTrue(CrashAnalyzer.intelChipset(Arrays.asList(ru, ru)));
        assertTrue(CrashAnalyzer.intelChipset(Collections.singletonList("Intel(R) G41 Express Chipset")));
        assertTrue(CrashAnalyzer.intelChipset(Collections.singletonList("Intel(R) Graphics Media Accelerator 3150")));
        assertFalse(CrashAnalyzer.intelChipset(Collections.singletonList("Intel(R) HD Graphics 4000")));
        assertFalse(CrashAnalyzer.intelChipset(Arrays.asList(ru, "ATI Mobility Radeon HD 4500 Series")));
        assertFalse(CrashAnalyzer.intelChipset(Collections.<String>emptyList()));
    }
}
