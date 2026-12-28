/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.support.SupportMessage;
import com.gummer.launcher.support.SupportService;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * 16.11.2026: число непрочитаних відповідей підтримки на кнопці «Підтримка» у всіх трьох виглядах.
 *
 * <p>Раніше перевірка була лише раз при старті, тож відповідь, що прийшла, поки лаунчер відкритий, гравець не бачив.
 * Тепер: перша перевірка через {@link #FIRST_MS} після показу вікна, далі кожні {@link #EVERY_MS}, лише поки вікно
 * видно (під час гри вікно сховане, запитів немає) і лише якщо в гравця є розмова (інакше мережі немає взагалі). Поки
 * відкрите вікно підтримки, воно саме показує відповіді і позначає їх прочитаними: значок 0. Сповіщення лише тоді,
 * коли непрочитаних стало більше, ніж було.</p>
 *
 * <p>20.11.2026 (тікет #88, власник: «варто зробити трішки більше "сповіщення" про повідомлення від тех підтримки, бо
 * їх толком не читають»): крім значка і тосту, нова відповідь відкриває вікно з її текстом і кнопкою «Відкрити чат»
 * ({@link #popup}). Раз на кожну нову відповідь за запуск лаунчера: «Пізніше» не повторюється щохвилини, але при
 * наступному запуску, поки відповідь не прочитано, вікно з'явиться знову.</p>
 */
@Log
public final class SupportUnread {

    static final int FIRST_MS = 1500;
    static final int EVERY_MS = 60_000;
    /**
     * 30.11.2026 (власник: «пишу тести - ні сповіщення, ні звуку, ні спливаючого вікна, ні навіть індикатора»): раз на
     * хвилину це до 60 с тиші після відповіді, і гравець вирішує, що нічого не прийшло. Поки розмова «гаряча»
     * ({@link #hot}), перевірка раз на {@value} мс.
     */
    static final int HOT_MS = 10_000;
    /** Гаряча розмова: останнє повідомлення свіже, або гравець чекає відповіді (його повідомлення останнє) не довше доби. */
    static final long HOT_RECENT_MS = 30 * 60 * 1000L, HOT_WAITING_MS = 24 * 60 * 60 * 1000L;

    /**
     * 19.12.2026: з живим {@link com.gummer.launcher.account.Push} про нову відповідь каже сервер, а таймер лише дивиться на
     * {@link #dirty} (без мережі). Страховка: перечитати раз на стільки мс.
     */
    static final long PUSH_SAFETY_MS = 10 * 60 * 1000L;

    private final Runnable pushListener = () -> SwingUtilities.invokeLater(this::pushed);
    /** Є про що спитати сервер: старт, підказка, перепідключення або минула перевірка не вдалась. */
    private boolean dirty = true;
    private long checkedAt;
    private final Window frame;
    private final SupportService service;
    private final IntConsumer onCount;
    private final Runnable onNewReply;
    private final Supplier<Instance> selected;
    private final Timer timer;
    /** Найновіша відповідь, яку вже показано у вікні (на весь процес: вікно лаунчера перестворюється після гри). */
    private static long popupShownId;
    private static boolean popupOpen;
    private int last;
    private boolean busy;
    /** Останній спостерігач (вікно лаунчера перестворюється після гри і при зміні вигляду). */
    private static SupportUnread current;

    /**
     * 30.11.2026 (власник: «коли я клацаю "підтримка" зі сповіщення нехай індикатор в підтримці обнуляється одразу»):
     * чат відкрито чи він перед очима: число на «Підтримці» зникає одразу, а не з наступною перевіркою (до 10 с).
     * Лише з потоку Swing.
     */
    static void readNow() {
        GameSupportWatch.read(); // 25.12.2026: і в оверлеї, інакше в наступній грі там лишалось би старе число
        SupportUnread u = current;
        if (u == null) return;
        u.last = 0;
        u.onCount.accept(0);
        hideCards();
        String title = com.skcraft.launcher.util.SharedLocale.tr("notify.supportTitle");
        Toasts.seen(x -> title.equals(x.title)); // 24.12.2026: і на дзвіночку
    }

    /** 25.12.2026: вікно лаунчера на екрані: чат підтримки в ньому. false: вікна немає (гравець у грі). */
    static boolean openChat() {
        SupportUnread u = current;
        if (u == null || !u.frame.isShowing() || u.frame instanceof Frame && (((Frame) u.frame).getExtendedState() & Frame.ICONIFIED) != 0) return false;
        u.frame.toFront();
        SupportDialog.showFor(u.frame, u.service, u.selected);
        return true;
    }

    /** 28.12.2026: плашка у вікні лаунчера «нове повідомлення від адміністрації»: клік відкриває чат, хрестик лише прибирає. */
    static void notice(Frame f) {
        String text = com.skcraft.launcher.util.SharedLocale.tr("support.newReply");
        if (!com.gummer.launcher.look.Toast.show(f, com.gummer.launcher.popup.Notification.Type.INFO, text, null, SupportUnread::openChat)) {
            com.gummer.launcher.popup.ShowNotification.showNotification(f, SupportUnread.class, com.gummer.launcher.popup.Notification.Type.INFO, text);
        }
    }

    /** Картка про нову відповідь у кутку екрана, поки висить. */
    private static JWindow card;

    /** Картка про відповідь, яку вже читають, не потрібна; попередня теж, коли є новіша. */
    static void card(JWindow w) {
        if (card != null && card != w) Toasts.close(card);
        card = w;
    }

    private static void hideCards() {
        card(null);
        com.gummer.launcher.look.Toast.dismiss(com.skcraft.launcher.util.SharedLocale.tr("support.newReply"));
    }

    /**
     * @param onCount    у потоці Swing: скільки непрочитаних (0: значок сховати)
     * @param onNewReply у потоці Swing: непрочитаних побільшало (сповіщення)
     */
    public static SupportUnread watch(Window frame, SupportService service, Supplier<Instance> selected,
                                      IntConsumer onCount, Runnable onNewReply) {
        return new SupportUnread(frame, service, selected, onCount, onNewReply);
    }

    private SupportUnread(Window frame, SupportService service, Supplier<Instance> selected, IntConsumer onCount, Runnable onNewReply) {
        this.frame = frame;
        this.service = service;
        this.selected = selected;
        this.onCount = onCount;
        this.onNewReply = onNewReply;
        current = this;
        // до першої вдалої перевірки часто: на старті вікно ще не видно, і перша спроба пропускається (тоді чекали хвилину)
        timer = new Timer(HOT_MS, e -> check());
        timer.setInitialDelay(FIRST_MS);
        timer.start();
        com.gummer.launcher.account.Push.addSupportListener(pushListener);
        SupportService.addSwitchListener(switchListener);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                timer.stop(); // вікно перестворюється після гри і при зміні вигляду
                com.gummer.launcher.account.Push.removeSupportListener(pushListener);
                SupportService.removeSwitchListener(switchListener);
            }
        });
    }

    /** 19.12.2026: ввійшли в інший акаунт: число і картки були про чужу розмову. */
    private final Runnable switchListener = () -> SwingUtilities.invokeLater(this::switched);

    private void switched() {
        last = 0;
        onCount.accept(0);
        hideCards();
        pushed();
    }

    private void pushed() {
        dirty = true;
        if (timer.isRunning()) check();
    }

    private void check() {
        // 30.11.2026: відкрите, але у фоні вікно чату вже не «прочитало все»: значок рахуємо далі (сповіщення тоді
        // дає саме вікно чату, тут лише число на кнопці)
        if (SupportDialog.isWatched()) {
            last = 0;
            onCount.accept(0);
            return;
        }
        if (busy || !frame.isShowing() || !service.hasConversation()) return;
        long now = System.currentTimeMillis();
        if (!dirty && com.gummer.launcher.account.Push.support() && now - checkedAt < PUSH_SAFETY_MS) return;
        busy = true;
        dirty = false;
        checkedAt = now;
        service.rereadSeen(); // 25.12.2026: відповідь могли прочитати в оверлеї, а там свій екземпляр
        final int whose = SupportService.generation();
        new SwingWorker<List<SupportMessage>, Void>() {
            @Override
            protected List<SupportMessage> doInBackground() throws Exception {
                return service.messages();
            }

            @Override
            protected void done() {
                busy = false;
                try {
                    List<SupportMessage> all = get();
                    if (whose != SupportService.generation()) { // поки питали, ввійшли в інший акаунт
                        pushed();
                        return;
                    }
                    List<SupportMessage> unread = unread(all, service.getState().lastSeenMessageId);
                    // з живим push тік без мережі, тож частий: підказку, що прийшла зі схованим вікном, видно одразу після показу
                    timer.setDelay(com.gummer.launcher.account.Push.support() || hot(all, System.currentTimeMillis()) ? HOT_MS : EVERY_MS);
                    int n = SupportDialog.isWatched() ? 0 : unread.size();
                    onCount.accept(n);
                    boolean chatOpen = SupportDialog.isOpen();
                    if (n != last) {
                        log.info("Support: " + n + " unread repl" + (n == 1 ? "y" : "ies") + (chatOpen ? ", chat open in the background" : "")
                                + (frame.isActive() ? "" : ", launcher in the background") + ", next check in " + timer.getDelay() / 1000 + " s");
                    }
                    if (n > last && !chatOpen) onNewReply.run();
                    last = n;
                    if (n > 0 && !chatOpen) popup(unread.get(unread.size() - 1), n);
                } catch (Exception e) {
                    dirty = true;
                    log.log(Level.INFO, "Support: could not check replies: " + e);
                }
            }
        }.execute();
    }

    /** Непрочитані відповіді адміна з усіх повідомлень (як {@link SupportService#unreadReplyMessages}), від старих до нових. */
    static List<SupportMessage> unread(List<SupportMessage> all, long seen) {
        List<SupportMessage> out = new java.util.ArrayList<SupportMessage>();
        for (SupportMessage m : all) {
            if (!m.isFromPlayer() && m.messageType == 1 && m.id > seen) out.add(m);
        }
        return out;
    }

    /** Чи перевіряти часто ({@link #HOT_MS}): останнє повідомлення розмови свіже, або воно від гравця і він чекає відповіді. */
    static boolean hot(List<SupportMessage> all, long now) {
        if (all.isEmpty()) return false;
        SupportMessage newest = all.get(all.size() - 1);
        long age = now - newest.createdAt;
        return age < HOT_RECENT_MS || newest.isFromPlayer() && age < HOT_WAITING_MS;
    }

    /** Вікно з текстом найновішої відповіді: «Відкрити чат» або «Пізніше». */
    private void popup(SupportMessage newest, int count) {
        if (newest.id <= popupShownId || popupOpen || !frame.isShowing() || SupportDialog.isOpen()) return;
        popupShownId = newest.id;
        String body = newest.content != null ? newest.content.trim() : "";
        if (body.isEmpty() && !newest.attachments.isEmpty()) body = com.skcraft.launcher.util.SharedLocale.tr("support.popupAttachment");
        // 30.11.2026: лаунчер у фоні чи згорнутий: вікно з відповіддю з'явилось би за браузером без звуку. Тоді картка
        // поверх усього зі звуком, клік відкриває чат; значок на «Підтримці» лишається, поки відповідь не прочитано
        if (!frame.isActive()) {
            log.info("Support: new reply " + newest.id + ", launcher in the background: corner card");
            String shortBody = body.replaceAll("\\s+", " ");
            if (shortBody.length() > 140) shortBody = shortBody.substring(0, 140) + "...";
            card(Toasts.news(FunIcon.Kind.CHAT, com.skcraft.launcher.util.SharedLocale.tr("notify.supportTitle"), shortBody, "support"));
            return;
        }
        log.info("Support: new reply " + newest.id + ": window with the reply");
        Toasts.chime();
        if (body.length() > 700) body = body.substring(0, 700) + "...";
        String who = newest.senderName != null && !newest.senderName.trim().isEmpty()
                ? newest.senderName.trim() : com.skcraft.launcher.util.SharedLocale.tr("support.popupAdmin");

        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        JLabel head = new JLabel(com.skcraft.launcher.util.SharedLocale.tr(count > 1 ? "support.popupHeadMany" : "support.popupHead", who, count));
        head.setFont(Fonts.derive(head.getFont(), Font.BOLD));
        p.add(head, BorderLayout.NORTH);
        JTextArea text = new JTextArea(body);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setEditable(false);
        text.setRows(Math.min(10, Math.max(3, body.length() / 50 + 1)));
        text.setColumns(44);
        text.setCaretPosition(0);
        JScrollPane sp = new JScrollPane(text);
        p.add(sp, BorderLayout.CENTER);
        p.add(new JLabel(com.skcraft.launcher.util.SharedLocale.tr("support.popupHint")), BorderLayout.SOUTH);

        String open = com.skcraft.launcher.util.SharedLocale.tr("support.popupOpen");
        String later = com.skcraft.launcher.util.SharedLocale.tr("support.popupLater");
        popupOpen = true;
        int a;
        try {
            a = JOptionPane.showOptionDialog(frame, p, com.skcraft.launcher.util.SharedLocale.tr("support.popupTitle"), JOptionPane.DEFAULT_OPTION,
                    JOptionPane.INFORMATION_MESSAGE, null, new Object[]{open, later}, open);
        } finally {
            popupOpen = false;
        }
        if (a == 0) SupportDialog.showFor(frame, service, selected);
    }

    /**
     * Червоний значок з числом у правому верхньому куті кнопки (1-9, далі «9+»), з темним обідком, щоб читався на
     * будь-якому фоні. Розмір кнопки не міняє: нічого не стрибає.
     *
     * @param right правий край значка, {@code top} верхній
     */
    public static void paint(Graphics2D g, int count, int right, int top, Color ring) {
        if (count <= 0) return;
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            com.gummer.launcher.look.TextAA.apply(g2);
            String text = count > 9 ? "9+" : String.valueOf(count);
            Font f = Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 10.5f);
            FontMetrics fm = g2.getFontMetrics(f);
            int h = 16;
            int w = Math.max(h, fm.stringWidth(text) + 9);
            int x = right - w, y = top;
            g2.setColor(ring);
            g2.fillRoundRect(x - 2, y - 2, w + 4, h + 4, h + 4, h + 4);
            g2.setColor(new Color(0xE5, 0x39, 0x35));
            g2.fillRoundRect(x, y, w, h, h, h);
            g2.setColor(Color.WHITE);
            // 01.12.2026 (власник: «цифра в кружечку не по центру»): центр за контуром самих цифр, а не за висотою рядка
            // шрифту (у ній є місце під «хвостики» літер, тож цифра сідала нижче центру) і без округлення до цілих пікселів
            // 16.12.2026 (гаммер: «циферка не в центрі кола ... ми вже це рішали»): drawGlyphVector на масштабі екрана 125-150%
            // ще підтягував цифру до пікселів (зсув ліворуч і вгору). Тепер як FunIcon.centerText: контур цифри заливається
            // фігурою, точно по центру кружечка
            FunIcon.centerText(g2, f, text, x + w / 2.0, y + h / 2.0);
        } finally {
            g2.dispose();
        }
    }
}
