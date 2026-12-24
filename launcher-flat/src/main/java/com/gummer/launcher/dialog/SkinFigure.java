/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.DevicePixels;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/** 24.12.2026: фігурка зі скіном, яку крутять мишею чи стрілками. Малювалка дописує до неї пензель. */
class SkinFigure extends JComponent {

    final SkinModel.View view = new SkinModel.View();
    final SkinModel.Look look = new SkinModel.Look();
    private int[] px;
    private BufferedImage img;
    private boolean dirty = true;
    /** Точок екрана на піксель Swing під час останнього малювання. */
    private double dots = 1;
    /** Збільшення колесом і зсув середини фігурки (пікселі Swing). */
    private double zoom = 1, ox, oy;
    private final double maxZoom;
    private Point last;
    private Timer turn;

    SkinFigure(int w, int h, double maxZoom) {
        this.maxZoom = maxZoom;
        setPreferredSize(new Dimension(w, h));
        setFocusable(true);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                stop();
                last = down(e) ? null : e.getPoint();
                if (last != null) setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (last == null) {
                    drag(e);
                    return;
                }
                turn(view.yaw + (e.getX() - last.x) * .012, view.pitch + (e.getY() - last.y) * .012);
                last = e.getPoint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (last == null) up(e);
                last = null;
                over(e);
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                over(e);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (last == null) over(null);
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                zoom(Math.pow(1.15, -e.getPreciseWheelRotation()), e.getX(), e.getY());
                over(e);
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        if (maxZoom > 1) addMouseWheelListener(m);
        key(KeyEvent.VK_LEFT, -.2, 0);
        key(KeyEvent.VK_RIGHT, .2, 0);
        key(KeyEvent.VK_UP, 0, .15);
        key(KeyEvent.VK_DOWN, 0, -.15);
    }

    private void key(int code, final double yaw, final double pitch) {
        registerKeyboardAction(e -> turn(view.yaw + yaw, view.pitch + pitch), KeyStroke.getKeyStroke(code, 0), WHEN_FOCUSED);
    }

    // ---- пензель (у каталозі нічого цього немає)

    /** Кнопку натиснуто; true: це пензель, а не обертання. */
    boolean down(MouseEvent e) {
        return false;
    }

    void drag(MouseEvent e) {
    }

    void up(MouseEvent e) {
    }

    /** Миша над фігуркою; null: пішла. */
    void over(MouseEvent e) {
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    // ---- вигляд

    void skin(int[] px, boolean slim) {
        this.px = px;
        look.slim = slim;
        changed();
    }

    void changed() {
        dirty = true;
        repaint();
    }

    private void turn(double yaw, double pitch) {
        view.yaw = yaw;
        view.pitch = Math.max(-1.45, Math.min(1.45, pitch));
        changed();
    }

    private void stop() {
        if (turn != null) turn.stop();
        turn = null;
    }

    /** Плавно повернутись, найкоротшим шляхом. */
    void face(final double yaw, final double pitch) {
        stop();
        final double y0 = view.yaw, p0 = view.pitch, dy = Math.IEEEremainder(yaw - y0, 2 * Math.PI);
        if (com.gummer.launcher.look.LookTheme.LITE || !isShowing()) {
            turn(yaw, pitch);
            return;
        }
        final long t0 = System.nanoTime();
        turn = new Timer(15, e -> {
            double k = Math.min(1, (System.nanoTime() - t0) / 220e6), s = k * k * (3 - 2 * k);
            turn(y0 + dy * s, p0 + (pitch - p0) * s);
            if (k >= 1) stop();
        });
        turn.start();
    }

    private void zoom(double k, double x, double y) {
        double was = zoom;
        zoom = Math.max(1, Math.min(maxZoom, zoom * k));
        double r = zoom / was, cx = getWidth() / 2.0 + ox, cy = getHeight() / 2.0 + oy;
        // точка під мишею лишається на місці; найменше збільшення завжди по центру
        ox = zoom == 1 ? 0 : x + (cx - x) * r - getWidth() / 2.0;
        oy = zoom == 1 ? 0 : y + (cy - y) * r - getHeight() / 2.0;
        double mx = getWidth() * (zoom - 1) / 2, my = getHeight() * (zoom - 1) / 2;
        ox = Math.max(-mx, Math.min(mx, ox));
        oy = Math.max(-my, Math.min(my, oy));
        changed();
    }

    private void fit(double s) {
        view.fit((int) Math.round(getWidth() * s), (int) Math.round(getHeight() * s));
        view.scale *= zoom;
        view.cx += ox * s;
        view.cy += oy * s;
    }

    /** Піксель скіна під мишею або -1. */
    int pick(Point p) {
        fit(dots);
        return SkinModel.pick((p.x + .5) * dots, (p.y + .5) * dots, view, look);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        if (px == null) return;
        Graphics2D g = (Graphics2D) g0;
        double s = DevicePixels.scale(g);
        int w = Math.max(1, (int) Math.round(getWidth() * s)), h = Math.max(1, (int) Math.round(getHeight() * s));
        if (img == null || img.getWidth() != w || img.getHeight() != h) {
            img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            dirty = true;
        }
        if (dirty || s != dots) {
            dots = s;
            fit(s);
            SkinModel.render(((DataBufferInt) img.getRaster().getDataBuffer()).getData(), w, h, px, view, look);
            dirty = false;
        }
        DevicePixels.draw(g, img, 0, 0, getWidth(), getHeight());
    }

    @Override
    public void removeNotify() {
        stop();
        super.removeNotify();
    }

    @Override
    public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override
                public javax.accessibility.AccessibleRole getAccessibleRole() {
                    return javax.accessibility.AccessibleRole.CANVAS;
                }
            };
        }
        return accessibleContext;
    }
}
