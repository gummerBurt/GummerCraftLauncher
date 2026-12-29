package com.gummer.launcher.dialog;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/** 28.12.2026: картинка під пунктом «Що нового». */
public class WhatsNewPicTest {

    private static final String PIC = "  ![Набір «Магія»](https://raw.githubusercontent.com/x/y/main/docs/images/kit-magic.gif)";

    @Test
    public void pictureGoesUnderItsItem() {
        String nl = System.lineSeparator();
        List<WhatsNew.Entry> l = WhatsNew.parse(String.join(nl, "## 1.0", "", "- **Перший.** Текст.", "- **Другий.** Текст.", "", PIC, "",
                "- **Третій.** Текст.", "", "  ![Інша](docs/images/other.png)", ""), false);
        assertEquals(1, l.size());
        assertEquals("рядок картинки не стає текстом", 3, l.get(0).items.size());
        assertEquals("чужу картинку видно лише на GitHub", 1, l.get(0).pics.size());
        assertEquals("Набір «Магія»", l.get(0).pics.get(1)[1]);
        for (String i : l.get(0).items) assertFalse(i, i.contains("!["));
    }

    @Test
    public void realChangelogShowsTheKitInBothLanguages() {
        for (boolean en : new boolean[]{false, true}) {
            WhatsNew.Entry kit = null;
            for (WhatsNew.Entry e : WhatsNew.read(en)) if (kit == null && !e.pics.isEmpty()) kit = e; // 29.12.2026: набір переїхав у чейнджлог 1.48.7
            assertNotNull("en=" + en, kit);
            assertTrue("набір першим, en=" + en, kit.pics.containsKey(0));
            for (String i : kit.items) assertFalse(i, i.contains("kit-magic"));
        }
    }
}
