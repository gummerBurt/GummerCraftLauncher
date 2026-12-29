package com.gummer.launcher.look;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import java.awt.Font;

import static org.junit.Assert.assertEquals;

/** 29.12.2026: кегль стільниці Linux не доходить до вікон, бо їх розміри в пікселях зроблені під 12. */
public class FontPinTest {
    private Object was;

    @Before
    public void desktop() {
        was = UIManager.get("defaultFont");
        System.clearProperty("gummer.font.size");
        UIManager.put("defaultFont", new FontUIResource(new Font(Font.SANS_SERIF, Font.PLAIN, 16)));
    }

    @After
    public void back() {
        System.clearProperty("gummer.font.size");
        UIManager.put("defaultFont", was);
    }

    private static float size() {
        return UIManager.getFont("defaultFont").getSize2D();
    }

    @Test
    public void linuxGetsTheDesignSize() {
        FontCheck.pinSize(false);
        assertEquals(12f, size(), 0f);
    }

    @Test
    public void windowsKeepsItsOwn() {
        FontCheck.pinSize(true);
        assertEquals(16f, size(), 0f);
    }

    @Test
    public void ownSizeWorksEverywhereWithinLimits() {
        System.setProperty("gummer.font.size", "14");
        FontCheck.pinSize(false);
        assertEquals(14f, size(), 0f);
        System.setProperty("gummer.font.size", "99");
        FontCheck.pinSize(true);
        assertEquals(24f, size(), 0f);
        System.setProperty("gummer.font.size", "abc");
        FontCheck.pinSize(false);
        assertEquals(12f, size(), 0f);
    }
}
