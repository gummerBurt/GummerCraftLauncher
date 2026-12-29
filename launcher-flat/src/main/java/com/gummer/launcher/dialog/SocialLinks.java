/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.formdev.flatlaf.util.UIScale;
import com.gummer.launcher.look.BrandShapes;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.swing.SwingHelper;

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
    private static final Color[] COLORS = {new Color(0x5865F2), new Color(0xFF0033), new Color(0x1B3A5C), new Color(0xE1306C), new Color(0x9146FF), new Color(0x229ED9)};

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

    /**
     * Справжній знак соцмережі. 29.12.2026 (гаммер: «замінити на справжні ... бо зараз там ті буковки, нікому не цікаво
     * і уваги не привертає»): до того був квадрат з літерою.
     */
    static Icon icon(String key, int size) {
        final int i = Math.max(0, index(key));
        final int s = UIScale.scale(size);
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                String k = KEYS[i];
                if ("yt".equals(k)) { // сам знак червоний, трикутник у ньому білий
                    g.setColor(Color.WHITE);
                    g.fill(new java.awt.geom.Rectangle2D.Double(x + s * .3, y + s * .3, s * .45, s * .4));
                    g.setColor(COLORS[i]);
                    g.fill(BrandShapes.youtube(x, y, s));
                    g.dispose();
                    return;
                }
                if ("tg".equals(k)) {
                    g.setColor(COLORS[i]);
                    g.fill(new java.awt.geom.Ellipse2D.Double(x, y, s, s));
                    g.setColor(Color.WHITE);
                    g.fill(BrandShapes.telegram(x + s * .2, y + s * .22, s * .56));
                    g.dispose();
                    return;
                }
                if ("ig".equals(k)) g.setPaint(new LinearGradientPaint(x, y + s, x + s, y, new float[]{0, .3f, .6f, 1},
                        new Color[]{new Color(0xFEDA75), new Color(0xFA7E1E), new Color(0xD62976), new Color(0x7638C9)}));
                else g.setColor(COLORS[i]);
                g.fill(new RoundRectangle2D.Double(x, y, s, s, s * .44, s * .44));
                g.setColor(Color.WHITE);
                double in = s * ("st".equals(k) ? .15 : .19), d = s - 2 * in;
                g.fill("st".equals(k) ? BrandShapes.steam(x + in, y + in, d) : "tw".equals(k) ? BrandShapes.twitch(x + in, y + in, d)
                        : "ig".equals(k) ? BrandShapes.instagram(x + in, y + in, d) : BrandShapes.discord(x + in, y + in, d));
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
        JPanel p = new JPanel(Mig.of("insets 0, gap 6 6, wrap 2, fillx", "[0:0:,grow,fill][0:0:,grow,fill]", ""));
        p.setOpaque(false);
        for (String k : KEYS) {
            final String v = soc.get(k);
            if (v == null || v.isEmpty()) continue;
            final String key = k;
            JButton b = LookUi.secondary(new JButton(shown(k, v), icon(k, 22)));
            b.setIconTextGap(8);
            // 29.12.2026 (гаммер: «всі іконки одна під одною, телеграм їде вправо»): вміст стояв посередині кнопки, і місце
            // іконки залежало від довжини ніка
            b.setHorizontalAlignment(SwingConstants.LEFT);
            b.setMargin(new Insets(2, 12, 2, 10));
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
            super(Mig.of("insets 0, wrap 2, fillx, gap 8 5", "[0:0:,grow,fill,sg s][0:0:,grow,fill,sg s]", ""));
            setOpaque(false);
            for (String k : KEYS) {
                JLabel l = new JLabel(name(k), icon(k, 18), SwingConstants.LEFT);
                l.setIconTextGap(6);
                l.setFont(l.getFont().deriveFont(12f));
                l.setForeground(LookTheme.palette().text2);
                label.put(k, l);
                JTextField f = AccountUi.field(new JTextField(), tr("profile.soc.hint." + k));
                ((javax.swing.text.AbstractDocument) f.getDocument()).setDocumentFilter(new CommunityDock.Limit(120));
                field.put(k, f);
                JPanel cell = new JPanel(Mig.of("insets 0, wrap 1, fillx, gap 0 3", "[0:0:,grow,fill]", ""));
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
