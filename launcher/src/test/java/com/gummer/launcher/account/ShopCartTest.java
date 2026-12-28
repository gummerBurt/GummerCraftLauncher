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

    /** 28.12.2026: «Магія поза сервером»: разом дешевше, але лише весь і без другої знижки на ті самі прикраси. */
    @Test
    public void namedKit() throws IOException {
        String s = "{\"open\":true,\"price_patron\":99,\"price_set\":179,\"sets\":[{\"id\":\"magic\",\"price\":299,\"items\":[\"fr_magic\",\"ht_sage\",\"wd_castle\",\"cp_owl\"]}],\"items\":["
                + "{\"id\":\"fr_magic\",\"slot\":\"frame\",\"tier\":\"own\",\"price\":79,\"got\":%s},"
                + "{\"id\":\"ht_sage\",\"slot\":\"hat\",\"tier\":\"own\",\"price\":79,\"got\":false},"
                + "{\"id\":\"wd_castle\",\"slot\":\"bg\",\"tier\":\"own\",\"price\":119,\"got\":false},"
                + "{\"id\":\"cp_owl\",\"slot\":\"cape\",\"tier\":\"own\",\"price\":129,\"got\":false},"
                + "{\"id\":\"fr_fire\",\"slot\":\"frame\",\"tier\":\"own\",\"price\":79,\"got\":false},"
                + "{\"id\":\"crown\",\"slot\":\"hat\",\"tier\":\"patron\",\"price\":49,\"got\":false},"
                + "{\"id\":\"bg_snow\",\"slot\":\"bg\",\"tier\":\"own\",\"price\":79,\"got\":false},"
                + "{\"id\":\"bb_blue\",\"slot\":\"bubble\",\"tier\":\"patron\",\"price\":29,\"got\":false}]}";
        Cosmetics.Mine m = new Cosmetics.Mine(new ObjectMapper().readTree(String.format(s, "false")));
        ShopCart c = new ShopCart("kit");
        for (String id : Arrays.asList("fr_magic", "ht_sage", "wd_castle")) c.add(id);
        assertEquals(0, c.sum(m).off); // без плаща це ще не набір
        c.add("cp_owl");
        assertEquals(406, c.sum(m).full);
        assertEquals(299, c.sum(m).total);
        assertTrue(c.parts(m).isEmpty()); // у звичайному наборі рамку і шапку ще треба обрати
        c.add("bg_snow");
        c.add("bb_blue");
        assertEquals(299 + 79 + 29, c.sum(m).total); // рамка і шапка з набору вдруге знижки не дають
        c.add("fr_fire");
        c.add("crown");
        assertEquals(299 + 179, c.sum(m).total);
        assertEquals("magic", ShopCart.kit(m, "cp_owl").id);
        assertEquals(null, ShopCart.kit(m, "crown"));

        m = new Cosmetics.Mine(new ObjectMapper().readTree(String.format(s, "true"))); // рамку вже має
        assertEquals(null, ShopCart.kit(m, "cp_owl"));
        assertEquals(3, ShopCart.left(m, m.kits.get(0)).size());
        c.clean(m);
        assertFalse(c.has("fr_magic"));
        assertTrue(mine("", 5).kits.isEmpty()); // старий сервер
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

    /** 28.12.2026 (гаммер): нові прикраси першими, решта в порядку сервера. */
    @Test
    public void freshFirst() throws Exception {
        StringBuilder b = new StringBuilder();
        for (Cosmetics.Item i : new Cosmetics.Mine(new ObjectMapper().readTree("{\"items\":[{\"id\":\"gold\"},{\"id\":\"fr_fire\"},{\"id\":\"cp_moon\"},{\"id\":\"fr_magic\"},{\"id\":\"cp_owl\"}]}")).items) b.append(i.id).append(' ');
        assertEquals("fr_magic cp_owl gold fr_fire cp_moon ", b.toString());
    }
}
