/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.i18n;

import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * 25.12.2026: одинарний апостроф у рядку з {0} (MessageFormat): апостроф зникає, а {0} після нього показується гравцю
 * дужками («На твоєму компютері є збірки: {0}»). Треба два апострофи.
 */
public class LangApostropheTest {

    private static final Pattern ARG = Pattern.compile("[{][0-9]"), LONE = Pattern.compile("(?<!')'(?!')");

    @Test
    public void doubledWhereThereAreArguments() throws Exception {
        List<String> bad = new ArrayList<String>();
        for (String f : new String[]{"/com/gummer/launcher/lang/Launcher_uk_ua.properties", "/com/gummer/launcher/lang/Launcher_en_us.properties",
                "/com/skcraft/launcher/lang/Launcher.properties"}) {
            Properties p = new Properties();
            try (InputStream in = getClass().getResourceAsStream(f)) {
                assertNotNull(f, in);
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            for (String k : p.stringPropertyNames()) {
                String v = p.getProperty(k);
                if (ARG.matcher(v).find() && LONE.matcher(v).find()) bad.add(f.substring(f.lastIndexOf('/') + 1) + ": " + k);
            }
        }
        assertEquals(new ArrayList<String>(), bad);
    }
}
