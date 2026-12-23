/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Пошук і фільтри «Спільноти» (21.12.2026). */
public class FindTest {

    @Test
    public void newestVersionsFirst() {
        List<Find.Facet> l = Find.versions(Arrays.asList(new Find.Facet("1.20.1", 9), new Find.Facet("1.9", 5), new Find.Facet("26.4.1", 3),
                new Find.Facet("1.20", 2), new Find.Facet("1.7.10", 1)), 4);
        StringBuilder s = new StringBuilder();
        for (Find.Facet f : l) s.append(f.value).append(' ');
        assertEquals("26.4.1 1.20.1 1.20 1.9 ", s.toString()); // 1.7.10 найрідша, у чотири не влізла
    }

    @Test
    public void oddVersionsDoNotBreakTheOrder() {
        assertTrue(Find.compareVersions("1.21", "1.21-pre1") > 0);
        assertEquals(-Find.compareVersions("b1.7.3", "1.0"), Find.compareVersions("1.0", "b1.7.3"));
        assertEquals(0, Find.compareVersions("1.20", "1.20.0"));
    }

    @Test
    public void queryCarriesOnlyWhatIsSet() {
        assertArrayEquals(new String[]{"kind", "build", "sort", "top", "page", "0"},
                new Find(Find.TOP, "  ", Find.ANY, Collections.<String, String>emptyMap()).args("build", 0));
        Find f = new Find(Find.NEW, " create ", Find.LIKED, Collections.singletonMap(Find.MC, "1.20.1"));
        assertArrayEquals(new String[]{"sort", "new", "page", "2", "q", "create", "from", "liked", "mc", "1.20.1"}, f.args("", 2));
        assertTrue(f.login());
    }

    @Test
    public void facetsAreReadFromTheFirstPage() throws Exception {
        ObjectMapper m = new ObjectMapper();
        Map<String, List<Find.Facet>> f = Find.facets(m.readTree("{\"facets\":{\"mc\":[[\"1.20.1\",12],[\"\",3]],\"loader\":[]}}"));
        assertEquals(1, f.get("mc").size());
        assertEquals(12, f.get("mc").get(0).count);
        assertTrue(f.get("loader").isEmpty());
        assertNull(Find.facets(m.readTree("{\"items\":[]}")));
    }
}
