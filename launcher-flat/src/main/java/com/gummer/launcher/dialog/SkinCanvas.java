/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 24.12.2026: скін, який малюють: пікселі, інструменти, «скасувати» і «повторити». Без Swing, тож перевіряється тестами.
 * Один рух пензлем це один крок: {@link #begin} перед ним, далі скільки завгодно {@link #paint}.
 */
final class SkinCanvas {

    /** Скільки кроків назад: 16 КБ кожен. */
    static final int STEPS = 200;

    private static final class Step {
        final int[] px;
        final boolean slim;

        Step(int[] px, boolean slim) {
            this.px = px;
            this.slim = slim;
        }
    }

    int[] px;
    boolean slim;
    /** Скін, з якого почали: гумка на тілі повертає його пікселі. */
    private int[] first;
    private boolean firstSlim;
    private final Deque<Step> undo = new ArrayDeque<Step>(), redo = new ArrayDeque<Step>();

    SkinCanvas(int[] px, boolean slim) {
        this.px = px.clone();
        this.slim = slim;
        first = px.clone();
        firstSlim = slim;
    }

    /** Почати крок, який можна скасувати. */
    void begin() {
        undo.push(new Step(px.clone(), slim));
        if (undo.size() > STEPS) undo.removeLast();
        redo.clear();
    }

    /** Крок нічого не змінив (клац по тому самому кольору): не лишати його в історії. */
    void end() {
        Step s = undo.peek();
        if (s != null && s.slim == slim && Arrays.equals(s.px, px)) undo.pop();
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    void undo() {
        go(undo, redo);
    }

    void redo() {
        go(redo, undo);
    }

    private void go(Deque<Step> from, Deque<Step> to) {
        if (from.isEmpty()) return;
        to.push(new Step(px, slim));
        Step s = from.pop();
        px = s.px;
        slim = s.slim;
    }

    /** Замінити весь скін (інший файл, чистий аркуш): теж крок назад. */
    void replace(int[] with, boolean slim) {
        begin();
        px = with.clone();
        this.slim = slim;
        end();
        first = with.clone();
        firstSlim = slim;
    }

    void arms(boolean slim) {
        if (this.slim == slim) return;
        begin();
        SkinModel.arms(px, slim);
        this.slim = slim;
    }

    /** Пікселі під пензлем завширшки {@code size} навколо {@code at}, лише на тій самій грані; з {@code mirror} і навпроти. */
    List<Integer> brush(int at, int size, boolean mirror) {
        SkinModel.Face f = SkinModel.faceOf(at, slim);
        if (f == null) return Collections.emptyList();
        List<Integer> l = new ArrayList<Integer>();
        int x0 = at % SkinModel.S - (size - 1) / 2, y0 = at / SkinModel.S - (size - 1) / 2;
        for (int y = y0; y < y0 + size; y++) {
            for (int x = x0; x < x0 + size; x++) {
                if (!f.has(x, y)) continue;
                int i = y * SkinModel.S + x;
                l.add(i);
                if (mirror) l.add(SkinModel.mirror(i, slim));
            }
        }
        return l;
    }

    void paint(int at, int size, boolean mirror, int argb) {
        for (int i : brush(at, size, mirror)) px[i] = argb;
    }

    /** Гумка: на верхньому шарі прозоро, на тілі той піксель, з якого почали (у грі тіло прозорим не буває). */
    void erase(int at, int size, boolean mirror) {
        int[] was = first;
        if (firstSlim != slim) SkinModel.arms(was = first.clone(), slim);
        for (int i : brush(at, size, mirror)) {
            SkinModel.Face f = SkinModel.faceOf(i, slim);
            px[i] = f != null && f.over ? 0 : was[i];
        }
    }

    /** Заливка: сусідні пікселі того самого кольору на цій грані. */
    void fill(int at, boolean mirror, int argb) {
        flood(at, argb);
        int m = mirror ? SkinModel.mirror(at, slim) : -1;
        if (m >= 0 && m != at) flood(m, argb);
    }

    private void flood(int at, int argb) {
        SkinModel.Face f = SkinModel.faceOf(at, slim);
        if (f == null || same(px[at], argb)) return;
        int was = px[at];
        Deque<Integer> q = new ArrayDeque<Integer>();
        q.push(at);
        while (!q.isEmpty()) {
            int i = q.pop(), x = i % SkinModel.S, y = i / SkinModel.S;
            if (!f.has(x, y) || !same(px[i], was) || same(px[i], argb)) continue;
            px[i] = argb;
            if (x > 0) q.push(i - 1);
            if (x < SkinModel.S - 1) q.push(i + 1);
            if (y > 0) q.push(i - SkinModel.S);
            if (y < SkinModel.S - 1) q.push(i + SkinModel.S);
        }
    }

    /** Прозорі пікселі однакові, який би колір у них не лишився. */
    private static boolean same(int a, int b) {
        return a == b || a >>> 24 == 0 && b >>> 24 == 0;
    }

    /** Кольори, яких у скіні найбільше; майже однакові відтінки йдуть одним. */
    List<Integer> colors(int max) {
        final Map<Integer, Integer> n = new HashMap<Integer, Integer>();
        for (SkinModel.Face f : SkinModel.faces(slim)) {
            for (int y = f.y; y < f.y + f.h; y++) {
                for (int x = f.x; x < f.x + f.w; x++) {
                    int c = px[y * SkinModel.S + x];
                    if (c >>> 24 >= 128) n.merge(c & 0xFFFFFF, 1, Integer::sum);
                }
            }
        }
        List<Integer> l = new ArrayList<Integer>(n.keySet());
        Collections.sort(l, (a, b) -> n.get(a).equals(n.get(b)) ? Integer.compare(a, b) : Integer.compare(n.get(b), n.get(a)));
        List<Integer> out = new ArrayList<Integer>();
        for (int c : l) {
            if (out.size() == max) break;
            boolean same = false;
            for (int o : out) same |= Math.abs((o >> 16 & 255) - (c >> 16 & 255)) + Math.abs((o >> 8 & 255) - (c >> 8 & 255)) + Math.abs((o & 255) - (c & 255)) <= 24;
            if (!same) out.add(c);
        }
        return out;
    }

    /** Чистий аркуш: світла фігурка з очима, щоб було видно, де обличчя. */
    static int[] blank() {
        int[] p = new int[SkinModel.N];
        for (SkinModel.Face f : SkinModel.faces(false)) {
            if (f.over) continue;
            int c = f.part == SkinModel.HEAD ? 0xFFE8C4A0 : f.part == SkinModel.BODY ? 0xFFD9DEE4 : f.part <= SkinModel.L_ARM ? 0xFFC9CFD6 : 0xFFB4BCC6;
            for (int y = f.y; y < f.y + f.h; y++) Arrays.fill(p, y * SkinModel.S + f.x, y * SkinModel.S + f.x + f.w, c);
        }
        for (int x : new int[]{9, 14}) p[12 * SkinModel.S + x] = 0xFFFFFFFF;
        for (int x : new int[]{10, 13}) p[12 * SkinModel.S + x] = 0xFF2B3440;
        return p;
    }
}
