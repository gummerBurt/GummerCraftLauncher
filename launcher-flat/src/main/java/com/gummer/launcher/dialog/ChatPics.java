/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Forum;
import com.gummer.launcher.prefs.LauncherPrefs;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 21.12.2026 (гаммер: «картинки в особисті повідомлення слати дозволь, а також в чаті паті - там це буде особливо
 * актуально»; у загальний чат картинок не буде): картинка в повідомленні і чернетки полів вводу.
 *
 * <p>Картинка вантажиться тим самим forum_att, що й скріншоти в «Обговоренні», а віддає її лише дія chat_file з
 * токеном: сервер перевіряє, що гравець учасник цієї розмови чи паті. Клік відкриває повний розмір у переглядачі
 * скріншотів.</p>
 */
final class ChatPics {

    /** Скільки картинок можна додати до одного надсилання (кожна йде окремим повідомленням). */
    static final int MAX = 4;
    private static final int W = 220, H = 140;

    private ChatPics() {
    }

    private static final Map<String, BufferedImage> THUMBS = Collections.synchronizedMap(new java.util.LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
            return size() > 120;
        }
    });

    /** Вивантажити картинки; номери по порядку. */
    static List<String> upload(List<File> files) throws IOException {
        List<String> out = new ArrayList<String>();
        for (File f : files) out.add(Forum.attach(false, ForumCompose.readShot(f)));
        return out;
    }

    /** Картинка з повідомлення: мініатюра, клік відкриває повний розмір. */
    static JComponent pic(final String aid) {
        return new Pic(aid);
    }

    private static final class Pic extends JComponent {
        private final String aid;
        private BufferedImage img;
        private boolean wait;

        Pic(String aid) {
            this.aid = aid;
            setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(W), com.formdev.flatlaf.util.UIScale.scale(H)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            img = THUMBS.get(aid);
            wait = img == null;
            if (img == null) CommunityDock.background(() -> ImageIO.read(new ByteArrayInputStream(Forum.chatFile(aid, true, 2 * 1024 * 1024))), i -> {
                wait = false;
                if (i == null) return;
                THUMBS.put(aid, i);
                img = i;
                // 23.12.2026: картинка, яку вже видно, не міняє свого місця, інакше вся розмова під нею зсувалась
                if (isShowing() && !hidden()) repaint();
                else fit();
            }, ex -> wait = false);
            else fit();
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || BuildShare.launcher == null) return;
                    e.consume();
                    CommunityDock.background(() -> {
                        File dir = new File(BuildShare.launcher.getTemporaryDir(), "chat-pics");
                        dir.mkdirs();
                        File f = new File(dir, aid + ".jpg");
                        if (!f.isFile()) java.nio.file.Files.write(f.toPath(), Forum.chatFile(aid, false, 8 * 1024 * 1024));
                        return new File[]{f};
                    }, fs -> ScreenshotViewer.show(SwingUtilities.getWindowAncestor(Pic.this), fs, 0, n -> img), CommunityDock::toastError);
                }
            });
        }

        /** Розмова ще за трьома крапками ({@link DotsGate}). */
        private boolean hidden() {
            DotsGate g = (DotsGate) SwingUtilities.getAncestorOfClass(DotsGate.class, this);
            return g != null && g.held();
        }

        /** Пропорції як у картинки: висока не розтягується на всю ширину. */
        private void fit() {
            if (img == null || img.getWidth() <= 0) return;
            int w = com.formdev.flatlaf.util.UIScale.scale(W), h = com.formdev.flatlaf.util.UIScale.scale(H);
            double k = Math.min(w / (double) img.getWidth(), h / (double) img.getHeight());
            setPreferredSize(new Dimension(Math.max(40, (int) (img.getWidth() * k)), Math.max(30, (int) (img.getHeight() * k))));
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            if (wait) Loads.pending(() -> !wait);
            if (img != null) {
                double k = Math.min(w / (double) img.getWidth(), h / (double) img.getHeight());
                w = Math.min(w, Math.max(40, (int) Math.round(img.getWidth() * k)));
                h = Math.min(h, Math.max(30, (int) Math.round(img.getHeight() * k)));
                com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.of(img, w, h, 12, com.gummer.launcher.look.DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, w, h);
            } else {
                g.setColor(DockUi.alpha(Color.WHITE, 20));
                g.fillRoundRect(0, 0, w, h, 12, 12);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ чернетки

    /*
     * 21.12.2026 (гаммер про чернетки як у Telegram: «ок, це норм»): недописане в полі вводу зберігається і після
     * закриття лаунчера. Ключ: розмова (dm.<нік>, party, chat, topic.<номер>).
     */
    private static final String DRAFT = "draft.";

    static String draft(String key) {
        return LauncherPrefs.getString(com.gummer.launcher.account.ServerAccount.own(DRAFT + key.toLowerCase(java.util.Locale.ROOT)), "");
    }

    /** Поле з чернеткою: відновити текст і зберігати кожну зміну. */
    static void keepDraft(final JTextArea a, final String key) {
        if (a.getText().isEmpty()) a.setText(draft(key));
        a.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { draft(key, a.getText()); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { draft(key, a.getText()); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
    }

    static void draft(String key, String text) {
        String k = com.gummer.launcher.account.ServerAccount.own(DRAFT + key.toLowerCase(java.util.Locale.ROOT));
        String t = text == null ? "" : text;
        if (t.trim().isEmpty() && LauncherPrefs.getString(k, "").isEmpty()) return;
        LauncherPrefs.set(k, t.trim().isEmpty() ? "" : t);
    }
}
