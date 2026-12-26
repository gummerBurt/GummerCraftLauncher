package com.gummer.launcher.dialog;

import org.junit.Test;

import java.awt.Dimension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: місце під картинку чату відоме до завантаження і не більше за рамку. */
public class ChatPicsFitTest {
    @Test
    public void keepsShapeInsideFrame() {
        Dimension full = ChatPics.fit(0, 0), wide = ChatPics.fit(640, 360), tall = ChatPics.fit(360, 640), line = ChatPics.fit(4000, 10);
        assertEquals(full.width, wide.width);
        assertEquals(full.height, tall.height);
        assertTrue(wide.height <= full.height && tall.width < tall.height);
        assertTrue("смужка видна", line.height >= 30 && line.width <= full.width);
    }
}
