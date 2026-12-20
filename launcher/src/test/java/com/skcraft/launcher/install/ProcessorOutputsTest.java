package com.skcraft.launcher.install;

import com.skcraft.launcher.util.FileUtils;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 19.12.2026 (тікет #495): процесор Forge не запускається, коли його файл уже є з правильним sha1. */
public class ProcessorOutputsTest {

    @Test
    public void readyOnlyWhenHashMatches() throws Exception {
        File f = File.createTempFile("gc-proc", ".jar");
        Files.write(f.toPath(), "forge".getBytes("UTF-8"));
        String sha = FileUtils.getShaHash(f);
        assertTrue(ProcessorTask.outputsReady(Collections.singletonMap(f.getAbsolutePath(), sha)));
        assertTrue(ProcessorTask.outputsReady(Collections.singletonMap(f.getAbsolutePath(), sha.toUpperCase())));
        assertFalse(ProcessorTask.outputsReady(Collections.singletonMap(f.getAbsolutePath(), "0000")));
        assertFalse(ProcessorTask.outputsReady(Collections.singletonMap(f.getAbsolutePath() + ".missing", sha)));
        assertFalse(ProcessorTask.outputsReady(Collections.<String, String>emptyMap()));
    }
}
