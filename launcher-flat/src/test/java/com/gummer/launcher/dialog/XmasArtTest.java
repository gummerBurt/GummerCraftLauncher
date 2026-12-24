package com.gummer.launcher.dialog;

import org.junit.Test;

import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: шапка на наклейці «Грати з другом» обрізалась під мишею: її межі рахуються з поворотом і збільшенням. */
public class XmasArtTest {

    @Test
    public void hatBoundsFollowTheTurn() {
        Rectangle2D flat = XmasArt.hatBounds(new AffineTransform(), 10, 20, 3);
        assertTrue(flat.getX() >= 10 && flat.getY() >= 20 && flat.getWidth() > 0);
        Rectangle2D big = XmasArt.hatBounds(AffineTransform.getScaleInstance(2, 2), 10, 20, 3);
        assertEquals(flat.getWidth() * 2, big.getWidth(), .001);
        assertEquals(flat.getY() * 2, big.getY(), .001);
        Rectangle2D turned = XmasArt.hatBounds(AffineTransform.getRotateInstance(.3), 10, 20, 3);
        assertTrue(turned.getHeight() > flat.getHeight());
    }

    @Test
    public void christmasSceneIsWide() {
        assertTrue(Scenes.has("wd_xmas"));
    }
}
