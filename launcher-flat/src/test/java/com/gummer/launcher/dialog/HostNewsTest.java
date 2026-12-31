/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 30.12.2026: новинка про ГК хост після оновлення показується один раз. */
public class HostNewsTest {

    @Test
    public void onceAfterUpdate() {
        assertTrue("лаунчер щойно оновився", HostNews.due("", true));
        assertFalse("звичайний запуск", HostNews.due("", false));
        assertTrue("минулого разу не було мережі", HostNews.due("wait", false));
        assertTrue(HostNews.due("wait", true));
        assertFalse("уже бачив", HostNews.due("seen", true));
        assertFalse(HostNews.due("seen", false));
    }

    @Test
    public void onlyWhenItCanBeBought() throws Exception {
        assertFalse(HostNews.ready(null));
        assertFalse("продаж закрито", HostNews.ready(page("{'sale':false,'fresh':{'text':'a'}}")));
        assertFalse("сервіс не дав напису", HostNews.ready(page("{'sale':true}")));
        assertTrue(HostNews.ready(page("{'sale':true,'fresh':{'tag':'t','text':'a'}}")));
    }

    private static JsonNode page(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace((char) 39, '"'));
    }

    /** 1.49 показує лише новинку про хост, а наступні версії знову показують зміни. */
    @Test
    public void changesStayClosedOnlyIn149() {
        assertFalse(WhatsNew.opens("1.49"));
        assertTrue(WhatsNew.opens("1.49.1"));
        assertTrue(WhatsNew.opens("1.50"));
    }
}
