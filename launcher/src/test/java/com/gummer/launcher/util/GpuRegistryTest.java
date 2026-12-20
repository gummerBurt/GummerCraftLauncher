package com.gummer.launcher.util;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

/** 19.12.2026 (тікет #513): список відеокарт з реєстру, коли PowerShell не встиг. */
public class GpuRegistryTest {

    @Test
    public void names() {
        assertEquals(Arrays.asList("Intel(R) HD Graphics Family", "NVIDIA GeForce 920M"), Gpu.fromRegistry(Arrays.asList(
                "", "HKEY_LOCAL_MACHINE/Class/0000", "    DriverDesc    REG_SZ    Intel(R) HD Graphics Family",
                "    DriverDesc    REG_SZ    NVIDIA GeForce 920M", "    DriverDesc    REG_SZ    Microsoft Basic Display Adapter",
                "End of search: 3 match(es) found.")));
    }
}
