/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.RunningGame;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 22.12.2026: один годинник на всі рухомі прикраси (рамки, фони сторінок). Хто малює щось рухоме, під час малювання просить
 * наступний кадр ({@link #ask}); не намальоване (закрите, прокручене геть, у згорнутому вікні) нічого не просить і
 * процесора не бере. Поки йде гра, усе завмирає.
 */
final class Alive {

    /** Крок кадру: піксельним малюнкам більше не треба. */
    private static final int STEP = 90, REST = 1000;
    private static final Map<Component, List<Rectangle>> ASKED = new WeakHashMap<Component, List<Rectangle>>();
    private static final Timer TIMER = new Timer(STEP, e -> tick());
    private static long clock, last;

    private Alive() {
    }

    /** Час анімації, мс. Стоїть, коли показувати нікому. */
    static long now() {
        return clock;
    }

    /** Під час малювання: цей шматок {@code c} за крок перемалювати. Лише з потоку інтерфейсу. */
    static void ask(Component c, int x, int y, int w, int h) {
        if (c == null || w <= 0 || h <= 0 || !SwingUtilities.isEventDispatchThread() || !c.isShowing()) return;
        List<Rectangle> l = ASKED.get(c);
        if (l == null) ASKED.put(c, l = new ArrayList<Rectangle>(2));
        Rectangle r = new Rectangle(x, y, w, h);
        if (!l.contains(r)) l.add(r);
        if (TIMER.isRunning()) return;
        last = System.nanoTime();
        TIMER.start();
    }

    private static void tick() {
        long t = System.nanoTime();
        boolean game = !RunningGame.list().isEmpty();
        // після паузи рух іде далі, а не стрибає
        if (!game) clock += Math.min(2 * STEP, (t - last) / 1000000);
        last = t;
        TIMER.setDelay(game ? REST : STEP);
        if (game) return;
        Map<Component, List<Rectangle>> now = new java.util.IdentityHashMap<Component, List<Rectangle>>();
        for (Iterator<Map.Entry<Component, List<Rectangle>>> i = ASKED.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Component, List<Rectangle>> e = i.next();
            Component c = e.getKey();
            if (c == null || !c.isShowing()) {
                i.remove();
                continue;
            }
            if (com.gummer.launcher.look.Scrolling.elsewhere(c)) continue; // гортають інше вікно: крок почекає
            if (Glide.paints(c)) continue; // список саме їде і малює це кожним своїм кадром
            Window w = SwingUtilities.getWindowAncestor(c);
            if (w instanceof Frame && (((Frame) w).getExtendedState() & Frame.ICONIFIED) != 0) continue; // розгорнуть: далі з того ж місця
            now.put(c, e.getValue());
            i.remove();
        }
        com.gummer.launcher.look.OnePaint all = new com.gummer.launcher.look.OnePaint();
        for (Map.Entry<Component, List<Rectangle>> e : now.entrySet()) {
            Component c = e.getKey();
            // 24.12.2026: усі рухомі рамки, банери і сцени одного вікна за один показ, а не кожна окремо
            if (c instanceof JComponent && ready((JComponent) c)) for (Rectangle r : e.getValue()) all.add((JComponent) c, r);
            else for (Rectangle r : e.getValue()) c.repaint(r.x, r.y, r.width, r.height);
        }
        all.paint();
        if (ASKED.isEmpty() && now.isEmpty()) TIMER.stop();
    }

    /** Розкладено, і гравець це зараз бачить: можна малювати одразу. */
    private static boolean ready(JComponent c) {
        JRootPane root = SwingUtilities.getRootPane(c);
        if (root == null) return false;
        // 29.12.2026 (гаммер: «постійне промальовування всієї сторінки через одну анімацію прикраси»): після побудови вікна
        // розкладка бувала позначена незавершеною назавжди, і кожен крок анімації йшов через repaint: Swing зливав смуги
        // обабіч сторінки в один прямокутник, тобто малював усю сторінку. Тепер розкладку спершу завершено
        if (!root.isValid()) root.validate();
        return root.isValid();
    }
}
