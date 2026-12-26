package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 25.12.2026: скріншоти в загальному чаті. У text сервер дописує пояснення для старих лаунчерів, новий його не показує.
 * Спільний чат у пам'яті не чіпати: він один на всі тести (CommunityPushTest).
 */
public class ChatPicTest {
    private static final String AID = "0123456789abcdef01234567";

    @Test
    public void pictureWithoutOldLauncherWords() throws Exception {
        Community.Message m = message("{'id':901,'nick':'a','text':'хата (скріншот, видно в новій версії лаунчера)','txt':'хата','img':'" + AID + "','iw':640,'ih':360}");
        assertEquals("хата", m.text);
        assertEquals(AID, m.img);
        assertEquals(640, m.imgW);
        assertEquals(360, m.imgH);
    }

    @Test
    public void quoteOfPicture() throws Exception {
        Community.Message m = message("{'id':902,'nick':'b','text':'гарно','reply':{'id':901,'nick':'a','text':'(скріншот)','txt':'','img':true}}");
        assertTrue(m.replyImg);
        assertEquals("", m.replyText);
        assertEquals("", m.img);
    }

    @Test
    public void plainTextAsBefore() throws Exception {
        Community.Message m = message("{'id':903,'nick':'c','text':'просто слова','reply':{'id':902,'nick':'b','text':'гарно'}}");
        assertEquals("просто слова", m.text);
        assertEquals("гарно", m.replyText);
        assertEquals("", m.img);
        assertFalse(m.replyImg);
    }

    @Test
    public void captionRemovedByEdit() throws Exception {
        assertEquals("", Community.Message.said(json("{'id':901,'text':'(скріншот, видно в новій версії лаунчера)','txt':'','img':'" + AID + "'}")));
    }

    private static Community.Message message(String s) throws Exception {
        return new Community.Message(json(s));
    }

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace((char) 39, '"'));
    }
}
