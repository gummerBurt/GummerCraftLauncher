/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.zip.ZipException;

import static org.junit.Assert.*;

/** 19.12.2026: помилки встановлення збірки: причина і чи допоможе «Спробувати ще раз». */
public class ErrorExplainerInstallTest {

    @Test
    public void brokenZipIsCorrupt() {
        assertEquals("corrupt", ErrorExplainer.explain(new IOException("install", new ZipException("zip END header not found"))));
        assertEquals("corrupt", ErrorExplainer.explain(new ZipException("invalid CEN header (bad signature)")));
        assertTrue(ErrorExplainer.retryHelps("corrupt"));
    }

    @Test
    public void otherZipErrorsAreNotGuessed() {
        assertNull(ErrorExplainer.explain(new ZipException("duplicate entry: a.class")));
    }

    @Test
    public void retryAndDisk() {
        assertEquals("network", ErrorExplainer.explain(new SocketTimeoutException("Read timed out")));
        assertTrue(ErrorExplainer.retryHelps("network"));
        assertTrue(ErrorExplainer.retryHelps(null));
        assertFalse(ErrorExplainer.retryHelps("disk"));
        assertFalse(ErrorExplainer.retryHelps("access"));
        assertTrue(ErrorExplainer.isDisk(ErrorExplainer.explain(new IOException("There is not enough space on the disk"))));
    }
}
