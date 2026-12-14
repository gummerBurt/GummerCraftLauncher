/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * 14.12.2026: перевірка підписів для модів Horizon. Ed25519 (Java 15+, у лаунчера своя Java 17) для підписаних списків
 * Horizon і підписи minisign авторів модів: {@code Ed} (підпис самого файла) і {@code ED} (підпис BLAKE2b-512 файла,
 * так підписано всі файли каталогу на 14.12). BLAKE2b за RFC 7693, бо в Java його немає.
 */
public final class Minisign {

    /** DER-префікс SubjectPublicKeyInfo для сирого ключа Ed25519 (32 байти). */
    private static final byte[] ED25519_PREFIX = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};

    private Minisign() {
    }

    /** Ed25519: чи підписано {@code message} ключем {@code raw} (32 байти). Без Ed25519 у Java: false. */
    public static boolean ed25519(byte[] raw, byte[] message, byte[] signature) {
        if (raw == null || raw.length != 32 || signature == null || signature.length != 64) return false;
        try {
            byte[] der = new byte[ED25519_PREFIX.length + 32];
            System.arraycopy(ED25519_PREFIX, 0, der, 0, ED25519_PREFIX.length);
            System.arraycopy(raw, 0, der, ED25519_PREFIX.length, 32);
            PublicKey pub = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
            Signature v = Signature.getInstance("Ed25519");
            v.initVerify(pub);
            v.update(message);
            return v.verify(signature);
        } catch (java.security.NoSuchAlgorithmException e) {
            // Java старша за 15 (Mac чи Linux із системною Java 8, тікет #417): своя перевірка
            return Ed25519Java.verify(raw, message, signature);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Підпис minisign ({@code signature}: чотири рядки, як у файлі {@code .minisig}) файла {@code data} ключем
     * {@code publicKey} (рядок {@code RW...}). Перевіряє і сам підпис, і довірений коментар. null: підпис правильний,
     * інакше причина.
     */
    public static String verify(String publicKey, String signature, byte[] data) {
        try {
            byte[] pk = Base64.getDecoder().decode(publicKey.trim());
            if (pk.length != 42 || pk[0] != 'E' || pk[1] != 'd') return "not a minisign public key";
            String[] lines = signature.replace("\r", "").split("\n");
            if (lines.length < 4) return "the signature has no trusted comment";
            byte[] sig = Base64.getDecoder().decode(lines[1].trim());
            if (sig.length != 74 || sig[0] != 'E') return "not a minisign signature";
            if (!Arrays.equals(Arrays.copyOfRange(sig, 2, 10), Arrays.copyOfRange(pk, 2, 10))) return "signed with another key";
            byte[] key = Arrays.copyOfRange(pk, 10, 42);
            byte[] s = Arrays.copyOfRange(sig, 10, 74);
            byte[] message;
            if (sig[1] == 'D') message = blake2b512(data);
            else if (sig[1] == 'd') message = data;
            else return "unknown minisign algorithm";
            if (!ed25519(key, message, s)) return "the signature does not match the file";
            String trusted = lines[2];
            if (!trusted.startsWith("trusted comment: ")) return "the signature has no trusted comment";
            byte[] comment = trusted.substring("trusted comment: ".length()).getBytes(StandardCharsets.UTF_8);
            byte[] global = Base64.getDecoder().decode(lines[3].trim());
            byte[] both = new byte[64 + comment.length];
            System.arraycopy(s, 0, both, 0, 64);
            System.arraycopy(comment, 0, both, 64, comment.length);
            if (!ed25519(key, both, global)) return "the trusted comment was changed";
            return null;
        } catch (IllegalArgumentException e) {
            return "the signature is not base64";
        }
    }

    // ------------------------------------------------------------------ BLAKE2b-512 (RFC 7693)

    private static final long[] IV = {
            0x6a09e667f3bcc908L, 0xbb67ae8584caa73bL, 0x3c6ef372fe94f82bL, 0xa54ff53a5f1d36f1L,
            0x510e527fade682d1L, 0x9b05688c2b3e6c1fL, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L};
    private static final byte[][] SIGMA = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15},
            {14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3},
            {11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4},
            {7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8},
            {9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13},
            {2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9},
            {12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11},
            {13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10},
            {6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5},
            {10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0}};

    /** BLAKE2b з 64-байтовим результатом, без ключа. */
    public static byte[] blake2b512(byte[] data) {
        long[] h = IV.clone();
        h[0] ^= 0x01010000L ^ 64;
        long t = 0;
        int off = 0;
        int n = data.length;
        byte[] block = new byte[128];
        while (n - off > 128) {
            t += 128;
            compress(h, data, off, t, false);
            off += 128;
        }
        Arrays.fill(block, (byte) 0);
        System.arraycopy(data, off, block, 0, n - off);
        t += n - off;
        compress(h, block, 0, t, true);
        byte[] out = new byte[64];
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) out[i * 8 + j] = (byte) (h[i] >>> (8 * j));
        }
        return out;
    }

    private static void compress(long[] h, byte[] b, int off, long t, boolean last) {
        long[] m = new long[16];
        for (int i = 0; i < 16; i++) {
            long w = 0;
            for (int j = 7; j >= 0; j--) w = (w << 8) | (b[off + i * 8 + j] & 0xFF);
            m[i] = w;
        }
        long[] v = new long[16];
        System.arraycopy(h, 0, v, 0, 8);
        System.arraycopy(IV, 0, v, 8, 8);
        v[12] ^= t;
        if (last) v[14] = ~v[14];
        for (int r = 0; r < 12; r++) {
            byte[] s = SIGMA[r % 10];
            g(v, 0, 4, 8, 12, m[s[0]], m[s[1]]);
            g(v, 1, 5, 9, 13, m[s[2]], m[s[3]]);
            g(v, 2, 6, 10, 14, m[s[4]], m[s[5]]);
            g(v, 3, 7, 11, 15, m[s[6]], m[s[7]]);
            g(v, 0, 5, 10, 15, m[s[8]], m[s[9]]);
            g(v, 1, 6, 11, 12, m[s[10]], m[s[11]]);
            g(v, 2, 7, 8, 13, m[s[12]], m[s[13]]);
            g(v, 3, 4, 9, 14, m[s[14]], m[s[15]]);
        }
        for (int i = 0; i < 8; i++) h[i] ^= v[i] ^ v[i + 8];
    }

    private static void g(long[] v, int a, int b, int c, int d, long x, long y) {
        v[a] = v[a] + v[b] + x;
        v[d] = Long.rotateRight(v[d] ^ v[a], 32);
        v[c] = v[c] + v[d];
        v[b] = Long.rotateRight(v[b] ^ v[c], 24);
        v[a] = v[a] + v[b] + y;
        v[d] = Long.rotateRight(v[d] ^ v[a], 16);
        v[c] = v[c] + v[d];
        v[b] = Long.rotateRight(v[b] ^ v[c], 63);
    }
}
