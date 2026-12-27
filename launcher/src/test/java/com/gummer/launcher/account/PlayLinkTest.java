/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 27.12.2026: посилання «Гра з другом»: яке наше і що з відповіді сервера можна брати. */
public class PlayLinkTest {

    private static final String ID = "0123456789abcdef01234567", PACK = "b:abababababababababababababababab:";

    @Test
    public void idIsFoundInAnyMessage() {
        for (String s : new String[]{"https://gummercraft.fun/g/#" + ID, "gummercraft.fun/g/#" + ID, "https://gummercraft.fun/g/?en#" + ID, "https://www.gummercraft.fun/g#" + ID,
                "Заходь! https://gummercraft.fun/g/#" + ID + ".", "gummercraft://play/" + ID, "gummercraft://play/" + ID + "/", "HTTPS://GUMMERCRAFT.FUN/G/#" + ID.toUpperCase()}) {
            assertEquals(s, ID, PlayLink.id(s));
        }
        assertEquals(ID, PlayLink.id(PlayLink.url(ID)));
    }

    @Test
    public void foreignLinksAreNotOurs() {
        for (String s : new String[]{null, "", ID, "https://evil.example/g/#" + ID, "https://evilgummercraft.fun/g/#" + ID, "https://a.gummercraft.fun/g/#" + ID,
                "https://gummercraft.fun.evil.example/g/#" + ID, "https://gummercraft.fun/i/#" + ID, "https://gummercraft.fun/g/#" + ID + "a", "gummercraft://join/" + ID}) {
            assertNull(s, PlayLink.id(s));
        }
    }

    private static PlayLink.Info info(String fp, String address) throws Exception {
        return new PlayLink.Info(new ObjectMapper().readTree("{'id':'" .replace('\'', '"') + ID + ("','from':'Rico','pack':'Світ','pack_id':'" + PACK + fp
                + "','mc':'1.20.1','loader':'fabric','size':5,'sha':'ab','ready':true,'online':true,'world':{'address':'" + address
                + "','pack':'світ','mc':'1.20.1'}}").replace('\'', '"')));
    }

    /** Адреса йде в рядок запуску гри: лише ім'я сервера і порт. */
    @Test
    public void onlyPlainAddressIsTaken() throws Exception {
        assertEquals("a-b.world.gummercraft.fun", info("111111111111", "a-b.world.gummercraft.fun").world.address);
        assertEquals("a.e4mc.link:25565", info("111111111111", "a.e4mc.link:25565").world.address);
        for (String s : new String[]{"", "a b.link", "a.link --demo", "-x.link", "a.link:1:2", "localhost"}) assertNull(s, info("111111111111", s).world);
    }

    /** Друг змінив моди: це інше запрошення, і стара збірка гостя не береться замість нової. */
    @Test
    public void changedModsAreAnotherInvite() throws Exception {
        Friends.Invite a = info("111111111111", "").toInvite(), b = info("222222222222", "").toInvite();
        assertNotEquals(a.id, b.id);
        assertTrue(a.id.startsWith(ID) && a.packReady);
        assertEquals(5, a.packSize);
    }
}
