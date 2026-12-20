package com.gummer.launcher.util;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * 18.12.2026 (тікети #479, #485): вивід гри в текст. Horizon і нові версії Minecraft пишуть у консоль UTF-8, стара Java
 * пише в кодуванні Windows, а лаунчер читав усе в кодуванні Windows: кирилиця в консолі і в game-console.log звернень
 * ставала кракозябрами. Тут кожен рядок окремо: це правильний UTF-8, отже UTF-8, інакше кодування Windows.
 * Один екземпляр на потік виводу, не для кількох потоків разом.
 */
public final class GameText {

    private static final int MAX_LINE = 64 * 1024;

    private final Charset fallback;
    private final ByteArrayOutputStream rest = new ByteArrayOutputStream();

    public GameText() {
        this(system());
    }

    GameText(Charset fallback) {
        this.fallback = fallback;
    }

    /** Кодування Windows: з Java 18 defaultCharset() це завжди UTF-8, тому спершу native.encoding. */
    private static Charset system() {
        String name = System.getProperty("native.encoding");
        try {
            if (name != null && Charset.isSupported(name)) return Charset.forName(name);
        } catch (IllegalArgumentException ignored) {
            // дивна назва кодування: нижче
        }
        return Charset.defaultCharset();
    }

    /** Наступний шматок байтів. Незавершений рядок віддає одразу, крім розрізаної навпіл літери UTF-8 в кінці. */
    public String next(byte[] buf, int len) {
        rest.write(buf, 0, len);
        byte[] all = rest.toByteArray();
        rest.reset();
        StringBuilder out = new StringBuilder(all.length);
        int from = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] != '\n') continue;
            out.append(decode(all, from, i + 1 - from));
            from = i + 1;
        }
        int left = all.length - from;
        if (left > 0) {
            // кирилиця посеред рядка: ще не видно, чи весь рядок UTF-8, тож чекаємо його кінця (але не безмежно)
            boolean ascii = true;
            for (int i = from; i < all.length && ascii; i++) ascii = all[i] >= 0;
            if (ascii || left > MAX_LINE) out.append(decode(all, from, left));
            else rest.write(all, from, left);
        }
        return out.toString();
    }

    /** Залишок без переносу рядка, коли гра закрилась. */
    public String end() {
        byte[] all = rest.toByteArray();
        rest.reset();
        return decode(all, 0, all.length);
    }

    private String decode(byte[] b, int off, int len) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b, off, len)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, off, len, fallback);
        }
    }
}
