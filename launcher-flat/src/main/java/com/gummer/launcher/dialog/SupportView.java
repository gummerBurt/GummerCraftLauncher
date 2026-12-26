/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Push;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.support.SupportMessage;
import com.gummer.launcher.support.SupportService;
import com.gummer.launcher.swing.Mig;
import lombok.extern.java.Log;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (гаммер: «Додати в оверлей окремо вкладку "Підтримка", щоб відповідь підтримки можна було прочитати в
 * оверлеї»): під час гри відповідь приходила карткою з початком тексту, а цілу було видно лише після гри. Розділ є лише
 * в оверлеї: та сама розмова, що у вікні {@link SupportDialog}, і поле, щоб відповісти. Нове звернення, як і раніше, з
 * лаунчера.
 */
@Log
final class SupportView extends DockView {

    private static final int POLL_MS = 5000;
    /** З живим {@link Push} розмова перечитується лише про всяк раз на стільки мс. */
    private static final long PUSH_SAFETY_MS = 120_000L;
    private static final String TALK = "talk", NONE = "none";

    private final CommunityDock.Rows talk = new CommunityDock.Rows();
    private final JScrollPane scroll = scroll(talk);
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JTextArea reply = SupportDialog.replyField();
    private final JButton send = LookUi.primary(new JButton(tr("support.reply")));
    private final JTextArea error = KidUi.text("", 13f, false);
    private final JLabel status = com.gummer.launcher.look.Loading.autoDots(new JLabel(" "));
    private final SupportShots shots = new SupportShots(this::window, this::revalidate);

    private final Timer poll = new Timer(POLL_MS, e -> tick());
    private final Runnable pushed = () -> SwingUtilities.invokeLater(this::pushed);
    private long askedAt;
    private boolean on, asking, again;
    /** Рядок під полем каже про надсилання: опитування розмови його не чіпає, інакше помилка зникала б за кілька секунд. */
    private boolean sending;
    /** Видно кінець розмови: він лишається на місці і тоді, коли під розмовою стало менше місця (рядок помилки, скріншоти). */
    private boolean low = true;
    private int barMax, barSeen;
    /** Що намальовано: останнє повідомлення, ширина і чия розмова. */
    private long shownMax = -1, seenMax;
    private int shownW, shownFor = -1;
    private List<SupportMessage> last;

    SupportView() {
        setBorder(sheet());
        LookTheme.Palette p = LookTheme.palette();
        body.setOpaque(false);
        JPanel t = new JPanel(new BorderLayout());
        t.setOpaque(false);
        scroll.setBorder(new EmptyBorder(4, 14, 0, 4));
        t.add(scroll);
        final JScrollBar bar = scroll.getVerticalScrollBar();
        bar.addAdjustmentListener(e -> {
            if (barMax == bar.getMaximum() && barSeen == bar.getVisibleAmount()) {
                low = bar.getValue() + barSeen >= barMax - 40; // гортає гравець
                return;
            }
            barMax = bar.getMaximum();
            barSeen = bar.getVisibleAmount();
            if (low) SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
        });
        JPanel bottom = new JPanel(Mig.of("insets 8 14 12 14, wrap 1, gap 0 6, hidemode 3", "[0:0:,grow,fill]", ""));
        bottom.setOpaque(false);
        bottom.add(new JScrollPane(reply), "h 68!");
        shots.accept(reply);
        bottom.add(shots, "wmin 0");
        error.setForeground(p.danger);
        error.setVisible(false);
        bottom.add(error, "wmin 0");
        JPanel row = new JPanel(Mig.of("insets 0, fillx", "[0:0:,grow,fill][]", ""));
        row.setOpaque(false);
        status.setForeground(p.text2);
        row.add(status, "wmin 0");
        send.addActionListener(e -> send());
        row.add(send, "hmin 36, wmin 130");
        bottom.add(row);
        t.add(bottom, BorderLayout.SOUTH);
        body.add(t, TALK);
        body.add(DockUi.empty(FunIcon.Kind.BUOY, tr("support.gameNone")), NONE);
        add(body);
    }

    private static SupportService service() {
        return GameSupportWatch.service();
    }

    @Override
    boolean compactHead() {
        return true;
    }

