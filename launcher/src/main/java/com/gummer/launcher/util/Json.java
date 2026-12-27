/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Один спосіб створювати ObjectMapper для всього лаунчера.
 *
 * <p>Невідомі поля в JSON ігноруються. До 1.32 стандартний ObjectMapper падав на будь-якому новому полі
 * (так маніфест Java з полем {@code local_path} уже ламав лаунчер, а нове поле в списку модпаків поклало б
 * список у всіх гравців). Тепер сервер може додавати поля, і старі версії лаунчера їх просто не бачать.</p>
 */
public final class Json {

    private Json() {
    }

    public static ObjectMapper newMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    /**
     * 27.12.2026 (аудит безпеки): чужий текст (назва мода, збірки, світу, публікації) без {@code <html>}. Swing малює
     * підпис, підказку чи рядок вікна, що починається з {@code <html>}, як веб-сторінку, і картинка в ньому змушувала
     * лаунчер самому піти на адресу автора: той бачив IP гравця. Прибирається з усього рядка, а не лише з початку, бо
     * вікно з повідомленням ділить текст на рядки, і кожен з них окремий підпис.
     */
    public static String noHtml(String s) {
        if (s == null || s.indexOf('<') < 0) return s;
        for (String was = null; !s.equals(was); ) {
            was = s;
            s = HTML.matcher(s).replaceAll("");
        }
        return s;
    }

    /** Те саме для всіх рядків чужої відповіді чи файлу збірки. Повертає той самий вузол. */
    public static JsonNode noHtml(JsonNode n) {
        if (n instanceof ObjectNode) {
            for (Iterator<Map.Entry<String, JsonNode>> i = n.fields(); i.hasNext(); ) {
                Map.Entry<String, JsonNode> e = i.next();
                JsonNode v = clean(e.getValue());
                if (v != e.getValue()) e.setValue(v);
            }
        } else if (n instanceof ArrayNode) {
            for (int i = 0; i < n.size(); i++) {
                JsonNode v = clean(n.get(i));
                if (v != n.get(i)) ((ArrayNode) n).set(i, v);
            }
        }
        return n;
    }

    private static JsonNode clean(JsonNode v) {
        if (v == null || !v.isTextual()) return noHtml(v);
        String t = v.textValue(), c = noHtml(t);
        return c.equals(t) ? v : TextNode.valueOf(c);
    }

    private static final Pattern HTML = Pattern.compile("(?i)<html>");
}
