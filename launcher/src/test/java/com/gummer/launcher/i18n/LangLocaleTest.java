package com.gummer.launcher.i18n;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Date;

import static org.junit.Assert.assertEquals;

/** 24.12.2026: дати мовою лаунчера, якою б не була Windows. */
public class LangLocaleTest {

    @Test
    public void months() {
        Date d = new Date(1798372800000L); // 27.12.2026, полудень за UTC
        assertEquals("27 грудня", new SimpleDateFormat("d MMMM", Lang.UKRAINIAN.getLocale()).format(d));
        assertEquals("December 27", new SimpleDateFormat("MMMM d", Lang.ENGLISH.getLocale()).format(d));
    }
}
