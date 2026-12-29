/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.skcraft.launcher.auth;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 29.12.2026 (гаммер: «ліцензійні аккаунти та аккаунти майкрософт мали бути одним цілим»): вхід в Акаунт ГК додає локальний
 * акаунт з тим самим ніком, і у виборі перед грою ліцензія «Vemchik» стояла двічі. Тут список, як його бачить гравець:
 * локальний нік, для якого є ліцензія, окремим рядком не показується. {@code keep}: нік, який у цій збірці має свої світи
 * без ліцензії (інший UUID, тож інший прогрес квестів і модів): тоді видно обидва.
 */
public final class MergedAccounts extends AbstractListModel<SavedSession> implements ListDataListener {

    private final AccountList all;
    private final Predicate<SavedSession> keep;
    private List<SavedSession> rows;

    /** @param keep для якої ліцензії залишити і локальний рядок */
    public MergedAccounts(AccountList all, Predicate<SavedSession> keep) {
        this.all = all;
        this.keep = keep;
        rows = merge(all, keep);
        all.addListDataListener(this);
    }

    static List<SavedSession> merge(AccountList all, Predicate<SavedSession> keep) {
        List<SavedSession> out = new ArrayList<SavedSession>();
        for (int i = 0; i < all.getSize(); i++) {
            SavedSession s = all.getElementAt(i);
            SavedSession licence = s.getType() == UserType.LEGACY ? licence(all, s.getUsername()) : null;
            SavedSession row = licence == null || keep.test(licence) ? s : licence; // місце в списку від останнього використаного з двох
            if (!out.contains(row)) out.add(row);
        }
        return out;
    }

    /** Ліцензія з цим ніком або null. */
    public static SavedSession licence(AccountList all, String nick) {
        if (nick == null) return null;
        for (int i = 0; i < all.getSize(); i++) {
            SavedSession s = all.getElementAt(i);
            if (s.getType() == UserType.MICROSOFT && nick.equalsIgnoreCase(s.getUsername())) return s;
        }
        return null;
    }

    /** Прибрати рядок, а з ним і схований локальний акаунт: інакше він одразу з'явився б на місці ліцензії. */
    public void forget(SavedSession row) {
        List<SavedSession> gone = new ArrayList<SavedSession>();
        for (int i = 0; i < all.getSize(); i++) {
            SavedSession s = all.getElementAt(i);
            if (row.getType() == UserType.MICROSOFT && s.getType() == UserType.LEGACY && !rows.contains(s)
                    && row.getUsername().equalsIgnoreCase(s.getUsername())) gone.add(s);
        }
        for (SavedSession s : gone) all.remove(s);
        all.remove(row);
    }

    public void release() {
        all.removeListDataListener(this);
    }

    @Override
    public int getSize() {
        return rows.size();
    }

    @Override
    public SavedSession getElementAt(int i) {
        return rows.get(i);
    }

    private void changed() {
        List<SavedSession> was = rows, now = merge(all, keep);
        rows = now;
        int at = 0, more = now.size() - was.size();
        while (at < Math.min(was.size(), now.size()) && was.get(at).equals(now.get(at))) at++;
        if (more > 0) fireIntervalAdded(this, at, at + more - 1);
        else if (more < 0) fireIntervalRemoved(this, at, at - more - 1);
        else if (!now.isEmpty()) fireContentsChanged(this, 0, now.size() - 1);
    }

    @Override
    public void intervalAdded(ListDataEvent e) {
        changed();
    }

    @Override
    public void intervalRemoved(ListDataEvent e) {
        changed();
    }

    @Override
    public void contentsChanged(ListDataEvent e) {
        changed();
    }
}
