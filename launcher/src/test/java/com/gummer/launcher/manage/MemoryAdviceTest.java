package com.gummer.launcher.manage;

import org.junit.Test;

import static org.junit.Assert.*;

/** 22.12.2026, тікет #579: ПК 16273 МБ: на 8192 МБ «забагато», на 7168 МБ «краще 8 ГБ». */
public class MemoryAdviceTest {
    @Test
    public void adviceNeverExceedsWhatIsTooMuch() {
        int half = 16273 / 2;
        assertEquals(7680, MemoryAdvice.most(half));
        assertTrue(MemoryAdvice.most(half) <= half);
        assertTrue(MemoryAdvice.nearMost(7168, half));
        assertFalse(MemoryAdvice.nearMost(4096, half));
        assertEquals(0, MemoryAdvice.most(0));
        assertFalse(MemoryAdvice.nearMost(8192, 0));
    }
}
