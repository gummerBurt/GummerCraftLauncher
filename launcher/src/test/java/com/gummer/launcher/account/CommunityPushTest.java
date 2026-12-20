package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 19.12.2026: порція чату від служби push: чи можна її застосувати і що після неї в пам'яті. */
public class CommunityPushTest {

    @Test
    public void nextPortionFits() {
        assertFalse(Community.gap(30, 1000, 30, 1000));
        // своє повідомлення вже забрали самі раніше за розсилку
        assertFalse(Community.gap(32, 1005, 30, 1000));
    }

    @Test
    public void missedPortion() {
        assertTrue("пропущене повідомлення", Community.gap(30, 1000, 31, 1000));
        assertTrue("пропущена реакція (id той самий, час ні)", Community.gap(30, 1000, 30, 1001));
    }

    @Test
    public void portionsBuildTheSameChat() throws Exception {
        AtomicInteger changes = new AtomicInteger();
        Runnable l = changes::incrementAndGet;
        Community.addListener(l);
        try {
            Community.applyChat(json("{'messages':[{'id':1,'nick':'a','text':'x'},{'id':2,'nick':'b','text':'y'}],'counts':{'launcher':5},'now':100,'more':true}"), 0);
            assertEquals("[1, 2]", ids());
            assertTrue(Community.hasOlder());
            assertEquals(1, changes.get());
            // порція від служби; повідомлення 2 прийшло вдруге і не подвоюється
            Community.applyChat(json("{'from':2,'since':100,'messages':[{'id':2,'nick':'b','text':'y'},{'id':3,'nick':'c','text':'z'}],'counts':{'launcher':5},'now':101}"), 2);
            assertEquals("[1, 2, 3]", ids());
            assertTrue("порція без more не забирає історію", Community.hasOlder());
            // нічого нового і ті самі числа: слухачів не чіпаємо
            int before = changes.get();
            Community.applyChat(json("{'messages':[],'counts':{'launcher':5},'now':102}"), 3);
            assertEquals(before, changes.get());
            Community.applyChat(json("{'messages':[],'hidden':[2],'counts':{'launcher':6},'now':103}"), 3);
            assertEquals("[1, 3]", ids());
            assertEquals(6, Community.counts().launcher);
            assertEquals(before + 1, changes.get());
        } finally {
            Community.removeListener(l);
        }
    }

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace('\'', '"'));
    }

    private static String ids() {
        List<Long> out = new ArrayList<Long>();
        for (Community.Message m : Community.messages()) out.add(m.id);
        return out.toString();
    }
}
