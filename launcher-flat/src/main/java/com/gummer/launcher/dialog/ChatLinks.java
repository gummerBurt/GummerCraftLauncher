/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.IDN;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «можна дозволити лінки в чатах та паті, АЛЕ після клацання на лінк лаунчер напише "це зовнішнє
 * посилання, лаунчер до нього немає нічого спільного, відкривай на свій страх і ризик". Зелена кнопка - "Не відкривати",
 * червона "Відкрити"»; схвалено: справжня адреса великим, IDN як xn--, Enter і Esc не відкривають, без «не питати більше»,
 * наші сайти без питання, запрошення discord.gg теж з попередженням).
 */
final class ChatLinks {

    /** Сайти GummerCraft і ті, звідки лаунчер і так качає моди: відкриваються без питання (як LS_LINK_OK на сервері). */
    static final String[] OK = {"gummercraft.fun", "gummer.cc", "staldayz.com", "modrinth.com", "curseforge.com", "e4mc.link"};

    private static final String TLD = "com|net|org|gg|tv|io|ua|fun|cc|link|me|dev|app|xyz|co|eu|de|pl|cz|uk|info|ru|nz|be|to|ly|site|online|store|pro|top|club";
    /** http(s)://..., www.... і «щось.com/...» з поширеним доменом верхнього рівня. */
    static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://[^\\s<>\"]+|www\\.[^\\s<>\"]+|(?:[\\p{L}0-9-]+\\.)+(?:" + TLD + ")(?![\\p{L}0-9-])(?:[/?#][^\\s<>\"]*)?)");

    private ChatLinks() {
    }

    static boolean has(String text) {
        return text != null && (URL.matcher(text).find() || !places(text).isEmpty());
    }

    /** 29.12.2026 (гаммер: «4 топ»): {@code #нова-збірка} веде в це місце лаунчера ({@link Places}). Незнайомі слова з решіткою це просто текст. */
    private static final Pattern PLACE = Pattern.compile("(?<![\\p{L}\\p{N}_#&/])#([\\p{L}][\\p{L}\\p{N}-]*)");

    private static List<Hit> places(String text) {
        List<Hit> l = new ArrayList<Hit>();
        if (text.indexOf('#') < 0) return l;
        Matcher m = PLACE.matcher(text);
        while (m.find()) if (Places.known(m.group(1))) l.add(new Hit(m.start(), m.end(), m.group()));
        return l;
    }

    /** Знайдене посилання в тексті: [початок, кінець) і саме посилання (без розділових знаків у кінці). */
    static final class Hit {
        final int from, to;
        final String url;

        Hit(int from, int to, String url) {
            this.from = from;
            this.to = to;
            this.url = url;
        }
    }

    static List<Hit> find(String text) {
        List<Hit> l = new ArrayList<Hit>();
        Matcher m = URL.matcher(text);
        while (m.find()) {
            int end = m.end();
            while (end > m.start() && ".,;:!?)»\"'".indexOf(text.charAt(end - 1)) >= 0) end--;
            if (end > m.start()) l.add(new Hit(m.start(), end, text.substring(m.start(), end)));
        }
        for (Hit p : places(text)) {
            boolean inside = false; // частина адреси сайту
            for (Hit h : l) inside |= p.from >= h.from && p.from < h.to;
            if (!inside) l.add(p);
        }
        return l;
    }

    private static final String TRUST = "gc.trustLinks";

    /** Посилання від підтримки відкриваються одразу: попередження про чужий сайт відлякувало б від її ж поради. */
    static void trust(JComponent text) {
        text.putClientProperty(TRUST, Boolean.TRUE);
    }

