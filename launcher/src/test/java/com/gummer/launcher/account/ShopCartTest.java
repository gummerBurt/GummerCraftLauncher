/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: кошик «Крамнички»: знижка набору, що можна купити, що лишається після видачі. */
public class ShopCartTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String ITEMS = "{\"open\":true,\"price_patron\":99,\"price_set\":179%s,\"items\":["
            + "{\"id\":\"fr_fire\",\"slot\":\"frame\",\"tier\":\"own\",\"price\":79,\"got\":false},"
            + "{\"id\":\"fr_lava\",\"slot\":\"frame\",\"tier\":\"own\",\"price\":79,\"got\":false},"
            + "{\"id\":\"gold\",\"slot\":\"frame\",\"tier\":\"patron\",\"price\":49,\"got\":false},"
            + "{\"id\":\"bg_snow\",\"slot\":\"bg\",\"tier\":\"own\",\"price\":79,\"got\":false},"
            + "{\"id\":\"bg_stars\",\"slot\":\"bg\",\"tier\":\"own\",\"price\":79,\"got\":false},"
            + "{\"id\":\"wd_end\",\"slot\":\"bg\",\"tier\":\"own\",\"price\":119,\"got\":false},"
            + "{\"id\":\"crown\",\"slot\":\"hat\",\"tier\":\"patron\",\"price\":49,\"got\":false,\"own\":true},"
            + "{\"id\":\"ht_cake\",\"slot\":\"hat\",\"tier\":\"own\",\"price\":79,\"got\":true,\"own\":true,\"until\":%d},"
            + "{\"id\":\"nk_aqua\",\"slot\":\"nick\",\"tier\":\"patron\",\"price\":29,\"got\":true,\"own\":true},"
            + "{\"id\":\"bb_blue\",\"slot\":\"bubble\",\"tier\":\"patron\",\"price\":29,\"got\":false},"
            + "{\"id\":\"cp_gc\",\"slot\":\"cape\",\"tier\":\"own\",\"price\":129,\"got\":false,\"sale\":false}]}";

    private static Cosmetics.Mine mine(String more, long until) throws IOException {
        return new Cosmetics.Mine(new ObjectMapper().readTree(String.format(ITEMS, more, until)));
    }

    private static ShopCart.Sum sum(boolean patron, String... ids) throws IOException {
        Cosmetics.Mine m = mine("", 5);
        java.util.List<Cosmetics.Item> l = new java.util.ArrayList<Cosmetics.Item>();
        for (String id : ids) l.add(ShopCart.find(m, id));
        return ShopCart.sum(l, patron, m.patronPrice, m.setPrice);
    }

    @Before
    public void prefs() {
        LauncherPrefs.init(tmp.getRoot());
    }

    @Test
    public void setIsCheaper() throws IOException {
        ShopCart.Sum s = sum(false, "fr_fire", "bg_snow", "crown", "bb_blue");
        assertEquals(236, s.full);
        assertEquals(179, s.total);
        assertEquals(1, s.sets);
        assertEquals(179 + 99, sum(true, "fr_fire", "bg_snow", "crown", "bb_blue").total);
        assertEquals(179, sum(false, "fr_fire", "bg_snow", "ht_cake", "bb_blue").total); // рухома шапка теж
    }

    @Test
    public void dearestGoIntoTheSet() throws IOException {
        ShopCart.Sum s = sum(false, "crown", "ht_cake", "fr_fire", "bg_snow", "bb_blue");
        assertEquals(179 + 49, s.total);
        s = sum(false, "crown", "ht_cake", "fr_fire", "fr_lava", "bg_snow", "bg_stars", "bb_blue", "nk_aqua");
        assertEquals(2, s.sets);
        assertEquals(2 * 179, s.total);
    }

    @Test
    public void notASet() throws IOException {
        assertEquals(0, sum(false, "gold", "bg_snow", "crown", "bb_blue").off); // звичайна рамка
        assertEquals(0, sum(false, "fr_fire", "wd_end", "crown", "bb_blue").off); // широкий фон
        assertEquals(0, sum(false).total);
        assertEquals(99, sum(true).total);
    }

    @Test
    public void whatIsSold() throws IOException {
        Cosmetics.Mine m = mine("", 5);
        assertTrue(ShopCart.sold(ShopCart.find(m, "crown")));    // відкрито меценатом: можна купити назавжди
        assertTrue(ShopCart.sold(ShopCart.find(m, "ht_cake")));  // видано на строк
        assertFalse(ShopCart.sold(ShopCart.find(m, "nk_aqua"))); // вже назавжди
        assertFalse(ShopCart.sold(ShopCart.find(m, "cp_gc")));   // не продається
        assertFalse(ShopCart.sold(null));
    }

    @Test
    public void cartSurvivesRestartAndCleansItself() throws IOException {
        ShopCart c = new ShopCart("Gummer");
        for (String id : Arrays.asList("fr_fire", "nk_aqua", "cp_gc", "gone", ShopCart.PATRON, "fr_fire")) c.add(id);
        assertEquals(5, new ShopCart("gummer").ids().size());
        assertTrue(new ShopCart("other").isEmpty());
        assertTrue(c.clean(mine("", 0)));
        assertEquals(Arrays.asList("fr_fire", ShopCart.PATRON), c.ids());
        assertFalse(c.clean(mine(",\"patron\":7,\"patron_until\":9", 0))); // меценат на строк: можна продовжити
        assertTrue(c.clean(mine(",\"patron\":7", 0)));                     // назавжди: ні
        assertEquals(Arrays.asList("fr_fire"), new ShopCart("gummer").ids());
    }
}
