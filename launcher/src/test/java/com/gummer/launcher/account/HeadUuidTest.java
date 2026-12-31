/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 30.12.2026 (#772): голова у списку акаунтів, коли локальний нік відрізняється від акаунта лише великими літерами. */
public class HeadUuidTest {

    private static final String ACCOUNT = "9db40732-9e33-3e81-9b5b-9767d179b474", OTHER_CASE = "7c982823-a38d-3ec1-a77c-33d2d2720047";

    @Test
    public void otherCaseTakesTheAccountHead() {
        assertEquals(ACCOUNT, ServerAccount.headUuid("Krabova_palocka", "KRABOVA_PALOCKA", ACCOUNT));
        assertEquals(ACCOUNT, ServerAccount.headUuid("KRABOVA_PALOCKA", "KRABOVA_PALOCKA", ACCOUNT));
    }

    @Test
    public void noSavedUuidCountsItFromTheAccountNick() {
        assertEquals(ACCOUNT, ServerAccount.headUuid("Krabova_palocka", "KRABOVA_PALOCKA", ""));
    }

    @Test
    public void strangerAndSignedOutKeepTheirOwn() {
        assertEquals(OTHER_CASE, ServerAccount.headUuid("Krabova_palocka", "gummer", ACCOUNT));
        assertEquals(OTHER_CASE, ServerAccount.headUuid("Krabova_palocka", "", ""));
    }
}
