package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026 (ідея №42): «Обрані моди», що і з чим завантажиться. */
public class ModCartTest {

    private final Map<String, List<ModrinthBrowse.PackVersion>> versions = new HashMap<String, List<ModrinthBrowse.PackVersion>>();
    private final Map<String, ModrinthBrowse.Hit> projects = new HashMap<String, ModrinthBrowse.Hit>();
    private final Set<String> here = new HashSet<String>();
    private final Map<String, ModrinthBrowse.Hit> other = new HashMap<String, ModrinthBrowse.Hit>();
    private int asked;

    private final ModCart.Source src = new ModCart.Source() {
        @Override
        public List<ModrinthBrowse.PackVersion> versions(ModrinthBrowse.Hit hit) throws IOException {
            asked++;
            List<ModrinthBrowse.PackVersion> l = versions.get(hit.id);
            if (l == null) throw new IOException("offline");
            return l;
        }

        @Override
        public Map<String, ModrinthBrowse.Hit> projects(Collection<String> ids) {
            Map<String, ModrinthBrowse.Hit> out = new HashMap<String, ModrinthBrowse.Hit>(projects);
            out.keySet().retainAll(ids);
            return out;
        }

        @Override
        public boolean here(ModrinthBrowse.Hit hit) {
            return here.contains(hit.id);
        }

        @Override
        public boolean bad(ModrinthBrowse.Hit hit, ModrinthBrowse.PackVersion v) {
            return "bad".equals(v.number);
        }

        @Override
        public ModrinthBrowse.Hit other(ModrinthBrowse.Hit hit) {
            return other.get(hit.id);
        }
    };

    private ModrinthBrowse.Hit mod(String id, String slug, ModrinthBrowse.PackVersion... v) {
        ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
        h.id = id;
        h.slug = slug;
        h.title = slug;
        projects.put(id, h);
        versions.put(id, new ArrayList<ModrinthBrowse.PackVersion>(Arrays.asList(v)));
        return h;
    }

    /** deps: «+id» потрібен, «-id» несумісний. */
    private static ModrinthBrowse.PackVersion v(String number, String type, String... deps) {
        ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
        v.id = v.number = number;
        v.type = type;
        v.size = 100;
        for (String d : deps) v.deps.add(new String[]{d.substring(1), d.charAt(0) == '+' ? "required" : "incompatible", null});
        return v;
    }

    private static ModCart.Row row(List<ModCart.Row> l, String slug) {
        for (ModCart.Row r : l) if (slug.equals(r.hit.slug)) return r;
        return null;
    }

    @Test
    public void sharedDependencyIsListedOnce() throws Exception {
        ModrinthBrowse.Hit a = mod("A", "sodium-extra", v("1", "release", "+S")), b = mod("B", "iris", v("1", "release", "+S", "+F"));
        mod("S", "sodium", v("1", "release"));
        mod("F", "fabric-api", v("1", "release"));
        here.add("F"); // Fabric API вже у збірці
        List<ModCart.Row> l = ModCart.plan(Arrays.asList(a, b), src);
        assertEquals(3, l.size());
        assertEquals(new HashSet<String>(Arrays.asList("sodium-extra", "iris")), row(l, "sodium").neededBy);
        assertTrue(row(l, "iris").chosen());
    }

    @Test
    public void chosenModIsNotRepeatedAsDependencyEvenFromTheOtherSite() throws Exception {
        ModrinthBrowse.Hit iris = mod("I", "iris", v("1", "release", "+S")), sodium = mod("cf-1", "sodium", v("1", "release"));
        mod("S", "sodium", v("1", "release"));
        List<ModCart.Row> l = ModCart.plan(Arrays.asList(iris, sodium), src);
        assertEquals(2, l.size());
        assertTrue(l.get(1).chosen());
    }

    @Test
    public void newestStableVersionLikeTheInstaller() throws Exception {
        ModrinthBrowse.Hit a = mod("A", "a", v("bad", "release"), v("3-beta", "beta"), v("2", "release"), v("1", "release"));
        ModrinthBrowse.Hit b = mod("B", "b", v("2-beta", "beta"), v("1-alpha", "alpha"));
        List<ModCart.Row> l = ModCart.plan(Arrays.asList(a, b), src);
        assertEquals("2", l.get(0).version.number);
        assertEquals("2-beta", l.get(1).version.number);
    }

    /** 29.12.2026: на сайті картки версії немає чи він не відповів, а на другому є: мод можна встановити. */
    @Test
    public void theOtherSiteCovers() throws Exception {
        ModrinthBrowse.Hit none = mod("A", "a"), down = mod("cf-2", "b"), alone = mod("C", "c");
        versions.remove("cf-2");
        other.put("A", mod("cf-1", "a", v("5", "release")));
        other.put("cf-2", mod("B", "b", v("7", "release")));
        List<ModCart.Row> l = ModCart.plan(Arrays.asList(none, down, alone), src);
        assertEquals("5", l.get(0).version.number);
        assertEquals("A", l.get(0).hit.id);
        assertEquals(ModCart.State.OK, l.get(1).state);
        assertEquals("7", l.get(1).version.number);
        assertEquals(ModCart.State.NO_VERSION, l.get(2).state);
    }

    @Test
    public void whatCannotBeInstalledSaysWhy() throws Exception {
        ModrinthBrowse.Hit none = mod("N", "none"), off = mod("O", "off"), have = mod("H", "have", v("1", "release"));
        versions.remove("O");
        here.add("H");
        List<ModCart.Row> l = ModCart.plan(Arrays.asList(none, off, have), src);
        assertEquals(ModCart.State.NO_VERSION, l.get(0).state);
        assertEquals(ModCart.State.FAILED, l.get(1).state);
        assertEquals(ModCart.State.HERE, l.get(2).state);
    }

    @Test
    public void incompatibleModsAreNamedOnBothSides() throws Exception {
        ModrinthBrowse.Hit a = mod("A", "embeddium", v("1", "release", "-R", "-O")), b = mod("B", "rubidium-x", v("1", "release"));
        projects.put("R", b); // той самий мод під іншим id
        mod("O", "optifine");
        here.add("O");
        List<ModCart.Row> l = ModCart.plan(Arrays.asList(a, b), src);
        assertEquals(new HashSet<String>(Arrays.asList("rubidium-x", "optifine")), l.get(0).clashes);
        assertTrue(l.get(1).clashes.contains("embeddium"));
    }

    @Test
    public void circleOfDependenciesEnds() throws Exception {
        ModrinthBrowse.Hit a = mod("A", "a", v("1", "release", "+B"));
        mod("B", "b", v("1", "release", "+C"));
        mod("C", "c", v("1", "release", "+A", "+B"));
        assertEquals(3, ModCart.plan(Arrays.asList(a), src).size());
        assertEquals(3, asked);
    }

    @Test
    public void sameModFromTheOtherSiteReplaces() {
        ModCart c = new ModCart();
        final int[] n = {0};
        Runnable r = () -> n[0]++;
        c.listen(r);
        c.toggle(mod("S", "sodium"));
        c.toggle(mod("cf-1", "Sodium"));
        assertEquals(1, c.size());
        assertEquals("cf-1", c.items().get(0).id);
        c.toggle(c.items().get(0));
        assertEquals(0, c.size());
        assertEquals(3, n[0]);
        c.remove(Arrays.asList("x"));
        assertEquals(3, n[0]);
        assertFalse(c.has(mod("S", "sodium")));
    }
}
