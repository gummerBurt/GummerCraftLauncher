/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.formdev.flatlaf.util.UIScale;
import com.gummer.launcher.account.AccountCache;
import com.gummer.launcher.account.FriendHeads;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount.Target;
import com.gummer.launcher.look.LookTheme;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 30.11.2026 (власник: «в повідомленнях нехай аватаркою буде мініатюра голови скіна, а якої - щоб гравець міг сам обрати
 * в "мій аккаунт" ... якщо шумер загрузить ще скін на мейн - як йому обрати скін для аватарки??»): у кабінеті під
 * «Змінити скін» дві плитки з головами скінів StalDayZ і GummerCraft; натиснута зелена, її голову друзі бачать біля ніку.
 *
 * <p>Плитка без свого скіна на тому сервері сіра і не натискається. Поки гравець нічого не обирав, зелена та, що лаунчер
 * бере сам: GummerCraft, якщо там є свій скін, інакше StalDayZ (те саме правило в друзів, {@link FriendHeads}). Вибір
 * іде на сервер друзів (дія {@code avatar}), друзі побачать його з наступним оновленням списку.</p>
 */
@Log
final class AvatarPicker extends JPanel {

    private final Tile dz = new Tile(Target.STALDAYZ, "dz"), gc = new Tile(Target.GUMMERCRAFT, "gc");
    private final JTextArea note = KidUi.text("", 11.5f, true);
    /** Щойно натиснуте, поки сервер не відповів (щоб плитка не стрибала назад зі старим станом). */
    private String pending;

    AvatarPicker() {
        super(new MigLayout("insets 0, wrap 2, gap 6 4, fillx", "[0:0:,grow,fill,sg t][0:0:,grow,fill,sg t]", ""));
        setOpaque(false);
        JLabel title = new JLabel(tr("serverAccount.avatarTitle"));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12.5f));
        title.setForeground(LookTheme.palette().text);
        add(title, "span 2, wmin 0");
        // 30.11.2026 (тікет #186): висота в тих самих одиницях, що і малювання плитки (UIScale), а не в одиницях
        // MigLayout: при масштабі FlatLaf більшому за масштаб MigLayout (Linux, flatlaf.uiScale) підпис обрізався
        String th = "h " + UIScale.scale(74) + "px!";
        add(dz, th);
        add(gc, th);
        add(note, "span 2, wmin 0");
        final Runnable r = () -> SwingUtilities.invokeLater(this::refresh);
        addAncestorListener(new AncestorListener() {
            private boolean on;

            @Override
            public void ancestorAdded(AncestorEvent e) {
                if (on) return;
                on = true;
                AccountCache.addListener(r);
                Friends.addListener(r);
                refresh();
            }

            @Override
            public void ancestorRemoved(AncestorEvent e) {
                if (!on) return;
                on = false;
                AccountCache.removeListener(r);
                Friends.removeListener(r);
            }

            @Override
            public void ancestorMoved(AncestorEvent e) {
            }
        });
        refresh();
    }

    void refresh() {
        dz.load();
        gc.load();
        Friends.State s = Friends.state();
        String stored = pending != null ? pending : s == null ? "" : s.avatar;
        String eff;
        if ("gc".equals(stored) && gc.has != Boolean.FALSE) eff = "gc";
        else if ("dz".equals(stored) && dz.has != Boolean.FALSE) eff = "dz";
        else eff = gc.has == Boolean.TRUE ? "gc" : dz.has == Boolean.TRUE ? "dz" : "";
        dz.selected = "dz".equals(eff);
        gc.selected = "gc".equals(eff);
        if (note.getForeground() != LookTheme.palette().danger) {
            note.setText(tr(eff.isEmpty() && dz.has == Boolean.FALSE && gc.has == Boolean.FALSE ? "serverAccount.avatarNoSkins" : "serverAccount.avatarHint"));
        }
        dz.repaint();
        gc.repaint();
    }

    private void choose(final String v) {
        pending = v;
        note.setForeground(LookTheme.palette().text3);
        refresh();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                Friends.setAvatar(v);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (Exception e) {
                    log.log(Level.INFO, "Avatar not saved", e);
                    note.setText(tr("serverAccount.avatarFail"));
                    note.setForeground(LookTheme.palette().danger);
                }
                pending = null;
                refresh();
            }
        }.execute();
    }

    /** Плитка: голова скіна (без свого скіна сіра голова Стіва), назва сервера, зелена рамка, якщо вибрана. */
    private final class Tile extends JComponent {
        final Target target;
        final String code;
        BufferedImage face;
        /** null: ще не відомо (кеш акаунта не завантажено). */
        Boolean has;
        boolean selected, hover;

        Tile(Target target, String code) {
            this.target = target;
            this.code = code;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!contains(e.getPoint()) || !SwingUtilities.isLeftMouseButton(e)) return;
                    if (has == Boolean.TRUE && !selected) choose(code);
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
        }

        void load() {
            AccountCache.Skin s = AccountCache.skin(target);
            has = s == null ? null : s.has;
            face = s == null ? null : FriendHeads.faceOf(s.image);
            setToolTipText(has == Boolean.FALSE ? tr("serverAccount.avatarNone") : null);
            setCursor(Cursor.getPredefinedCursor(has == Boolean.TRUE && !selected ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), arc = UIScale.scale(12);
            boolean off = has == Boolean.FALSE;
            g.setColor(selected ? KidUi.blend(p.accent, p.surface, .82f) : hover && !off ? KidUi.blend(p.text, p.surface, .93f) : KidUi.blend(p.text, p.surface, .96f));
            g.fillRoundRect(0, 0, w - 1, h - 1, arc, arc);
            if (selected) {
                g.setColor(p.accent);
                g.setStroke(new BasicStroke(UIScale.scale(2f)));
                g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
            }
            int d = UIScale.scale(34);
            int x = (w - d) / 2, y = UIScale.scale(8);
            if (face != null) {
                Shape old = g.getClip();
                g.clip(new RoundRectangle2D.Double(x, y, d, d, d * .3, d * .3));
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(face, x, y, d, d, null);
                if (off) {
                    g.setColor(new Color(p.surface.getRGB() & 0xFFFFFF | 0xA0000000, true));
                    g.fillRect(x, y, d, d);
                }
                g.setClip(old);
            } else {
                g.setColor(KidUi.blend(p.text, p.surface, .85f));
                g.fillRoundRect(x, y, d, d, (int) (d * .3), (int) (d * .3));
            }
            g.setColor(off ? p.text3 : p.text);
            String t = target.title;
            // 30.11.2026 (власник: «ГаммерКрафт текст не вліз»): шрифт менший, поки назва не влізе в плитку
            Font base = UIManager.getFont("Label.font");
            float fs = 11.5f;
            g.setFont(base.deriveFont(Font.BOLD, fs));
            while (fs > 8.5f && g.getFontMetrics().stringWidth(t) > w - UIScale.scale(10)) {
                fs -= 0.5f;
                g.setFont(base.deriveFont(Font.BOLD, fs));
            }
            FontMetrics fm = g.getFontMetrics();
            g.drawString(t, (w - fm.stringWidth(t)) / 2, y + d + UIScale.scale(6) + fm.getAscent());
            g.dispose();
        }
    }
}
