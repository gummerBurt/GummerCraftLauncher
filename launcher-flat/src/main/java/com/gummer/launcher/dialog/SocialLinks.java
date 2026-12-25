/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.formdev.flatlaf.util.UIScale;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.swing.SwingHelper;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «Я хочу щоб гравці в профіль могли додавати свої соцмережі ... давай дс, ютуб, стім, інст та твіч»).
 * На сервері лежить лише нік чи номер профілю, а посилання будує лаунчер з шаблону, тож кнопка веде лише на сам сайт
 * соцмережі. Discord посилання на профіль не має: кнопка копіює нік.
 */
final class SocialLinks {

    /** Ключі, як на сервері (prof_set, prof). */
    static final String[] KEYS = {"ds", "yt", "st", "ig", "tw", "tg"};
    private static final String[] NAMES = {"Discord", "YouTube", "Steam", "Instagram", "Twitch", "Telegram"};
    private static final Color[] COLORS = {new Color(0x5865F2), new Color(0xFF0033), new Color(0x2A75BB), new Color(0xE1306C), new Color(0x9146FF), new Color(0x229ED9)};
    private static final String[] MARKS = {"D", "▶", "S", "IG", "T", ""};

    private SocialLinks() {
    }

    static String name(String key) {
        int i = index(key);
        return i < 0 ? key : NAMES[i];
    }

    private static int index(String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return i;
        return -1;
    }

    /** Посилання з шаблону; null для Discord (там лише нік). */
    static String url(String key, String v) {
        if (v == null || v.isEmpty()) return null;
        switch (key) {
            case "yt": return "https://www.youtube.com/" + v;
            case "st": return "https://steamcommunity.com/" + v + "/";
            case "ig": return "https://www.instagram.com/" + v + "/";
            case "tw": return "https://www.twitch.tv/" + v;
            case "tg": return "https://t.me/" + v;
            default: return null;
        }
    }

    /** Що написати на кнопці: нік без службових частин (id/, profiles/, channel/). */
    static String shown(String key, String v) {
        if ("st".equals(key)) return v.startsWith("id/") ? v.substring(3) : "Steam";
        if ("yt".equals(key) && v.startsWith("channel/")) return "YouTube";
        if ("ig".equals(key) || "tg".equals(key)) return "@" + v;
        return v;
    }

    /** Значок соцмережі: кольоровий квадрат з її літерою. */
    static Icon icon(String key, int size) {
        final int i = Math.max(0, index(key));
        final int s = UIScale.scale(size);
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(COLORS[i]);
                g.fill(new RoundRectangle2D.Float(x, y, s, s, s * 0.42f, s * 0.42f));
                g.setColor(Color.WHITE);
                String m = MARKS[i];
                if (m.isEmpty()) { // Telegram: паперовий літачок
                    java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
                    double[][] pts = {{.16, .50}, {.84, .20}, {.72, .80}, {.50, .64}, {.38, .78}, {.37, .59}};
                    for (int n = 0; n < pts.length; n++) {
                        if (n == 0) p.moveTo(x + s * pts[n][0], y + s * pts[n][1]);
                        else p.lineTo(x + s * pts[n][0], y + s * pts[n][1]);
                    }
                    p.closePath();
                    g.fill(p);
                    g.setColor(COLORS[i]);
                    g.setStroke(new BasicStroke(Math.max(1f, s * .06f)));
                    g.draw(new java.awt.geom.Line2D.Double(x + s * .39, y + s * .59, x + s * .70, y + s * .33));
                    g.dispose();
                    return;
                }
                g.setFont(Fonts.derive(c.getFont(), Font.BOLD, s * (m.length() > 1 ? 0.42f : 0.56f)));
                FontMetrics fm = g.getFontMetrics();
                g.drawString(m, x + (s - fm.stringWidth(m)) / 2f, y + (s - fm.getHeight()) / 2f + fm.getAscent());
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return s;
            }

