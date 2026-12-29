/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.dialog.OfflineLoginDialog;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.concurrency.SettableProgress;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.*;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.RequiredArgsConstructor;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.Callable;

public class AccountSelectDialog extends JDialog {
	private final JList<SavedSession> accountList;
	private final com.skcraft.launcher.auth.MergedAccounts rows;
	private final JButton loginButton = new JButton(SharedLocale.tr("accounts.play"));
	private final JButton addMicrosoftButton = new JButton();
	private final JButton addOfflineButton = new JButton();

	private final Launcher launcher;
	private Session selected;
	/**
	 * 26.11.2026 (власник: галочка «Гра з другом», «нехай це з'являється під час обрання аккаунта»): збірка, яку
	 * запускаємо, і галочка «Грати з другом». Видно лише там, де помічник працює і мода для гри з другом ще немає.
	 */
	private final com.skcraft.launcher.Instance instance;
	private final JCheckBox friendBox = new JCheckBox();
	private boolean friendWanted;
	/** Голова скіна з сервера прийшла: перемалювати список. */
	private final Runnable faces = () -> SwingUtilities.invokeLater(this::repaint);

	public AccountSelectDialog(Window owner, Launcher launcher) {
		this(owner, launcher, null);
	}

	public AccountSelectDialog(Window owner, Launcher launcher, com.skcraft.launcher.Instance instance) {
		super(owner, ModalityType.DOCUMENT_MODAL);

		this.launcher = launcher;
		this.instance = instance;
		// 29.12.2026: ліцензія і локальний акаунт з тим самим ніком одним рядком
		this.rows = new com.skcraft.launcher.auth.MergedAccounts(launcher.getAccounts(), ms -> instance != null
				&& com.gummer.launcher.util.OfflineUuid.playedOnlyOffline(instance.getContentDir(), ms.getUsername(), ms.getUuid()));
		this.accountList = new JList<>(rows);

		com.gummer.launcher.account.FriendHeads.addListener(faces);
		setTitle(SharedLocale.tr("accounts.title"));
		initComponents();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		com.gummer.launcher.ui.UiHooks.skin(this);
		setResizable(false);
		pack();
		setLocationRelativeTo(owner);

		loginButton.requestFocusInWindow();
	}

	private static final int W = 440;

	private static Color ui(String key, int back) {
		Color c = UIManager.getColor(key);
		return c != null ? c : new Color(back);
	}