    @Override
    void opened() {
        SupportService s = service();
        if (s != null) s.reload(); // звернення могли створити з вікна лаунчера, у нього свій екземпляр
        boolean has = s != null && s.hasConversation();
        cards.show(body, has ? TALK : NONE);
        if (!has) {
            closed(); // міг опитувати розмову попереднього акаунта
            return;
        }
        if (!on) {
            on = true;
            Push.addSupportListener(pushed);
            poll.start();
        }
        if (shownFor != SupportService.generation()) forget(); // ввійшли в інший акаунт: попередня розмова чужа
        low = true; // вкладку відкривають заради останньої відповіді
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(Integer.MAX_VALUE));
        seen();
        load();
        SwingUtilities.invokeLater(reply::requestFocusInWindow);
    }

    @Override
    void closed() {
        if (!on) return;
        on = false;
        poll.stop();
        Push.removeSupportListener(pushed);
    }

    @Override
    void refresh() {
    }

    @Override
    void rewidth() {
        if (last != null && shownW != width()) show(last, false);
    }

    private void forget() {
        shownFor = SupportService.generation();
        shownMax = -1;
        seenMax = 0;
        last = null;
        talk.removeAll();
        reply.setText("");
        shots.clear();
        sending = false;
        say(null, " ");
    }

    /** Під полем: помилка або що зараз робиться. */
    private void say(String bad, String now) {
        error.setText(bad == null ? "" : bad);
        if (bad != null) DockUi.fixed(error, Math.max(200, getWidth() - 48));
        error.setVisible(bad != null);
        status.setText(now);
        revalidate();
    }

    private void tick() {
        seen(); // відповідь показано, поки вікно було позаду, а тепер воно попереду
        if (!Push.support() || System.currentTimeMillis() - askedAt >= PUSH_SAFETY_MS) load();
    }

    private void pushed() {
        if (!on) return;
        if (asking) again = true;
        else load();
    }

    private void load() {
        final SupportService s = service();
        if (asking || s == null) return;
        asking = true;
        askedAt = System.currentTimeMillis();
        if (last == null) say(null, tr("support.chatLoading"));
        final int whose = SupportService.generation();
        new SwingWorker<List<SupportMessage>, Void>() {
            @Override
            protected List<SupportMessage> doInBackground() throws Exception {
                return s.messages();
            }

            @Override
            protected void done() {
                asking = false;
                boolean more = again;
                again = false;
                if (whose != SupportService.generation()) { // відповідь про розмову попереднього акаунта
                    if (on) opened();
                    return;
                }
                try {
                    List<SupportMessage> got = get();
                    if (!sending && (last == null || error.isVisible())) say(null, " ");
                    show(got, true);
                    if (on) seen();
                } catch (InterruptedException | ExecutionException e) {
                    askedAt = 0; // наступний тік спробує знову, і з живим push теж
                    log.log(Level.INFO, "Support: could not load messages in the overlay: " + e);
                    if (on && !sending) say(tr("support.loadFailed"), " ");
                }
                if (more && on) load();
            }
        }.execute();
    }

    /** Ширина бульбашки: не ширше, ніж у вікні підтримки, а у вузькій панелі за нею. */
    private int width() {
        return Math.min(SupportDialog.W, Math.max(240, getWidth() - 50));
    }

    private void show(List<SupportMessage> all, boolean fresh) {
        long max = 0;
        for (SupportMessage m : all) max = Math.max(max, m.id);
        last = all;
        if (fresh && max == shownMax && shownW == width()) return; // нічого нового: прокрутку не збиваємо
        final JScrollBar bar = scroll.getVerticalScrollBar();
        boolean down = max != shownMax || low;
        low = down;
        shownMax = max;
        shownW = width();
        SupportDialog.fill(talk, all, shownW, this);
        if (down) SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> bar.setValue(Integer.MAX_VALUE)));
    }

    /** Розмова перед очима: відповіді прочитано, картка і числа більше не потрібні. */
    private void seen() {
        SupportService s = service();
        if (s == null || shownMax <= 0 || !CommunityDock.looking(CommunityDock.Section.SUPPORT)) return;
        if (shownMax == seenMax && GameSupportWatch.unread() == 0) return;
        seenMax = shownMax;
        s.reload(); // не затерти звернення, яке тим часом створило вікно лаунчера
        s.markSeen(shownMax);
        SupportUnread.readNow();
    }

    private void send() {
        final SupportService s = service();
        final String text = reply.getText().trim();
        final List<java.io.File> files = shots.files();
        if (s == null || text.isEmpty() && files.isEmpty()) return;
        s.reload(); // відповідь іде в останнє звернення, навіть якщо його створили щойно з вікна лаунчера
        busy(true);
        sending = true;
        say(null, tr("support.sending"));
        final int whose = SupportService.generation();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                s.send(text, SupportShots.read(files));
                return null;
            }

            @Override
            protected void done() {
                busy(false);
                try {
                    get();
                    if (whose != SupportService.generation()) return;
                    sending = false;
                    reply.setText("");
                    shots.clear();
                    say(null, " ");
                    if (asking) again = true;
                    else load();
                } catch (InterruptedException | ExecutionException e) {
                    log.log(Level.WARNING, "Support: reply from the overlay failed", e);
                    say(SupportDialog.failText(e), " ");
                }
            }
        }.execute();
    }

    private void busy(boolean b) {
        send.setEnabled(!b);
        reply.setEditable(!b);
        shots.setEnabled(!b);
    }
}
