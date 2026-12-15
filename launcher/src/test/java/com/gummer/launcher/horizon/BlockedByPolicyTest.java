package com.gummer.launcher.horizon;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026: тікет #427, Windows не дала запустити horizon-prepare.exe. */
public class BlockedByPolicyTest {

    @Test
    public void policyErrors() {
        assertTrue(Horizon.blockedByPolicy(new IOException("Cannot run program \"horizon-prepare.exe\": CreateProcess error=4551, An Application Control policy has blocked this file")));
        assertFalse(Horizon.blockedByPolicy(new IOException("Cannot run program \"horizon-prepare.exe\": CreateProcess error=2, The system cannot find the file specified")));
        assertFalse(Horizon.blockedByPolicy(new IOException()));
    }
}
