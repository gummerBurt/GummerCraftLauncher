package com.gummer.launcher.account;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Хеш контакту підтримки має збігатись з helper.py (push_launcher): sha256("gc-support|" + source_id). */
public class PushSupportTopicTest {

    @Test
    public void sameAsServer() {
        assertEquals("82f73bc8fa110dabf881523429b3f4dc9b393fe13e3059896513cbfe98a4810f", Push.supportTopic("1b2c-тест"));
    }
}
