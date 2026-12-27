/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 27.12.2026: скін публікації на її сторінці: дві фігурки, спереду і ззаду, обидві можна крутити мишею. */
final class SkinStage extends JPanel implements DockFlow.Tall {

    private static final int H = 280;
    /** Скіни публікацій не міняються, тож показаний раз не вантажиться знову. Потік Swing. */
    private static final Map<String, byte[]> HAVE = new LinkedHashMap<String, byte[]>(32, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) {
            return size() > 100;
        }
    };

    private final SkinFigure front = new SkinFigure(150, H - 24, 1), back = new SkinFigure(150, H - 24, 1);

    SkinStage(final Hub.Item i) {
        super(new BorderLayout());
        setOpaque(false);
        back.view.yaw = Math.PI + front.view.yaw;
        JPanel card = LookUi.card("insets 12, fill, gap 12 0, al center", "push[150!][150!]push", "[grow,fill]");
        for (SkinFigure f : new SkinFigure[]{front, back}) {
            f.setToolTipText(tr("skinCatalog.turn"));
            f.getAccessibleContext().setAccessibleName(i.title);
            card.add(f);
        }
        add(card);
        load(i, png -> show(SkinCatalogWindow.pixels(png), i.slim), ex -> {
        });
    }

    void show(int[] px, boolean slim) {
        front.skin(px, slim);
        back.skin(px, slim);
    }

    /** PNG публікації: з пам'яті або з сервера, без «вдягнув» у лічильнику. */
    static void load(final Hub.Item i, final Consumer<byte[]> ok, Consumer<Throwable> err) {
        byte[] b = HAVE.get(i.id);
        if (b != null) {
            ok.accept(b);
            return;
        }
        CommunityDock.background(() -> Hub.skin(i.id), png -> {
            HAVE.put(i.id, png);
            ok.accept(png);
        }, err);
    }

    @Override
    public int heightFor(int w) {
        return H;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(super.getPreferredSize().width, H);
    }
}
