package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import java.awt.*;

/**
 * 26.12.2026 (гаммер: «прям поки він писатиме, воно паралельно писатиметься»): адреса сервера, яка складається на очах.
 * Доки гравець її не чіпав, вона повторює назву сервера.
 */
final class HostAddress {
    /** Кольори вікна, в якому стоїть поле. */
    static final class Look {
        final Color text, soft, good, bad;

        Look(Color text, Color soft, Color good, Color bad) {
            this.text = text;
            this.soft = soft;
            this.good = good;
            this.bad = bad;
        }
    }

    final JTextField field = new JTextField();
    /** «Твій IP буде», сама адреса і чи вона вільна. */
    final JPanel live = new JPanel(Mig.of("insets 0, gap 0 2, fillx", "[grow,fill]", "[][24!][22!]"));
    private final JLabel label, tail, said;
    private final JButton other = new JButton();
    private final Look look;
    private final JsonNode letters;
    private final String server, was;
    private final Timer ask;
    private String name = "";
    private boolean own, filling, taken;
    private int turn;

    /** @param now адреса сервера, який вже є, або null для нового; {@code server} його номер або порожньо */
    HostAddress(JsonNode letters, String tail, String now, String server, Look look) {
        this.letters = letters;
        this.server = server;
        this.look = look;
        was = now == null ? "" : now;
        own = now != null;
        field.setText(now == null ? "" : now);
        ((AbstractDocument) field.getDocument()).setDocumentFilter(new CommunityDock.Limit(32));
        field.getAccessibleContext().setAccessibleName(tr("label"));

        JLabel will = line(12.5f, false, look.soft);
        will.setText(tr(now == null ? "will" : "now"));
        label = line(16f, true, look.good);
        this.tail = line(16f, true, look.soft);
        this.tail.setText(tail);
        said = line(12.5f, false, look.soft);
        CommunityDock.flat(other);
        other.setFont(HostSkin.font(12.5f, true));
        other.setForeground(look.text);
        other.setMargin(new Insets(0, 0, 0, 0));
        other.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        other.setVisible(false);
        other.addActionListener(e -> field.setText(other.getName()));

        live.setOpaque(false);
        live.add(will, "wrap");
        JPanel a = new JPanel(Mig.of("insets 0, gap 0", "[][grow,fill]", ""));
        a.setOpaque(false);
        a.add(label);
        a.add(this.tail, "wmin 0");
        live.add(a, "wmin 0, wrap");
        JPanel s = new JPanel(Mig.of("insets 0, gap 10 0", "[][]", ""));
        s.setOpaque(false);
        s.add(said);
        s.add(other);
        live.add(s, "wmin 0");

        // питаємо, коли гравець на мить спинився, а не на кожну літеру
        ask = new Timer(350, e -> ask());
        ask.setRepeats(false);
        onType(field, () -> {
            if (filling) return;
            own = !ServerMaker.latin(field.getText(), letters).isEmpty();
            show();
        });
        // стер свою і пішов далі: адреса знову повторює назву
        field.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                if (!own) show();
            }
        });
        show();
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr("myServer.addr." + key) : SharedLocale.tr("myServer.addr." + key, args);
    }

    private static JLabel line(float size, boolean bold, Color c) {
        JLabel l = new JLabel();
        l.putClientProperty("html.disable", Boolean.TRUE);
        l.setFont(HostSkin.font(size, bold));
        l.setForeground(c);
        return l;
    }

    private static void onType(JTextField f, Runnable r) {
        f.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
    }

    /** Поле з назвою сервера: з неї складається адреса, доки гравець не ввів свою. */
    void follow(JTextField title) {
        Runnable r = () -> {
            name = title.getText();
            if (!own) show();
        };
        onType(title, r);
        r.run();
    }

    private String now() {
        return ServerMaker.latin(own ? field.getText() : name, letters);
    }

    /** Довга адреса дрібніша, щоб порт наприкінці не обрізало. */
    private void write(String s) {
        Font f = HostSkin.font(s.length() > 16 ? 13.5f : 16f, true);
        label.setFont(f);
        tail.setFont(f);
        label.setText(s);
    }

    private void say(String text, Color c) {
        said.setText(text);
        said.setForeground(c);
    }

    private void show() {
        turn++;
        ask.stop();
        taken = false;
        String s = now();
        write(s.isEmpty() ? tr("empty") : s);
        label.setForeground(s.isEmpty() ? look.soft : look.good);
        other.setVisible(false);
        if (!own) fill(s);
        if (s.length() < 3) {
            boolean few = own && !s.isEmpty();
            say(tr(few ? "short" : "hint"), few ? look.bad : look.soft);
        } else if (s.equals(was)) {
            say(tr("hint"), look.soft);
        } else {
            say(tr("look"), look.soft);
            ask.start();
        }
    }

    /** Поле повторює назву. З того самого поля текст міняти під час його ж події не можна, тому наступним кроком. */
    private void fill(String s) {
        SwingUtilities.invokeLater(() -> {
            if (own || s.equals(field.getText())) return;
            // гравець стер свою адресу: доки він у полі, готову назву туди не підставляємо
            if (field.isFocusOwner()) return;
            filling = true;
            field.setText(s);
            filling = false;
        });
    }

    private void ask() {
        if (!live.isDisplayable()) return;
        final int mine = turn;
        final String s = now();
        CommunityDock.background(() -> ServerMaker.address(s, server), r -> {
            if (mine != turn || !live.isDisplayable()) return;
            String free = r.path("other").asText();
            if (r.path("ok").asBoolean()) {
                say(tr("free"), look.good);
            } else if (free.isEmpty()) {
                say(tr("short"), look.bad);
            } else if (!own) {
                // свою адресу гравець ще не вводив, тому одразу показуємо вільну
                write(free);
                fill(free);
                say(tr("free"), look.good);
            } else {
                taken = true;
                say(tr("taken"), look.bad);
                other.setName(free);
                other.setText(tr("other", free));
                other.setVisible(true);
            }
        }, e -> {
            if (mine == turn) say(tr("hint"), look.soft);
        });
    }

    /** Що заважає взяти цю адресу, або null. */
    String wrong() {
        return !own ? null : now().length() < 3 ? tr("short") : taken ? tr("taken") : null;
    }

    /** Адреса для сервісу. Порожньо: гравець її не вводив, сервіс складе з назви. */
    String sent() {
        return own ? now() : "";
    }
}