    /** Підкреслює посилання в полі повідомлення; клік відкриває через {@link #open}. */
    static void decorate(final JTextPane p) {
        final StyledDocument doc = p.getStyledDocument();
        final String text;
        try {
            text = doc.getText(0, doc.getLength());
        } catch (BadLocationException e) {
            return;
        }
        final List<Hit> hits = find(text);
        if (hits.isEmpty()) return;
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setUnderline(a, true);
        // 23.12.2026: у своїй зеленій бульбашці текст білий, і зелене посилання на ній майже не читалось
        StyleConstants.setForeground(a, Color.WHITE.equals(p.getForeground()) ? Color.WHITE : LookTheme.palette().accentText);
        for (Hit h : hits) doc.setCharacterAttributes(h.from, h.to - h.from, a, false);
        MouseAdapter ma = new MouseAdapter() {
            private Hit at(MouseEvent e) {
                int pos = p.viewToModel(e.getPoint());
                if (pos < 0) return null;
                try { // клік справа від кінця рядка теж дає останню позицію: перевіряємо, що миша над самими літерами
                    Rectangle r = p.modelToView(Math.min(pos, doc.getLength()));
                    if (r != null && Math.abs(e.getY() - (r.y + r.height / 2)) > r.height) return null;
                } catch (BadLocationException ignored) {
                    return null;
                }
                for (Hit h : hits) if (pos >= h.from && pos < h.to) return h;
                return null;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                p.setCursor(at(e) != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1) return;
                if (p.getSelectionStart() != p.getSelectionEnd()) return; // виділяв текст, а не клацав
                Hit h = at(e);
                if (h == null) return;
                if (h.url.startsWith("#")) {
                    Places.go(h.url.substring(1));
                    return;
                }
                if (p.getClientProperty(TRUST) != null) SwingHelper.openURL(withScheme(h.url), p);
                else open(h.url, p);
            }
        };
        p.addMouseListener(ma);
        p.addMouseMotionListener(ma);
    }

    /** Справжній сайт посилання (IDN як xn--, нижній регістр), або null, якщо це не http(s). */
    static String host(String url) {
        try {
            URI u = new URI(withScheme(url).replace(" ", "%20"));
            String s = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (!s.equals("http") && !s.equals("https")) return null;
            String h = u.getHost();
            if (h == null) { // кирилиця в адресі: URI не дає host, беремо руками
                String rest = withScheme(url).substring(s.length() + 3);
                int cut = rest.length();
                for (char c : "/?#:".toCharArray()) {
                    int i = rest.indexOf(c);
                    if (i >= 0 && i < cut) cut = i;
                }
                h = rest.substring(0, cut);
                int at = h.lastIndexOf('@');
                if (at >= 0) h = h.substring(at + 1);
            }
            if (h.isEmpty()) return null;
            return IDN.toASCII(h, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    private static String withScheme(String url) {
        return url.matches("(?i)^[a-z][a-z0-9+.-]*://.*") ? url : "https://" + url;
    }

    static boolean ours(String host) {
        for (String d : OK) if (host.equals(d) || host.endsWith("." + d)) return true;
        return false;
    }

    /** Наш сайт: одразу; чужий: спершу попередження, за замовчуванням «Не відкривати». */
    static void open(String url, Component parent) {
        String host = host(url);
        if (host == null) return;
        String full = withScheme(url);
        if (ours(host)) {
            SwingHelper.openURL(full, parent);
            return;
        }
        if (ask(parent, host, full)) SwingHelper.openURL(full, parent);
    }

    private static boolean ask(Component parent, String host, String full) {
        Window owner = parent instanceof Window ? (Window) parent : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        final JDialog d = DockUi.dialog(owner, tr("community.link.title"), true);
        final int w = 380;
        LookTheme.Palette pal = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.SHIELD, tr("community.link.title"), null, w));
        c.add(DockUi.fixed(KidUi.text(tr("community.link.text"), 13.5f, false), w));
        JPanel box = LookUi.card("insets 10 12 10 12, wrap 1, fillx, gap 0 4", "[0:0:,grow,fill]", "");
        box.add(DockUi.plain(tr("community.link.site"), 12f, false, pal.text3));
        JTextArea big = KidUi.text(host, 18f, false);
        big.setFont(Fonts.derive(big.getFont(), Font.BOLD));
        big.setForeground(pal.text);
        box.add(DockUi.fixed(big, w - 24), "wmin 0");
        String shown = full.length() > 200 ? full.substring(0, 200) + "…" : full;
        JTextArea all = DockUi.fixed(KidUi.text(shown, 12f, false), w - 24);
        all.setForeground(pal.text3);
        box.add(all, "wmin 0");
        c.add(box);
        final boolean[] go = {false};
        JButton no = LookUi.primary(new JButton(tr("community.link.no")));
        no.addActionListener(e -> d.dispose());
        JButton yes = LookUi.dangerSolid(new JButton(tr("community.link.yes")));
        yes.addActionListener(e -> {
            go[0] = true;
            d.dispose();
        });
        c.add(DockUi.buttons(yes, no));
        d.getRootPane().setDefaultButton(no); // Enter не відкриває
        SwingUtilities.invokeLater(no::requestFocusInWindow);
        DockUi.show(d, c, owner);
        return go[0];
    }
}
