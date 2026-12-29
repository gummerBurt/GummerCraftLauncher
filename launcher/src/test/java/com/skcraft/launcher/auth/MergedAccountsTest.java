/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.skcraft.launcher.auth;

import com.gummer.launcher.util.OfflineUuid;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 29.12.2026: ліцензія і Акаунт ГК з тим самим ніком це один рядок (знімок Vemchik: «Vemchik» двічі). */
public class MergedAccountsTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    private static SavedSession of(UserType type, String nick) {
        SavedSession s = new SavedSession();
        s.setType(type);
        s.setUsername(nick);
        s.setUuid("0123456789abcdef0123456789abcdef");
        return s;
    }

    private static AccountList list() {
        AccountList all = new AccountList();
        all.add(of(UserType.LEGACY, "vemchik"));
        all.add(of(UserType.LEGACY, "test_test"));
        all.add(of(UserType.MICROSOFT, "Vemchik"));
        return all;
    }

    @Test
    public void oneRowForTheSameNick() {
        MergedAccounts m = new MergedAccounts(list(), ms -> false);
        assertEquals(2, m.getSize());
        assertEquals("ліцензія на місці останнього використаного", UserType.MICROSOFT, m.getElementAt(0).getType());
        assertEquals("test_test", m.getElementAt(1).getUsername());
    }

    @Test
    public void bothWhenWorldsNeedIt() {
        assertEquals(3, new MergedAccounts(list(), ms -> true).getSize());
    }

    @Test
    public void forgottenRowDoesNotComeBack() {
        AccountList all = list();
        MergedAccounts m = new MergedAccounts(all, ms -> false);
        int[] gone = new int[1];
        m.addListDataListener(new javax.swing.event.ListDataListener() {
            public void intervalAdded(javax.swing.event.ListDataEvent e) {
                throw new AssertionError();
            }

            public void intervalRemoved(javax.swing.event.ListDataEvent e) {
                gone[0] += e.getIndex1() - e.getIndex0() + 1;
            }

            public void contentsChanged(javax.swing.event.ListDataEvent e) {
            }
        });
        m.forget(m.getElementAt(0));
        assertEquals(1, m.getSize());
        assertEquals(1, all.getSize());
        assertEquals(1, gone[0]);
        AccountList local = new AccountList();
        local.add(of(UserType.LEGACY, "Vemchik"));
        local.add(of(UserType.LEGACY, "test_test"));
        assertEquals("без ліцензії локальний видно", 2, new MergedAccounts(local, ms -> false).getSize());
    }

    @Test
    public void worldsPlayedWithoutTheLicence() throws Exception {
        File game = tmp.newFolder(), data = new File(game, "saves/A/playerdata");
        assertTrue(data.mkdirs());
        String licence = "0123456789abcdef0123456789abcdef";
        assertFalse(OfflineUuid.playedOnlyOffline(game, "Vemchik", licence));
        assertTrue(new File(data, OfflineUuid.standard("Vemchik") + ".dat").createNewFile());
        assertTrue(OfflineUuid.playedOnlyOffline(game, "Vemchik", licence));
        assertTrue(new File(data, "01234567-89ab-cdef-0123-456789abcdef.dat").createNewFile());
        assertFalse("з ліцензією тут теж грали", OfflineUuid.playedOnlyOffline(game, "Vemchik", licence));
    }
}
