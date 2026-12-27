package com.gummer.launcher.account;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 27.12.2026 (тікет #722): коли брати новий дозвіл на вхід без пароля. */
public class LoginTicketTest {
    @Test
    public void refreshesByTheClockNotByTheThread() {
        long t = 1_798_400_000_000L;
        assertFalse(LoginTicket.due(t + 60_000, t, false));
        assertTrue(LoginTicket.due(t + LoginTicket.REFRESH_MS, t, false));
        assertTrue("після сну комп'ютера одразу", LoginTicket.due(t + 40 * 60_000, t, false));
    }

    @Test
    public void retriesSoonWithoutNetwork() {
        long t = 1_798_400_000_000L;
        assertFalse(LoginTicket.due(t + 10_000, t, true));
        assertTrue(LoginTicket.due(t + LoginTicket.RETRY_MS, t, true));
    }

    @Test
    public void clockMovedBack() {
        assertTrue(LoginTicket.due(1000, 5000, false));
    }
}
