/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;

/** Вікно, яке можна тягнути за край: найменший розмір тримається і з масштабом Windows ({@link MinTrack}). */
public class SizedDialog extends JDialog {

    // 25.12.2026: хрестик JDialog типово лише ховає вікно, і «Гра з другом» та «Налаштування збірки» лишались у пам'яті
    // з кожним відкриттям. Кому треба інакше, ставить своє після створення
    {
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    public SizedDialog(Window owner) {
        super(owner);
    }

    public SizedDialog(Window owner, String title) {
        super(owner, title);
    }

    public SizedDialog(Window owner, ModalityType modality) {
        super(owner, modality);
    }

    public SizedDialog(Window owner, String title, ModalityType modality) {
        super(owner, title, modality);
    }

    /** 24.12.2026: рухомі плитки за один показ вікна ({@link OnePaint}). */
    @Override
    protected JRootPane createRootPane() {
        JRootPane r = new OnePaint.Root();
        r.setOpaque(true); // як робить сам JDialog
        return r;
    }

    // 23.12.2026: найменший розмір для Windows з масштабом (MinTrack)
    @Override
    public Dimension getMinimumSize() {
        return com.gummer.launcher.look.MinTrack.of(this, super.getMinimumSize());
    }

    @Override
    public void setMinimumSize(Dimension d) {
        super.setMinimumSize(d);
        com.gummer.launcher.look.MinTrack.tell(this, () -> super.setMinimumSize(d));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        com.gummer.launcher.look.MinTrack.shown(this);
    }
}
