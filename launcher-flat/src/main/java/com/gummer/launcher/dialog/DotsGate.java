/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 22.12.2026 (гаммер: «Так само "три крапочки" додай коли я відкриваю профіль гравця, перш ніж все догрузиться я бачу як
 * цифри на очах зявляються»): вміст, схований за трьома крапками, доки не прийшли всі відповіді сервера ({@code ready}) і
 * картинки, які видно ({@link Loads}). Для сторінок, що не складаються зі списку: у списків те саме робить {@link DockFlow}.
 */
final class DotsGate extends JPanel {
    /** Довше не чекати: повільний інтернет не має ховати те, що вже є. */
    private static final int LONGEST = 6000;
    private final Timer tick = new Timer(40, e -> tick());
    private BooleanSupplier ready;
    private boolean shut;
    /** Крапки щойно сховались, вміст на своєму місці, кадру ще не було. */
    Runnable opened = () -> {
    };
    /** Показати наступну фазу крапок (сторінка гравця до готовності показує стару). */
    Runnable again = this::repaint;
    private List<BooleanSupplier> pics;
    private long since;

    DotsGate(JComponent inner) {
        super(new BorderLayout());
        setOpaque(false);
        add(inner, BorderLayout.CENTER);
    }

    /** Крапки замість вмісту, доки {@code ready} не скаже «готово». */
    void hold(BooleanSupplier ready) {
        this.ready = ready;
        pics = null;
        since = 0;
        shut = true;
        if (isDisplayable()) tick.start();
        repaint();
    }

    boolean held() {
        return shut;
    }

    /** 23.12.2026: усе вже є (дані прийшли ще під заставкою): вміст одразу, до першого кадру, без миготіння крапок. */
    void settle() {
        if (!held() || getWidth() <= 0 || !ready.getAsBoolean()) return;
        pics = Loads.of(this::rehearse);
        if (pics.isEmpty()) open();
    }

    private void tick() {
        if (!isShowing()) return; // вікно ще будується: час не йде
        if (since == 0) since = System.currentTimeMillis();
        if (System.currentTimeMillis() - since > LONGEST) {
            open();
            return;
        }
        again.run();
        if (!ready.getAsBoolean() || getWidth() <= 0) return;
        if (pics != null) for (BooleanSupplier b : pics) if (!b.getAsBoolean()) return;
        pics = Loads.of(this::rehearse); // усе попереднє прийшло: чи не просить хтось нового
        if (pics.isEmpty()) open();
    }

    private void open() {
        tick.stop();
        shut = false;
        pics = null;
        opened.run();
        Container top = getTopLevelAncestor();
        (top == null ? this : top).repaint(); // і фон довкола, якщо він залежить від крапок
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (shut) tick.start();
    }

    @Override
    public void removeNotify() {
        tick.stop();
        super.removeNotify();
    }

    /** Те, що видно на екрані, у невидиму картинку того ж масштабу. */
    private void rehearse() {
        validate();
        double ds = getGraphicsConfiguration() == null ? 1 : getGraphicsConfiguration().getDefaultTransform().getScaleX();
        BufferedImage img = new BufferedImage((int) Math.ceil(getWidth() * ds), (int) Math.ceil(getHeight() * ds), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.scale(ds, ds);
            g.setClip(0, 0, getWidth(), getHeight());
            g.setFont(getFont());
            super.paintChildren(g);
        } finally {
            g.dispose();
        }
    }

    @Override
    protected void paintChildren(Graphics g) {
        if (held()) DockUi.Dots.draw(g, getWidth(), Math.min(getHeight(), 320));
        else super.paintChildren(g);
    }

    /** Під крапками кнопка, що перемальовує себе, теж малюється звідси. */
    @Override
    protected boolean isPaintingOrigin() {
        return held();
    }

    /** Під крапками не можна клацнути невидиме. */
    @Override
    public boolean contains(int x, int y) {
        return !held() && super.contains(x, y);
    }
}
