package com.gummer.launcher.horizon;

import org.junit.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026, тікет #417: перевірка Ed25519 на чистій Java (для Java 8) дає те саме, що і Java 15+. */
public class Ed25519JavaTest {

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    @Test
    public void rfc8032Test1EmptyMessage() {
        byte[] pub = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");
        byte[] sig = hex("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b");
        assertTrue(Ed25519Java.verify(pub, new byte[0], sig));
        assertFalse(Ed25519Java.verify(pub, new byte[]{0}, sig));
    }

    @Test
    public void rfc8032Test2OneByte() {
        byte[] pub = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c");
        byte[] sig = hex("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00");
        assertTrue(Ed25519Java.verify(pub, new byte[]{0x72}, sig));
        byte[] bad = sig.clone();
        bad[5] ^= 1;
        assertFalse(Ed25519Java.verify(pub, new byte[]{0x72}, bad));
    }

    /** Ключі і підписи від Java 15+ (на якій ідуть тести) перевіряються так само, зіпсовані відкидаються. */
    @Test
    public void matchesJavaEd25519() throws Exception {
        KeyPairGenerator g;
        try {
            g = KeyPairGenerator.getInstance("Ed25519");
        } catch (java.security.NoSuchAlgorithmException e) {
            org.junit.Assume.assumeTrue("тести на Java 8: звірка з Java 15+ окремою пробою", false);
            return;
        }
        Random rnd = new Random(417);
        for (int i = 0; i < 20; i++) {
            KeyPair kp = g.generateKeyPair();
            byte[] der = kp.getPublic().getEncoded();
            byte[] pub = Arrays.copyOfRange(der, der.length - 32, der.length);
            byte[] msg = new byte[rnd.nextInt(300)];
            rnd.nextBytes(msg);
            Signature s = Signature.getInstance("Ed25519");
            s.initSign(kp.getPrivate());
            s.update(msg);
            byte[] sig = s.sign();
            assertTrue(Ed25519Java.verify(pub, msg, sig));
            byte[] other = msg.clone();
            if (other.length == 0) other = new byte[]{1};
            else other[0] ^= 1;
            assertFalse(Ed25519Java.verify(pub, other, sig));
        }
    }
}
