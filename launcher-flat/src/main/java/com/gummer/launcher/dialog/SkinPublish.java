/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 27.12.2026 (гаммер: «в Спільноті вкладку Скіни, куди гравці свої скіни зможуть з галереї вигружати»): публікація скіна.
 * Скін береться з «Моїх скінів» або з файла; картинку публікації малює сервер, тож скріншотів тут немає.
 */
final class SkinPublish {

    private static final int W = 400, FIG = 200;

    private final Window owner;
    private final Hub.Item old;
    private final Consumer<String> done;
    private final JDialog d;
    private final SkinFigure figure = new SkinFigure(FIG - 16, 290, 1);
    private final JTextField title = AccountUi.field(Emoji.field(""), tr("community.pub.titleHint"));
    private final JTextArea about = Emoji.area("", 1, 20);
    private final HubFilters.TagPick tags;
    private final JTextField utags;
    private final JTextArea note = KidUi.text(" ", 12.5f, false);
    private final JButton go;
    private int[] px;
    private boolean slim, busy;

    /** {@code px} null: скін ще не обрано, спершу відкриються «Мої скіни». */
    static void open(Window owner, int[] px, boolean slim, Hub.Item old, Consumer<String> done) {
        if (!CommunityDock.needLogin()) return;
        SkinPublish p = new SkinPublish(owner, old, done);
        if (px != null) p.take(px, slim);
        else if (old == null) SwingUtilities.invokeLater(p::pick);
        p.show();
    }

    private SkinPublish(Window owner, final Hub.Item old, Consumer<String> done) {
        this.owner = owner;
        this.old = old;
        this.done = done;
        String name = tr(old != null ? "community.hub.edit" : "community.skin.head");
        d = DockUi.dialog(owner, name, true);
        final int wide = FIG + 20 + W;
        JPanel c = DockUi.column(wide);
        c.add(DockUi.head(FunIcon.Kind.SKIN, name, old != null ? null : tr("community.skin.sub"), wide));

        JPanel left = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8", "[" + FIG + "!,fill]", "[][]push"));
        left.setOpaque(false);
        JPanel stage = LookUi.card("insets 8, fill", "[grow,fill]", "[grow,fill]");
        figure.setToolTipText(tr("skinCatalog.turn"));
        figure.getAccessibleContext().setAccessibleName(tr("skinCatalog.figure"));
        stage.add(figure);
        left.add(stage, "h 306!");
        if (old == null) {
            JButton other = KidUi.iconButton(LookUi.secondary(new JButton(tr("community.skin.pick"))), FunIcon.Kind.SKIN);
            other.addActionListener(e -> pick());
            left.add(other, "h 36!");
        }

        JPanel right = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8", "[" + W + "!,fill]", ""));
        right.setOpaque(false);
        ((AbstractDocument) title.getDocument()).setDocumentFilter(new CommunityDock.Limit(Hub.TITLE));
        ((AbstractDocument) about.getDocument()).setDocumentFilter(new CommunityDock.Limit(Hub.ABOUT));
        about.setLineWrap(true);
        about.setWrapStyleWord(true);
        about.setFont(title.getFont());
        about.setMargin(new Insets(8, 10, 8, 10));
        about.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        about.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        tags = new HubFilters.TagPick(W, Hub.SKIN, old == null ? Collections.<String>emptyList() : old.tags);
        utags = HubFilters.tagField(old == null ? Collections.<String>emptyList() : old.utags, "community.skin.utagHint");
        right.add(label("community.pub.title"));
        right.add(title, "h 36!");
        right.add(label("community.pub.about"));
        right.add(new JScrollPane(about), "h 70!");
        right.add(label("community.pub.tags"));
        right.add(tags);
        right.add(label("community.utag.label"));
        right.add(utags, "h 36!");

        JPanel two = new JPanel(Mig.of("insets 0, gap 20 0", "[" + FIG + "!,fill][" + W + "!,fill]", "[top]"));
        two.setOpaque(false);
        two.add(left);
        two.add(right);
        c.add(two);
        c.add(DockUi.fixed(KidUi.text(tr("community.pub.rules"), 12f, true), wide));
        note.setForeground(LookTheme.palette().danger);
        note.setSize(wide, Short.MAX_VALUE);
        c.add(note, "w " + wide + "!");
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        go = LookUi.primary(new JButton(tr(old != null ? "community.pub.save" : "community.hub.publish")));
        go.addActionListener(e -> go());
        c.add(DockUi.buttons(cancel, go));
        content = c;
        if (old != null) {
            title.setText(old.title);
            about.setText(old.about);
            SkinStage.load(old, png -> take(SkinCatalogWindow.pixels(png), old.slim), ex -> {
            });
        }
    }

    private final JPanel content;

    private static JLabel label(String key) {
        return DockUi.plain(tr(key), 12.5f, true, LookTheme.palette().text2);
    }

    private void show() {
        DockUi.show(d, content, owner);
    }

    private void say(String text) {
        note.setText(text == null || text.isEmpty() ? " " : text);
        DockUi.refit(d);
    }

    private void take(int[] px, boolean slim) {
        if (px == null) return;
        this.px = px;
        this.slim = slim;
        figure.skin(px, slim);
        if (old != null) return;
        say(SkinModel.whole(px) ? null : tr("community.err.skin_empty"));
        title.requestFocusInWindow();
    }

    private void pick() {
        if (d.isDisplayable() && !busy) SkinCatalogWindow.choose(d, BuildShare.launcher.getBaseDir(), this::take);
    }

    private void go() {
        if (busy) return;
        final String t = title.getText().trim(), a = about.getText().trim();
        if (old == null && px == null) {
            say(tr("community.skin.need"));
            return;
        }
        if (old == null && !SkinModel.whole(px)) {
            say(tr("community.err.skin_empty"));
            return;
        }
        if (t.length() < 3) {
            say(tr("community.pub.needTitle"));
            title.requestFocusInWindow();
            return;
        }
        busy = true;
        go.setEnabled(false);
        say(null);
        final String g = tags.value(), ut = HubFilters.tagValue(utags);
        final int[] now = px;
        final boolean thin = slim;
        CommunityDock.background(() -> {
            if (old != null) {
                Hub.edit(old.id, t, a, g, ut);
                return old.id;
            }
            return Hub.publishSkin(t, a, thin, g, ut, SkinPaint.png(now), BuildShare.launcher.getTemporaryDir());
        }, id -> {
            busy = false;
            d.dispose();
            if (old == null) Toasts.done(FunIcon.Kind.SKIN, tr("community.pub.doneTitle"), tr("community.pub.done", t));
            done.accept(id);
        }, ex -> {
            busy = false;
            go.setEnabled(true);
            say(CommunityDock.errorText(ex));
        });
    }
}