	/**
	 * 22.12.2026 (гаммер: «Вікно запуск бачуть всі, а воно піздєц))»): одна колонка замість двох. Зверху назва і збірка,
	 * далі акаунти картками (клік обирає, подвійний одразу грає, кошик видаляє), під ними два способи додати, внизу «Грати».
	 */
	private void initComponents() {
		setLayout(new BorderLayout());
		JPanel p = new JPanel(Mig.of("insets 20 22 20 22, wrap 1, gap 0 0, hidemode 3", "[" + W + "!,fill]", ""));

		JLabel head = new JLabel(SharedLocale.tr("accounts.title"));
		head.setFont(Fonts.derive(head.getFont(), Font.BOLD, 19f));
		p.add(head, "wmin 0");
		if (instance != null) {
			JLabel build = new JLabel(instance.getTitle());
			build.setFont(build.getFont().deriveFont(13f));
			build.setForeground(ui("Label.disabledForeground", 0xA6ADB7));
			p.add(build, "wmin 0, gaptop 2");
		}

		accountList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		accountList.setLayoutOrientation(JList.VERTICAL);
		accountList.setOpaque(false);
		accountList.setFocusable(false);
		accountList.setFixedCellHeight(AccountRow.H);
		final AccountRow row = new AccountRow();
		accountList.setCellRenderer(row);
		accountList.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		int n = accountList.getModel().getSize();
		accountList.setVisibleRowCount(Math.max(1, Math.min(5, n)));
		final JScrollPane pane = new JScrollPane(accountList, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		pane.setBorder(BorderFactory.createEmptyBorder());
		pane.setOpaque(false);
		pane.getViewport().setOpaque(false);
		pane.getVerticalScrollBar().setUnitIncrement(AccountRow.H / 2);
		pane.setVisible(n > 0);
		p.add(pane, "gaptop 14, h " + AccountRow.H * Math.max(1, Math.min(5, n)) + "!");
		listPane = pane;

		final JLabel empty = new JLabel("<html><div style='width:" + (W * 3 / 4 - 20) + "px'>" + SharedLocale.tr("accounts.empty") + "</div></html>");
		empty.setFont(empty.getFont().deriveFont(13.5f));
		empty.setForeground(ui("Label.disabledForeground", 0xA6ADB7));
		empty.setVisible(n == 0);
		p.add(empty, "gaptop 14");

		p.add(skinHint(), "gaptop 8");

		addOfflineButton.setText(SharedLocale.tr("accounts.newLocal"));
		addOfflineButton.setFont(Fonts.derive(addOfflineButton.getFont(), Font.BOLD, 13f));
		// 29.11.2026 (власник: «кілька людей мене питало, нашо там майкрософт»): під назвою дрібно, для кого ця кнопка
		Color dim = ui("Label.disabledForeground", 0x9A9A9A);
		addMicrosoftButton.setText("<html><div style='text-align:center'><b>" + SharedLocale.tr("accounts.newMs") + "</b><br><span style='font-size:85%;color:"
				+ String.format("#%06X", dim.getRGB() & 0xFFFFFF) + "'>" + SharedLocale.tr("accounts.addMicrosoftSub") + "</span></div></html>");
		addMicrosoftButton.setFont(addMicrosoftButton.getFont().deriveFont(13f));
		JPanel add = new JPanel(Mig.of("insets 0, gap 10 0, fill", "[grow,fill,sg][grow,fill,sg]", "[46!,fill]"));
		add.setOpaque(false);
		add.add(addOfflineButton);
		add.add(addMicrosoftButton);
		p.add(add, "gaptop 12");

		// 26.11.2026: галочка «Грати з другом» над кнопкою запуску (лише для збірок, де помічник працює)
		friendBox.setText("<html><b>" + SharedLocale.tr("accounts.friend") + "</b><br><span style='font-size:90%;color:"
				+ String.format("#%06X", dim.getRGB() & 0xFFFFFF) + "'>" + SharedLocale.tr("accounts.friendSub") + "</span></html>");
		friendBox.setFont(friendBox.getFont().deriveFont(13f));
		friendBox.setIconTextGap(10);
		friendBox.setToolTipText(SharedLocale.tr("accounts.friendTip"));
		friendBox.setFocusable(false);
		friendBox.setVisible(friendOffered());
		p.add(friendBox, "gaptop 14");

		loginButton.setFont(Fonts.derive(loginButton.getFont(), Font.BOLD, 17f));
		p.add(loginButton, "gaptop 14, h 48!");
		loginButton.setEnabled(n > 0);

		add(p, BorderLayout.CENTER);
		getRootPane().setDefaultButton(loginButton);

		loginButton.addActionListener(ev -> attemptExistingLogin(accountList.getSelectedValue()));
		addMicrosoftButton.addActionListener(ev -> attemptMicrosoftLogin(SharedLocale.tr("login.microsoft.seeBrowser")));
		addOfflineButton.addActionListener(ev -> addLocal());
		java.awt.event.MouseAdapter mouse = new java.awt.event.MouseAdapter() {
			@Override
			public void mouseMoved(java.awt.event.MouseEvent e) {
				int i = rowAt(e.getPoint());
				boolean bin = i >= 0 && AccountRow.bin(accountList, e.getX());
				if (i == row.hot && bin == row.hotBin) return;
				row.hot = i;
				row.hotBin = bin;
				accountList.setToolTipText(bin ? SharedLocale.tr("accounts.forgetTip") : null);
				accountList.repaint();
			}

			@Override
			public void mouseExited(java.awt.event.MouseEvent e) {
				row.hot = -1;
				row.hotBin = false;
				accountList.repaint();
			}

			@Override
			public void mouseClicked(java.awt.event.MouseEvent e) {
				int i = rowAt(e.getPoint());
				if (i < 0 || !SwingUtilities.isLeftMouseButton(e)) return;
				if (AccountRow.bin(accountList, e.getX())) {
					if (e.getClickCount() == 1) forget(i, pane, empty);
				} else if (e.getClickCount() == 2) {
					attemptExistingLogin(accountList.getModel().getElementAt(i));
				}
			}
		};
		accountList.addMouseListener(mouse);
		accountList.addMouseMotionListener(mouse);
		accountList.setSelectedIndex(0);
	}

	private int rowAt(Point at) {
		int i = accountList.locationToIndex(at);
		Rectangle r = i < 0 ? null : accountList.getCellBounds(i, i);
		return r != null && r.contains(at) ? i : -1;
	}

	private JScrollPane listPane;

	/** 23.12.2026: висота списку за кількістю акаунтів (додали чи прибрали тут же: раніше лишалась висота при відкритті). */
	private void fitList() {
		int n = accountList.getModel().getSize();
		LayoutManager m = listPane == null || listPane.getParent() == null ? null : listPane.getParent().getLayout();
		if (!(m instanceof MigLayout)) return;
		accountList.setVisibleRowCount(Math.max(1, Math.min(5, n)));
		((MigLayout) m).setComponentConstraints(listPane, "gaptop 14, h " + AccountRow.H * Math.max(1, Math.min(5, n)) + "!");
		listPane.getParent().revalidate();
	}

	private void forget(int i, JScrollPane pane, JLabel empty) {
		SavedSession v = accountList.getModel().getElementAt(i);
		SavedSession was = accountList.getSelectedValue();
		if (!SwingHelper.confirmDialog(this, SharedLocale.tr("accounts.forgetAsk", v.getUsername()), SharedLocale.tr("accounts.confirmForgetTitle"))) return;
		rows.forget(v);
		int n = accountList.getModel().getSize();
		if (n > 0 && (was == v || accountList.getSelectedIndex() < 0)) accountList.setSelectedIndex(0);
		pane.setVisible(n > 0);
		empty.setVisible(n == 0);
		loginButton.setEnabled(n > 0);
		fitList();
		pack();
	}

	private void addLocal() {
		Session made = OfflineLoginDialog.show(this, launcher);
		if (made == null) return;
		AccountList all = launcher.getAccounts();
		boolean have = false;
		for (int i = 0; i < all.getSize() && !have; i++) {
			SavedSession v = all.getElementAt(i);
			have = v.getUsername().equals(made.getName()) && v.getType() == UserType.LEGACY;
		}
		if (have) all.update(made.toSavedSession());
		else all.add(made.toSavedSession());
		setResult(made);
	}

	/**
	 * 22.12.2026 (гаммер у 26.2: «Не те шо плаща нема, ше й скін не мій»): він увійшов у GummerCraft як gummer, а першим у
	 * списку стояв test. Скін і плащ інші гравці шукають за ніком, і лаунчер про це мовчав. Тепер, коли обрано інший
	 * локальний нік, тут видно, під яким грати, і кнопка обирає його (немає в списку: додає).
	 */
	private JComponent skinHint() {
		final String nick = com.gummer.launcher.account.ServerAccount.savedNick();
		final JPanel p = new JPanel(Mig.of("insets 10 14 10 12, gap 12 0, fillx", "[0:0:,grow,fill][]", "")) {
			@Override
			protected void paintComponent(Graphics g0) {
				Graphics2D g = (Graphics2D) g0.create();
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setColor(new Color(255, 190, 60, 34));
				g.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
				g.dispose();
			}
		};
		p.setOpaque(false);
		p.setVisible(false);
		if (!nick.matches("[A-Za-z0-9_]{3,16}") || instance != null && com.gummer.launcher.account.LoginTicket.isStalDayZ(instance)) return p;
		JLabel text = new JLabel("<html><div style='width:" + (W * 3 / 4 - 120) + "px'>" + SharedLocale.tr("accounts.skinHint", nick) + "</div></html>");
		text.setFont(text.getFont().deriveFont(12.5f));
		p.add(text);
		JButton pick = new JButton(SharedLocale.tr("accounts.skinPick", nick));
		pick.setFont(Fonts.derive(pick.getFont(), Font.BOLD, 13f));
		pick.addActionListener(e -> {
			AccountList all = launcher.getAccounts();
			int at = rowOf(nick);
			if (at < 0) {
				all.add(new OfflineSession(nick).toSavedSession());
				at = rowOf(nick);
				fitList();
			}
			if (at >= 0) {
				accountList.setSelectedIndex(at);
				accountList.ensureIndexIsVisible(at);
			}
		});
		p.add(pick, "h 32!");
		accountList.addListSelectionListener(e -> {
			SavedSession v = accountList.getSelectedValue();
			boolean on = v != null && v.getType() == UserType.LEGACY && !nick.equalsIgnoreCase(v.getUsername());
			if (on == p.isVisible()) return;
			p.setVisible(on);
			if (isShowing()) pack();
		});
		return p;
	}

	/** Місце акаунта з цим ніком у списку або -1: локальний, а якщо він в одному рядку з ліцензією, то ліцензія. */
	private int rowOf(String nick) {
		int found = -1;
		for (int i = 0; i < rows.getSize(); i++) {
			SavedSession v = rows.getElementAt(i);
			if (!nick.equalsIgnoreCase(v.getUsername())) continue;
			if (v.getType() == UserType.LEGACY) return i;
			found = i;
		}
		return found;
	}

	@Override
	public void dispose() {
		com.gummer.launcher.account.FriendHeads.removeListener(faces);
		rows.release();
		accountList.setModel(new DefaultListModel<>());
		super.dispose();
	}

	public static Session showAccountRequest(Window owner, Launcher launcher) {
		return showAccountRequest(owner, launcher, null, null);
	}

	/**
	 * 26.11.2026: те саме для запуску збірки {@code instance}; {@code friend[0]} стає true, якщо гравець поставив
	 * галочку «Грати з другом» (тоді перед запуском відкривається помічник).
	 */
	public static Session showAccountRequest(Window owner, Launcher launcher, com.skcraft.launcher.Instance instance, boolean[] friend) {
		AccountSelectDialog dialog = new AccountSelectDialog(owner, launcher, instance);
		dialog.setVisible(true);
		if (friend != null && friend.length > 0) friend[0] = dialog.friendWanted;

		if (dialog.selected != null && dialog.selected.isOnline()) {
			launcher.getAccounts().update(dialog.selected.toSavedSession());
		}
		// 14.11.2026: останній використаний акаунт нагорі (і вибраний наступного разу, бо вибір стоїть на першому)
		if (dialog.selected != null) {
			launcher.getAccounts().moveToTop(dialog.selected.toSavedSession());
		}

		Persistence.commitAndForget(launcher.getAccounts());

		return dialog.selected;
	}

	private void setResult(Session result) {
		this.selected = result;
		this.friendWanted = result != null && friendBox.isVisible() && friendBox.isSelected();
		dispose();
	}

	/**
	 * Чи пропонувати галочку: є помічник (головне вікно зареєструвало {@code UiHooks.friendPlay}), збірка з
	 * завантажувачем гравця (не Main, не StalDayZ) і мода для гри з другом у ній ще немає. Моди читаються з кешу
	 * {@code ModInfo}; якщо не встигли за 300 мс, галочки цього разу немає (вікно не чекає).
	 */
	private boolean friendOffered() {
		if (instance == null || com.gummer.launcher.ui.UiHooks.friendPlay == null) return false;
		if (com.gummer.launcher.account.FriendJoin.joins(instance)) return false;
		com.gummer.launcher.manage.FriendPlay.Availability av = com.gummer.launcher.manage.FriendPlay.availability(instance);
		// 27.11.2026: ваніль теж: помічник зробить копію з завантажувачем, а ваніль не запускається
		boolean playable = com.gummer.launcher.manage.FriendPlay.playable(instance); // 27.12.2026: і ваніль без копії
		if (av == com.gummer.launcher.manage.FriendPlay.Availability.VANILLA && !playable) return true;
		if (!playable) return false;
		java.util.concurrent.FutureTask<Boolean> has = new java.util.concurrent.FutureTask<Boolean>(
				() -> com.gummer.launcher.manage.FriendPlay.hasFriendMod(instance));
		Thread t = new Thread(has, "friend-mod-check");
		t.setDaemon(true);
		t.start();
		try {
			return !has.get(300, java.util.concurrent.TimeUnit.MILLISECONDS);
		} catch (Exception e) {
			has.cancel(true);
			return false;
		}
	}

	private void attemptMicrosoftLogin(String status) {
		SettableProgress progress = new SettableProgress(status, -1);

		ListenableFuture<?> future = launcher.getExecutor().submit(() -> {
			Session newSession = launcher.getMicrosoftLogin().login(() ->
					progress.set(SharedLocale.tr("login.loggingInStatus"), -1));

			if (newSession != null) {
				launcher.getAccounts().update(newSession.toSavedSession());
				setResult(newSession);
				// 21.12.2026 (#550): цією ж ліцензією ще й в Акаунт ГК (пропонує головне вікно, гра запускається далі)
				java.util.function.Consumer<Session> after = com.gummer.launcher.ui.UiHooks.afterMicrosoft;
				if (after != null) SwingUtilities.invokeLater(() -> after.accept(newSession));
			}

			return null;
		});

		ProgressDialog.showProgress(this, future, progress,
				SharedLocale.tr("login.loggingInTitle"), status);
		SwingHelper.addErrorDialogCallback(this, future);
	}

	private void attemptExistingLogin(SavedSession session) {
		if (session == null) return;

		// local (offline) accounts have no session to restore: start them directly
		if (accountList.getSelectedValue() != null) {
			if (session.getType().equals(UserType.LEGACY)) {
				setResult(new OfflineSession(session.getUsername()));
				return;
			}
		}

		LoginService loginService = launcher.getLoginService(session.getType());
		RestoreSessionCallable callable = new RestoreSessionCallable(loginService, session);

		ObservableFuture<Session> future = new ObservableFuture<>(launcher.getExecutor().submit(callable), callable);
		Futures.addCallback(future, new FutureCallback<Session>() {
			@Override
			public void onSuccess(Session result) {
				setResult(result);
			}

			@Override
			public void onFailure(Throwable t) {
				if (t instanceof AuthenticationException && ((AuthenticationException) t).isInvalidatedSession()) {
					// Just need to log in again
					relogin(session, t.getLocalizedMessage());
				} else if (isNetworkFailure(t) && session.getUsername() != null && session.getUuid() != null
						&& SwingHelper.confirmDialog(AccountSelectDialog.this,
							SharedLocale.tr("login.offlineFallback", session.getUsername()),
							SharedLocale.tr("login.offlineFallbackTitle"))) {
					// 1.32: гра без інтернету. Нік і UUID зі збереженого акаунта (ті самі світи одиночної гри), без токена:
					// одиночна гра і сервери без перевірки акаунта. Збережений акаунт не чіпаємо (isOnline=false).
					setResult(new OfflineSession(session.getUsername(), session.getUuid()));
				} else {
					SwingHelper.showErrorDialog(AccountSelectDialog.this, t.getLocalizedMessage(), SharedLocale.tr("errorTitle"), t);
				}
			}
		}, SwingExecutor.INSTANCE);

		ProgressDialog.showProgress(this, future, SharedLocale.tr("login.loggingInTitle"),
				SharedLocale.tr("login.loggingInStatus"));
	}

	/**
	 * Re-login to an expired session
	 */
	private void relogin(SavedSession session, String message) {
		if (session.getType() == UserType.MICROSOFT) {
			this.attemptMicrosoftLogin(message);
		} else {
			LoginDialog.ReloginDetails details = new LoginDialog.ReloginDetails(session.getUsername(),
					SharedLocale.tr("login.relogin", message));
			Session newSession = LoginDialog.showLoginRequest(AccountSelectDialog.this, launcher, details);

			launcher.getAccounts().update(newSession.toSavedSession());
			setResult(newSession);
		}
	}

	/** Помилка мережі (немає інтернету, DNS, таймаут), а не відмова Microsoft: тоді можна грати без інтернету. */
	public static boolean isNetworkFailure(Throwable t) {
		for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
			if (c instanceof AuthenticationException) return false;
			// 14.11.2026: файл пошкоджений навіть після повторних завантажень: не «немає інтернету», показати причину
			if (c instanceof com.skcraft.launcher.install.CorruptDownloadException) return false;
			if (c instanceof java.io.IOException) return true;
		}
		return false;
	}