            @Override
            public int getIconHeight() {
                return s;
            }
        };
    }

    /** Кнопки соцмереж гравця в рядок (з переносом); порожньо: null. */
    static JComponent row(Map<String, String> soc) {
        if (soc == null || soc.isEmpty()) return null;
        JPanel p = new JPanel(new MigLayout("insets 0, gap 6 6, wrap 2, fillx", "[0:0:,grow,fill][0:0:,grow,fill]", ""));
        p.setOpaque(false);
        for (String k : KEYS) {
            final String v = soc.get(k);
            if (v == null || v.isEmpty()) continue;
            final String key = k;
            JButton b = LookUi.secondary(new JButton(shown(k, v), icon(k, 18)));
            b.setIconTextGap(8);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            final String url = url(k, v);
            b.setToolTipText(url == null ? tr("profile.soc.copyTip", name(k)) : name(k) + ": " + url);
            b.addActionListener(e -> {
                if (url != null) {
                    SwingHelper.openURL(url, b);
                } else {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(v), null);
                    Toasts.done(FunIcon.Kind.COPY, tr("profile.soc.copied", name(key)), v);
                }
            });
            p.add(b, "h 34!, wmin 0");
        }
        return p;
    }

    /** 22.12.2026: поля соцмереж з підписами, спільні для «Мого профілю» і правки прямо на сторінці. */
    static final class Fields extends JPanel {
        private final java.util.Map<String, JTextField> field = new java.util.LinkedHashMap<String, JTextField>();
        private final java.util.Map<String, JLabel> label = new java.util.LinkedHashMap<String, JLabel>();

        Fields() {
            super(new MigLayout("insets 0, wrap 2, fillx, gap 8 5", "[0:0:,grow,fill,sg s][0:0:,grow,fill,sg s]", ""));
            setOpaque(false);
            for (String k : KEYS) {
                JLabel l = new JLabel(name(k), icon(k, 16), SwingConstants.LEFT);
                l.setIconTextGap(6);
                l.setFont(l.getFont().deriveFont(12f));
                l.setForeground(LookTheme.palette().text2);
                label.put(k, l);
                JTextField f = AccountUi.field(new JTextField(), tr("profile.soc.hint." + k));
                ((javax.swing.text.AbstractDocument) f.getDocument()).setDocumentFilter(new CommunityDock.Limit(120));
                field.put(k, f);
                JPanel cell = new JPanel(new MigLayout("insets 0, wrap 1, fillx, gap 0 3", "[0:0:,grow,fill]", ""));
                cell.setOpaque(false);
                cell.add(l);
                cell.add(f, "h 34!, wmin 0");
                add(cell, "wmin 0, gaptop 4");
            }
        }

        void fill(Map<String, String> soc) {
            for (java.util.Map.Entry<String, JTextField> x : field.entrySet()) x.getValue().setText(soc.containsKey(x.getKey()) ? typed(x.getKey(), soc.get(x.getKey())) : "");
        }

        /** 23.12.2026: те, що сервер прийме знову: «id/нік» зі Steam він відхиляв, і профіль більше не зберігався. */
        private static String typed(String key, String v) {
            if ("st".equals(key)) return v.startsWith("id/") ? v.substring(3) : v.startsWith("profiles/") ? v.substring(9) : v;
            return "yt".equals(key) && v.startsWith("channel/") ? "youtube.com/" + v : v;
        }

        void allow(boolean on) {
            for (JTextField f : field.values()) f.setEnabled(on);
        }

        Map<String, String> values() {
            Map<String, String> out = new java.util.LinkedHashMap<String, String>();
            for (java.util.Map.Entry<String, JTextField> x : field.entrySet()) {
                String v = x.getValue().getText().trim();
                if (!v.isEmpty()) out.put(x.getKey(), v);
                label.get(x.getKey()).setForeground(LookTheme.palette().text2);
            }
            return out;
        }

        /** Текст помилки; соцмережа, яку сервер не прийняв, стає червоною. */
        String error(Throwable ex) {
            com.gummer.launcher.account.ServerAccount.AccountException a = ex instanceof com.gummer.launcher.account.ServerAccount.AccountException
                    ? (com.gummer.launcher.account.ServerAccount.AccountException) ex : null;
            String bad = a != null && "soc_bad".equals(a.code) && a.body != null ? a.body.path("field").asText("") : "";
            if (!label.containsKey(bad)) return CommunityDock.errorText(ex);
            label.get(bad).setForeground(LookTheme.palette().danger);
            field.get(bad).requestFocusInWindow();
            return tr("profile.soc.bad", name(bad));
        }
    }

    /** Кому видно мої соцмережі, одним реченням. */
    static String who(String mode) {
        return tr("profile.soc.see." + (java.util.Arrays.asList("auto", "all", "friends", "off").contains(mode) ? mode : "auto"));
    }

    /** Колір підпису поля з помилкою в ньому. */
    static Color danger() {
        return LookTheme.palette().danger;
    }
}
