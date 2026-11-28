/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import javax.swing.table.DefaultTableCellRenderer;
import java.awt.GraphicsConfiguration;
import java.awt.geom.AffineTransform;

/**
 * 28.11.2026: мітка клітинки з HTML (назва збірки і підпис), яка не розбирає HTML заново на кожному кадрі.
 *
 * <p>Таблиця після кожного малювання відчіплює всі мітки від своєї панелі малювання ({@code rendererPane.removeAll()}),
 * а наступного кадру чіпляє знову. Мітка щоразу отримує подію «graphicsConfiguration» (з null на екран), і Swing на
 * масштабованому екрані (125%, 150%) вважає це зміною масштабу і будує HTML заново: розбір, стилі, розкладка. Проба:
 * це була більша частина малювання списку збірок (6,7 мс з ~12 мс повного кадру вікна), на кожному кадрі переходу фону,
 * наведенні, прокрутці. Тут подія пропускається, якщо масштаб екрана той самий, що й минулого разу; справжня зміна
 * (вікно на інший монітор з іншим масштабом) проходить як і раніше.
 */
public class StableHtmlRenderer extends DefaultTableCellRenderer {

    private AffineTransform lastTransform;

    @Override
    protected void firePropertyChange(String propertyName, Object oldValue, Object newValue) {
        if ("graphicsConfiguration".equals(propertyName)) {
            if (newValue == null) return; // відчепили від панелі малювання: для тексту нічого не змінилось
            AffineTransform t = newValue instanceof GraphicsConfiguration ? ((GraphicsConfiguration) newValue).getDefaultTransform() : null;
            if (t != null && t.equals(lastTransform)) return;
            lastTransform = t;
        }
        super.firePropertyChange(propertyName, oldValue, newValue);
    }

    /** Те саме для місць, де рендерер має бути з оформлення (UIResource). */
    public static class UIResource extends StableHtmlRenderer implements javax.swing.plaf.UIResource {
    }

    /** Те саме для рядків списку (JList і випадні списки: BasicListUI так само відчіплює мітки після кадру). */
    public static class ForList extends javax.swing.DefaultListCellRenderer {
        private AffineTransform lastTransform;

        @Override
        protected void firePropertyChange(String propertyName, Object oldValue, Object newValue) {
            if ("graphicsConfiguration".equals(propertyName)) {
                if (newValue == null) return;
                AffineTransform t = newValue instanceof GraphicsConfiguration ? ((GraphicsConfiguration) newValue).getDefaultTransform() : null;
                if (t != null && t.equals(lastTransform)) return;
                lastTransform = t;
            }
            super.firePropertyChange(propertyName, oldValue, newValue);
        }
    }
}