	@RequiredArgsConstructor
	private static class RestoreSessionCallable implements Callable<Session>, ProgressObservable {
		private final LoginService service;
		private final SavedSession session;

		@Override
		public Session call() throws Exception {
			return service.restore(session);
		}

		@Override
		public String getStatus() {
			return SharedLocale.tr("accounts.refreshingStatus");
		}

		@Override
		public double getProgress() {
			return -1;
		}
	}

	/** Картка акаунта: голова скіна, нік, вид акаунта, кошик під мишею. */
	private static final class AccountRow extends JComponent implements ListCellRenderer<SavedSession> {
		static final int H = 58;
		private static final int FACE = 36, GAP = 6, BIN = 40;
		private static final Icon MS = SwingHelper.createIcon(Launcher.class, "ui/icon/color/ms.png");
		private static final Image STEVE = new ImageIcon(SwingHelper.createImage(Launcher.class, "default_skin.png")).getImage(); // одразу завантажена
		private final String mine = com.gummer.launcher.account.ServerAccount.savedNick();
		int hot = -1;
		boolean hotBin;
		private SavedSession v;
		private boolean on, over;
		/** Поруч є ліцензія з цим самим ніком: цей рядок лише для світів, де грали без неї. */
		private boolean twin;

		static boolean bin(JList<?> l, int x) {
			return x >= l.getWidth() - BIN;
		}

