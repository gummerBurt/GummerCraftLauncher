package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

/** 24.12.2026: модератор пише всім і йому пише будь-хто; коментарі під записами на стіні; прикраси. */
public class TalksTest {

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace((char) 39, '"'));
    }

    private static final String STATE = "{'me':'gummer','now':100,'friends':[{'nick':'A','unread':1}],'former':["
            + "{'nick':'B','unread':2,'write':true},{'nick':'M','unread':0,'write':true,'mod':true},{'nick':'Old','unread':5}],"
            + "'mine_new':[{'k':'wallc','ref':'B','title':'Привіт','n':2}],'mine_top':{'c':1,'s':2,'w':3,'wc':4}}";

    @Test
    public void talkWithModeratorCountsButFormerFriendDoesNot() throws Exception {
        Friends.State s = Friends.parse(json(STATE));
        assertEquals(3, s.talks().size());
        assertEquals(3, s.unreadMessages()); // колишньому другу не відповісти, лічильник за нього не горить
        Friends.Friend m = s.former.get(1);
        assertTrue(m.former && m.write && m.mod);
        assertFalse(s.former.get(2).write);
        assertFalse(s.friends.get(0).former);
        assertEquals(4, s.mineTopWallSaid);
        assertEquals("wallc", s.mineNew.get(0).kind);
    }

    @Test
    public void oldServerWithoutNewFields() throws Exception {
        Friends.State s = Friends.parse(json("{'me':'gummer','now':1,'friends':[],'former':[{'nick':'Old','unread':1}]}"));
        assertEquals(0, s.unreadMessages());
        assertEquals(0, s.mineTopWallSaid);
    }

    @Test
    public void newTalkHasHeadOfPlayer() {
        Friends.Friend f = Friends.Friend.stranger("Steve", null, null, true);
        assertTrue(f.former && f.write && f.mod);
        assertFalse(f.uuid.isEmpty());
        assertEquals("x", Friends.Friend.stranger("Steve", "x", "gc", false).uuid);
    }

    @Test
    public void wallCommentsAreRead() throws Exception {
        Profile.Post p = new Profile.Post(json("{'wid':7,'text':'Т','at':1,'by':{'nick':'A'},'cn':40,'comments':[{'cid':3,'text':'К','at':2,'by':{'nick':'B'}}]}"));
        assertEquals(40, p.said);
        assertEquals("К", p.comments.get(0).text);
        assertEquals("B", p.comments.get(0).by.nick);
        assertTrue(new Profile.Post(json("{'wid':7,'text':'Т','at':1,'by':{'nick':'A'}}")).comments.isEmpty());
    }

    @Test
    public void looksGrowOnlyWhenDecorationsChange() {
        String nick = "TalksLooks";
        Cosmetics.learn(nick, Collections.<String>emptyList());
        int was = Cosmetics.looks();
        Cosmetics.learn(nick, Arrays.asList("donor", "c:hat:santa"));
        assertEquals(was + 1, Cosmetics.looks());
        Cosmetics.learn(nick, Arrays.asList("c:hat:santa"));
        assertEquals(was + 1, Cosmetics.looks());
        assertEquals("santa", Cosmetics.of(nick, "hat"));
        Cosmetics.learn(nick, Collections.<String>emptyList());
        assertEquals(was + 2, Cosmetics.looks());
        assertNull(Cosmetics.of(nick, "hat"));
    }
}
