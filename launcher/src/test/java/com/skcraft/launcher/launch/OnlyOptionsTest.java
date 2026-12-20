package com.skcraft.launcher.launch;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** 15.12.2026, тікет #438: зайве слово в «Опції JVM» не має зупиняти гру. */
public class OnlyOptionsTest {
    private static List<String> clean(String raw) {
        return JavaProcessBuilder.onlyOptions(JavaProcessBuilder.splitArgs(raw));
    }

    @Test
    public void numberIsSkipped() {
        assertEquals(Arrays.asList(), clean("20072207"));
        assertEquals(Arrays.asList("-Xss2M", "-XX:+UseZGC"), clean("-Xss2M 12345 -XX:+UseZGC"));
    }

    @Test
    public void quotesAndSpaces() {
        assertEquals(Arrays.asList("-Da=b c", "-Xss2M"), clean("  \"-Da=b c\" -Xss2M "));
        assertEquals(Arrays.asList(), clean("   "));
    }

    @Test
    public void valuesStay() {
        assertEquals(Arrays.asList("--add-opens", "java.base/java.lang=ALL-UNNAMED", "-Da=b", "@args.txt"),
                clean("--add-opens java.base/java.lang=ALL-UNNAMED -Da=b @args.txt"));
        assertEquals(Arrays.asList("--add-modules", "jdk.incubator.vector"), clean("--add-modules jdk.incubator.vector extra"));
    }
}
