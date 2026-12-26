package com.gummer.launcher.dialog;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/** 26.12.2026 (гаммер): «Очистити чат» видаляє лише після вибору кількості і двох окремих підтверджень. */
public class ClearChatTest {
    private static final class Clicks implements CommunityDock.ClearAsk {
        final int[] answers;
        final List<Integer> safe = new ArrayList<Integer>();

        Clicks(int... answers) {
            this.answers = answers;
        }

        @Override
        public int pick(String text, Object[] buttons, int s) {
            safe.add(s);
            return answers[safe.size() - 1];
        }
    }

    @Test
    public void onlyTwoConfirmationsClear() {
        Clicks all = new Clicks(3, 0, 1);
        assertEquals(100, CommunityDock.clearCount(all));
        assertEquals(3, all.safe.size());
        assertEquals(10, CommunityDock.clearCount(new Clicks(0, 0, 1)));
    }

    @Test
    public void anyRefusalKeepsTheChat() {
        for (int[] a : new int[][]{{-1}, {4}, {0, 1}, {0, -1}, {0, 0, 0}, {0, 0, -1}}) assertEquals(0, CommunityDock.clearCount(new Clicks(a)));
    }

    /** Одне й те саме місце тричі поспіль і Enter у кожному вікні чат не чистять. */
    @Test
    public void sameButtonOrEnterIsNotEnough() {
        assertEquals(0, CommunityDock.clearCount(new Clicks(0, 0, 0)));
        assertEquals(0, CommunityDock.clearCount(new Clicks(1, 1, 1)));
        Clicks all = new Clicks(0, 0, 1);
        CommunityDock.clearCount(all);
        assertNotEquals(all.safe.get(1), all.safe.get(2));
    }
}
