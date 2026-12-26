package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.junit.Assert.*;

/** 24.12.2026: сторінка каталогу скінів з сервера; чужі рядки замість адреси картинки не приймаються. */
public class SkinCatalogTest {

    private static final String ID = "6fdb9283b5aa4621b3b3bc67ef08da91";
    private static final String TEX = "b3fbd454b599df593f57101bfca34e67d292a8861213d2202bb575da7fd091ac";

    @Test
    public void readsPage() throws Exception {
        SkinCatalog.Page p = SkinCatalog.parse(new ObjectMapper().readTree("{\"items\":[{\"id\":\"" + ID + "\",\"tex\":\"" + TEX + "\",\"hid\":1},"
                + "{\"id\":\"" + ID + "\",\"tex\":\"../../evil\"},{\"id\":\"x y\",\"tex\":\"" + TEX + "\"},{}],\"next\":\"abc\",\"mod\":true,\"cats\":[\"girls\",\"new-one\"]}"));
        assertEquals(1, p.items.size());
        assertEquals(TEX, p.items.get(0).tex);
        assertTrue(p.items.get(0).hidden);
        assertEquals("abc", p.next);
        assertTrue(p.mod);
        assertEquals(2, p.cats.size());
    }

    @Test
    public void emptyAnswerIsAnEmptyPage() throws Exception {
        SkinCatalog.Page p = SkinCatalog.parse(new ObjectMapper().readTree("{}"));
        assertTrue(p.items.isEmpty());
        assertEquals("", p.next);
        assertFalse(p.mod);
        assertNull(SkinCatalog.png("https://example.org/x"));
        assertNull(SkinCatalog.png(null));
    }

    /** «Історія скінів»: чужий рядок замість текстури пропускається, а сервер без історії відрізняється від порожньої. */
    @Test
    public void readsHistory() throws Exception {
        java.util.List<SkinCatalog.Past> l = SkinCatalog.history(new ObjectMapper().readTree("{\"history\":[{\"tex\":\"" + TEX + "\",\"slim\":true,\"at\":1798000000,\"now\":true},{\"tex\":\"../x\"},{}]}"));
        assertEquals(1, l.size());
        assertEquals(TEX, l.get(0).tex);
        assertTrue(l.get(0).slim && l.get(0).now);
        assertEquals(1798000000L, l.get(0).at);
        String one = "\"history\":[{\"tex\":\"0123456789abcdef0123456789abcdef\",\"now\":true},{\"tex\":\"1123456789abcdef0123456789abcdef\"}]";
        java.util.List<SkinCatalog.Past> f = SkinCatalog.history(new ObjectMapper().readTree("{\"forget\":true," + one + "}"));
        org.junit.Assert.assertFalse(f.get(0).canForget); // теперішній лишається
        assertTrue(f.get(1).canForget);
        org.junit.Assert.assertFalse(SkinCatalog.history(new ObjectMapper().readTree("{" + one + "}")).get(1).canForget); // сервер ще не вміє
        assertTrue(SkinCatalog.history(new ObjectMapper().readTree("{\"history\":[]}")).isEmpty());
        assertNull(SkinCatalog.history(new ObjectMapper().readTree("{\"ok\":true}")));
    }
}
