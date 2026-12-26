/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;


import javax.swing.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

/**
 * 20.12.2026 (гаммер: «скрол жахливо глючний і неплавний. Дьорганий просто дико, в 3фпс»): плавна прокрутка колесом для
 * списків спільноти і сторінки гравця, та сама, що в чаті ({@link ChatScroll}). Звичайна прокрутка Swing стрибає на 72 px
 * за клац колеса, а тут список докочується за ~0,2 с, з 21.12.2026 кадрами монітора ({@link Glide}).
 */
final class SmoothWheel {
    private final JScrollBar bar;
    /** 21.12.2026: рух під кадр монітора замість таймера Swing ({@link Glide}). */
    private final Glide glide;

    /** Скільки px за рядок коліщатка (рядків на поділку зазвичай три). */
    private final int line;

    private SmoothWheel(JScrollPane sp, int line, double speed) {
        this.line = line;
        bar = sp.getVerticalScrollBar();
        glide = new Glide(sp, speed);
        sp.setWheelScrollingEnabled(false);
        sp.addMouseWheelListener(this::wheel);
        bar.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                stop(); // гравець тягне смугу: не сперечатись з ним
            }
        });
    }

    static JScrollPane attach(JScrollPane sp) {
        new SmoothWheel(sp, 28, Glide.W);
        return sp;
    }

    /** Довгі сторінки, які гортають: поділка в півтора раза довша і доїжджає майже вдвічі швидше ({@link Glide#QUICK}). */
    static JScrollPane quick(JScrollPane sp) {
        new SmoothWheel(sp, 44, Glide.QUICK);
        return sp;
    }

    private void wheel(MouseWheelEvent e) {
        if (e.isControlDown() || !bar.isVisible()) return;
        e.consume();
        double px = e.getScrollType() == MouseWheelEvent.WHEEL_BLOCK_SCROLL ? e.getPreciseWheelRotation() * (bar.getVisibleAmount() - 32)
                : e.getPreciseWheelRotation() * Math.max(1, e.getScrollAmount()) * line;
        glide.by(px); // різко назад: старе не докочується
    }

    private void stop() {
        glide.stop();
    }
}