		@Override
		public Component getListCellRendererComponent(JList<? extends SavedSession> list, SavedSession value, int index, boolean selected, boolean focus) {
			v = value;
			twin = false;
			for (int i = 0; value.getType() == UserType.LEGACY && i < list.getModel().getSize(); i++) {
				SavedSession o = list.getModel().getElementAt(i);
				twin |= o.getType() == UserType.MICROSOFT && o.getUsername() != null && o.getUsername().equalsIgnoreCase(value.getUsername());
			}
			on = selected;
			over = index == hot;
			setFont(list.getFont());
			return this;
		}

		private static final java.util.Map<byte[], Image> MADE = new java.util.IdentityHashMap<byte[], Image>();

		private static Image face(SavedSession v) {
			if (v.getAvatarImage() != null) return MADE.computeIfAbsent(v.getAvatarImage(), b -> new ImageIcon(b).getImage());
			// 22.12.2026: у локальних ніків голова їхнього скіна GummerCraft; раніше всі були однаковим Стівом
			Image f = v.getUsername() == null ? null : com.gummer.launcher.account.FriendHeads.face(v.getUsername(),
					java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + v.getUsername()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(), "");
			return f != null ? f : STEVE;
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			Object text = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
			if (text instanceof java.util.Map) g.addRenderingHints((java.util.Map<?, ?>) text);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			int w = getWidth(), h = getHeight() - GAP;
			Color accent = ui("Button.default.background", 0x4E9E2C);
			g.setColor(on ? new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 60) : new Color(255, 255, 255, over ? 30 : 14));
			g.fillRoundRect(0, 0, w, h, 18, 18);
			com.gummer.launcher.ui.UiHooks.Ring ring = com.gummer.launcher.ui.UiHooks.ring;
			if (on && ring != null) ring.draw(g, w, h, 18, accent, 1.6);
			int y = (h - FACE) / 2;
			Shape was = g.getClip();
			g.clip(new java.awt.geom.RoundRectangle2D.Double(12, y, FACE, FACE, 10, 10));
			Image f = face(v);
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, f != null && f.getWidth(null) >= 24 && f.getWidth(null) != 32
					? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			g.drawImage(f, 12, y, FACE, FACE, null);
			g.setClip(was);
			boolean ms = v.getType() == UserType.MICROSOFT;
			int x = 12 + FACE + 12, right = w - (ms ? 40 : 14) - (over ? BIN - 8 : 0);
			g.setFont(Fonts.derive(getFont(), Font.BOLD, 15f));
			g.setColor(ui("Label.foreground", 0xF4F5F7));
			g.drawString(fit(g, String.valueOf(v.getUsername()), right - x), x, h / 2 - 2);
			g.setFont(Fonts.derive(getFont(), Font.PLAIN, 12f));
			g.setColor(ui("Label.disabledForeground", 0xA6ADB7));
			String kind = ms ? mine.equalsIgnoreCase(v.getUsername()) ? "accounts.kind.msGc" : "accounts.kind.ms"
					: twin ? "accounts.kind.worlds" : mine.equalsIgnoreCase(v.getUsername()) ? "accounts.kind.gc" : "accounts.kind.local";
			g.drawString(fit(g, SharedLocale.tr(kind), right - x), x, h / 2 + 15);
			if (ms) MS.paintIcon(this, g, w - 14 - MS.getIconWidth() - (over ? BIN - 8 : 0), (h - MS.getIconHeight()) / 2);
			if (over) bin(g, w - BIN / 2 - 4, h / 2);
			g.dispose();
		}

