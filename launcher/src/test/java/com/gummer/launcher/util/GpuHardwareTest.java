package com.gummer.launcher.util;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

/** 22.12.2026 (тікет #592): версія драйвера відеокарти у system.txt звернення. */
public class GpuHardwareTest {

    @Test
    public void versionOfTheSameAdapter() {
        String k = "HKEY_LOCAL_MACHINE/Class/";
        assertEquals(Arrays.asList("Відеокарта: Intel(R) HD Graphics, драйвер 8.15.10.2900", "Відеокарта: Virtual Display"),
                Gpu.drivers(Arrays.asList("", k + "0000", "    DriverDesc    REG_SZ    Intel(R) HD Graphics", "", k + "0001", "    DriverDesc    REG_SZ    Virtual Display", "End of search: 2 match(es) found."),
                        Arrays.asList("", k + "0000", "    DriverVersion    REG_SZ    8.15.10.2900", "")));
    }
}
