/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Push;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.support.SupportClient;
import com.gummer.launcher.support.SupportMessage;
import lombok.extern.java.Log;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.List;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 25.12.2026: розмова з підтримкою ГК хоста у вікні «Мій сервер» ({@link HostTalk}). Поле і бульбашки ті самі, що в {@link SupportView}. */
@Log
final class HostChat extends JPanel {

    /** Сервіс і nginx перед ним приймають до 4 МБ: більші скріншоти стискаються. */
    private static final long SHOT_MAX = 3_900_000L;
    /** Лише поки немає {@link Push}: подія про відповідь тоді не прийде. */
    private static final int NO_PUSH_MS = 15_000;

    private final java.util.function.Supplier<String> server;
    private final CommunityDock.Rows talk = new CommunityDock.Rows();
    private final JScrollPane scroll = DockView.scroll(talk);
    private final JTextArea reply = SupportDialog.replyField();
    private final JButton send = LookUi.primary(new JButton(tr("support.reply")));
    private final JTextArea error = KidUi.text("", 13f, false);
    private final JLabel status = com.gummer.launcher.look.Loading.autoDots(new JLabel(" "));
    private final SupportShots shots = new SupportShots(() -> SwingUtilities.getWindowAncestor(this), this::revalidate);
    private final Runnable changed = this::changed;
    private final Timer noPush = new Timer(NO_PUSH_MS, e -> {
        if (!Push.authed()) HostTalk.load();
    });
    private boolean sending;
    private List<SupportMessage> shown;
    private int shownW;

    /** {@code server}: про який сервер звернення (підтримка бачить це поруч з текстом). */
    HostChat(java.util.function.Supplier<String> server) {
        super(new BorderLayout());
        this.server = server;
        setOpaque(false);
        scroll.setBorder(new EmptyBorder(4, 0, 0, 0));
        add(scroll);
        JPanel bottom = new JPanel(Mig.of("insets 10 0 0 0, wrap 1, gap 0 6, hidemode 3", "[0:0:,grow,fill]", ""));
        bottom.setOpaque(false);
        bottom.add(new JScrollPane(reply), "h 68!");
        shots.accept(reply);
        bottom.add(shots, "wmin 0");
        error.setForeground(LookTheme.palette().danger);
        error.setVisible(false);
        bottom.add(error, "wmin 0");
        JPanel row = new JPanel(Mig.of("insets 0, fillx", "[0:0:,grow,fill][]", ""));
        row.setOpaque(false);
        status.setForeground(LookTheme.palette().text2);
        row.add(status, "wmin 0");
        send.addActionListener(e -> send());
        row.add(send, "hmin 36, wmin 130");
        bottom.add(row);
        add(bottom, BorderLayout.SOUTH);
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                if (shown != null && shownW != wide()) render(false);
            }
        });
    }

    void opened() {
        HostTalk.listen(changed);
        noPush.start();
        if (HostTalk.loaded()) changed();
        else say(null, tr("support.chatLoading"));
        HostTalk.load();
        SwingUtilities.invokeLater(reply::requestFocusInWindow);
    }

    void closed() {
        HostTalk.quiet(changed);
        noPush.stop();
    }

    private void changed() {
        if (HostTalk.failed() && !HostTalk.loaded()) {
            say(tr("support.loadFailed"), " ");
            return;
        }
        if (!HostTalk.loaded()) return;
        if (!sending) say(null, " ");
        if (shown != HostTalk.items()) render(true);
        if (HostTalk.unread() > 0 && HostWindow.chatOn()) HostTalk.seen();
    }

    private int wide() {
        return Math.min(SupportDialog.W, Math.max(240, getWidth() - 40));
    }

    private void render(boolean toEnd) {
        List<SupportMessage> all = HostTalk.items();
        boolean same = shown != null && shownW == wide() && last(shown) == last(all) && shown.size() == all.size();
        shown = all;
        if (same) return;
        shownW = wide();
        final JScrollBar bar = scroll.getVerticalScrollBar();
        SupportDialog.fill(talk, all, shownW, this);
        if (toEnd) SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> bar.setValue(Integer.MAX_VALUE)));
    }

    private static long last(List<SupportMessage> l) {
        return l.isEmpty() ? 0 : l.get(l.size() - 1).id;
    }

    private void say(String bad, String now) {
        error.setText(bad == null ? "" : bad);
        if (bad != null) DockUi.fixed(error, Math.max(200, getWidth() - 24));
        error.setVisible(bad != null);
        status.setText(now);
        revalidate();
    }

    private void send() {
        final String text = reply.getText().trim();
        final List<File> files = shots.files();
        if (text.isEmpty() && files.isEmpty()) return;
        final String about = server.get() == null ? "" : server.get();
        busy(true);
        say(null, tr("support.sending"));
        CommunityDock.background(() -> {
            // спершу прочитати всі файли: пошкоджений не має лишити половину надісланою
            java.util.Map<String, byte[]> ready = new java.util.LinkedHashMap<String, byte[]>();
            for (File f : files) {
                byte[] b;
                try {
                    b = ForumCompose.readShot(f, SHOT_MAX);
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    throw new SupportShots.Unreadable(f.getName(), e);
                }
                String type = SupportClient.imageType(b);
                if (type == null) throw new SupportShots.Unreadable(f.getName(), null);
                String name = SupportShots.named(f.getName(), type);
                ready.put(ready.containsKey(name) ? ready.size() + "-" + name : name, b);
            }
            if (!text.isEmpty()) HostApi.post("/api/chat", HostApi.obj().put("text", text).put("server", about));
            SwingUtilities.invokeLater(() -> reply.setText("")); // текст вже там: повтор через файл не надішле його вдруге
            for (java.util.Map.Entry<String, byte[]> f : ready.entrySet()) {
                HostApi.file("/api/chat/file?name=" + URLEncoder.encode(f.getKey(), "UTF-8") + "&server=" + about, f.getValue());
            }
            return true;
        }, ok -> {
            busy(false);
            shots.clear();
            say(null, " ");
            HostTalk.load();
        }, e -> {
            busy(false);
            log.log(Level.WARNING, "Host chat: not sent", e);
            say(e instanceof SupportShots.Unreadable ? e.getMessage() : HostWindow.failText(e), " ");
            HostTalk.load();
        });
    }

    private void busy(boolean b) {
        sending = b;
        send.setEnabled(!b);
        reply.setEditable(!b);
        shots.setEnabled(!b);
    }
}
