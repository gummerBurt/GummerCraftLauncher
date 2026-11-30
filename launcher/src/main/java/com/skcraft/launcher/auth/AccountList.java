package com.skcraft.launcher.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.google.common.collect.Lists;
import com.skcraft.launcher.dialog.component.ListListenerReducer;
import com.skcraft.launcher.persistence.Scrambled;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.apache.commons.lang.RandomStringUtils;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.util.List;

/**
 * Persisted account list
 */
@Scrambled("ACCOUNT_LIST_NOT_SECURITY!")
@Getter
@Setter
@ToString
@JsonIgnoreProperties(ignoreUnknown = true)
public class AccountList implements ListModel<SavedSession> {
	private List<SavedSession> accounts = Lists.newArrayList();
	private String clientId = RandomStringUtils.randomAlphanumeric(24);

	@JsonIgnore private final ListListenerReducer listeners = new ListListenerReducer();

	public synchronized void add(SavedSession session) {
		accounts.add(session);

		int index = accounts.size() - 1;
		listeners.intervalAdded(new ListDataEvent(this, ListDataEvent.INTERVAL_ADDED, index, index));
	}

	public synchronized void remove(SavedSession session) {
		int index = accounts.indexOf(session);

		if (index > -1) {
			accounts.remove(index);
			listeners.intervalRemoved(new ListDataEvent(this, ListDataEvent.INTERVAL_REMOVED, index, index));
		}
	}

	public synchronized void update(SavedSession newSavedSession) {
		int index = accounts.indexOf(newSavedSession);

		if (index > -1) {
			accounts.set(index, newSavedSession);
			listeners.contentsChanged(new ListDataEvent(this, ListDataEvent.CONTENTS_CHANGED, index, index));
		} else {
			this.add(newSavedSession);
		}
	}

	/**
	 * 30.11.2026 (тікет #167): інший акаунт на місці старого (локальний акаунт з виправленим регістром ніка). equals
	 * порівнює нік, тож {@link #update} тут не підходить. Старого немає: новий іде в кінець.
	 */
	public synchronized void replace(SavedSession old, SavedSession replacement) {
		int index = accounts.indexOf(old);
		if (index < 0) {
			add(replacement);
			return;
		}
		accounts.set(index, replacement);
		listeners.contentsChanged(new ListDataEvent(this, ListDataEvent.CONTENTS_CHANGED, index, index));
	}

	/**
	 * 14.11.2026 (власник): акаунт, яким щойно зайшли в гру, переноситься на початок списку, тож список іде
	 * від останнього використаного. Окремої дати не зберігаємо: порядок у файлі і є історія використання.
	 */
	public synchronized void moveToTop(SavedSession session) {
		// equals порівнює нік і тип; без ніка (гра без акаунта) шукати нічого
		if (session == null || session.getUsername() == null || session.getType() == null) return;
		int index = accounts.indexOf(session);
		if (index <= 0) return;

		accounts.add(0, accounts.remove(index));
		listeners.contentsChanged(new ListDataEvent(this, ListDataEvent.CONTENTS_CHANGED, 0, index));
	}

	@Override
	public int getSize() {
		return accounts.size();
	}

	@Override
	public SavedSession getElementAt(int index) {
		return accounts.get(index);
	}

	@Override
	public void addListDataListener(ListDataListener l) {
		listeners.addListDataListener(l);
	}

	@Override
	public void removeListDataListener(ListDataListener l) {
		listeners.removeListDataListener(l);
	}
}
