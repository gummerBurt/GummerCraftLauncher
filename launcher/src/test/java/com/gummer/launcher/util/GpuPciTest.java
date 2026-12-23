package com.gummer.launcher.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/** Тікет #590: які відеокарти стоять, з sysfs, без lspci (він будить приспану NVIDIA). */
public class GpuPciTest {
    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private void device(String slot, String cls, String vendor, String device) throws Exception {
        File d = new File(dir.getRoot(), slot.replace(':', '_'));
        d.mkdirs();
        write(d, "class", cls);
        write(d, "vendor", vendor);
        write(d, "device", device);
    }

    private static void write(File d, String name, String value) throws Exception {
        Files.write(new File(d, name).toPath(), (value + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void onlyGraphicsCardsCount() throws Exception {
        device("0000:00:1f.3", "0x040300", "0x8086", "0x51c8");
        device("0000:01:00.0", "0x030200", "0x10de", "0x2d58");
        device("0000:65:00.0", "0x030000", "0x1002", "0x15bf");
        String both = Gpu.pciPrint(dir.getRoot());
        assertEquals("0000_01_00.0 0x10de 0x2d58;0000_65_00.0 0x1002 0x15bf;", both);
        assertEquals(both, Gpu.pciPrint(dir.getRoot()));
        device("0000:01:00.0", "0x030200", "0x10de", "0x2d59");
        assertNotEquals(both, Gpu.pciPrint(dir.getRoot()));
    }

    @Test
    public void noSysfsMeansUnknown() {
        assertEquals("", Gpu.pciPrint(new File(dir.getRoot(), "none")));
    }
}
