/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import org.junit.Test;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.junit.Assert.*;

/** 29.12.2026 (тікет #745): збитий годинник ПК це не антивірус. */
public class ErrorExplainerClockTest {

    /** Той самий ланцюжок, що в журналі гравця. */
    private static Throwable tls(Exception root) {
        SSLHandshakeException e = new SSLHandshakeException("PKIX path validation failed");
        e.initCause(new CertificateException("PKIX path validation failed", new CertPathValidatorException("validity check failed", root)));
        return new IOException("download failed", e);
    }

    @Test
    public void wrongClockIsNotAnAntivirus() {
        assertEquals("clock", ErrorExplainer.explain(tls(new CertificateNotYetValidException("NotBefore: Tue Dec 29 03:12:00 PKT 2026"))));
        assertEquals("clock", ErrorExplainer.explain(tls(new CertificateExpiredException("NotAfter: Mon Mar 01 00:00:00 PKT 2027"))));
        assertTrue(ErrorExplainer.retryHelps("clock"));
    }

    @Test
    public void replacedCertificateIsStillSsl() {
        assertEquals("ssl", ErrorExplainer.explain(tls(new CertificateException("unable to find valid certification path to requested target"))));
    }

    @Test
    public void playerSeesTheClockOfThisPc() {
        assertEquals("28.12.2026 17:48, GMT+05:00", ErrorExplainer.now(ZonedDateTime.of(2026, 12, 28, 17, 48, 0, 0, ZoneOffset.ofHours(5))));
        com.skcraft.launcher.util.SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher", java.util.Locale.forLanguageTag("uk-UA"));
        String text = ErrorExplainer.text("clock", null);
        assertFalse(text, text.contains("{0}") || text.contains("''"));
        assertTrue(text, text.contains(String.valueOf(ZonedDateTime.now().getYear())));
    }
}