		private void bin(Graphics2D g, int cx, int cy) {
			g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
			g.setColor(hotBin ? new Color(0xE5534B) : ui("Label.disabledForeground", 0xA6ADB7));
			g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new java.awt.geom.Line2D.Double(cx - 7, cy - 5, cx + 7, cy - 5));
			g.draw(new java.awt.geom.Line2D.Double(cx - 2.5, cy - 8, cx + 2.5, cy - 8));
			java.awt.geom.Path2D can = new java.awt.geom.Path2D.Double();
			can.moveTo(cx - 5.2, cy - 5);
			can.lineTo(cx - 4.4, cy + 8);
			can.lineTo(cx + 4.4, cy + 8);
			can.lineTo(cx + 5.2, cy - 5);
			g.draw(can);
			g.draw(new java.awt.geom.Line2D.Double(cx - 1.7, cy - 1.5, cx - 1.7, cy + 4.5));
			g.draw(new java.awt.geom.Line2D.Double(cx + 1.7, cy - 1.5, cx + 1.7, cy + 4.5));
		}

		private static String fit(Graphics2D g, String s, int w) {
			FontMetrics fm = g.getFontMetrics();
			if (fm.stringWidth(s) <= w) return s;
			while (s.length() > 1 && fm.stringWidth(s + "...") > w) s = s.substring(0, s.length() - 1);
			return s + "...";
		}
	}
}
