/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 28.12.2026: адреса сервера стоїть в один рядок, навіть довга, і блок тягнеться на всю ширину. */
public class HostAddressTest {

    private static final String LONG = "moia-vanila.host.gummercraft.fun:25699";

    @Test
    public void longAddressFitsOneLine() {
        assertEquals("short stays big", 18f, HostSkin.Address.fit("a.b", 600).getSize2D(), .01f);
        for (int room : new int[]{300, 360, 600}) {
            Font f = HostSkin.Address.fit(LONG, room);
            assertTrue("room " + room, DockUi.metrics(f).stringWidth(LONG) <= room);
        }
        assertTrue("still readable", HostSkin.Address.fit(LONG + LONG, 100).getSize2D() >= 11f);
    }

    /** Знімок для ока, лише коли вказано, куди: HOST_SHOT=файл.png, HOST_ICONS=icons.json з gc-host. */
    @Test
    public void picture() throws Exception {
        String to = System.getenv("HOST_SHOT");
        if (to == null) return;
        HostSkin.icons(new ObjectMapper().readTree(new File(System.getenv("HOST_ICONS"))));
        BufferedImage i = new BufferedImage(760, 420, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = i.createGraphics();
        g.setColor(new Color(0x1C1D20));
        g.fillRect(0, 0, 760, 420);
        g.translate(20, 20);
        int[] wide = {720, 480};
        for (int w : wide) {
            HostSkin.Address a = new HostSkin.Address("Адреса для входу, 1.21.1", LONG, "Скопіювати");
            a.setSize(w, a.getPreferredSize().height);
            a.paint(g);
            g.translate(0, a.getHeight() + 14);
        }
        HostSkin.Flow row = new HostSkin.Flow(200, 10, 10);
        String[][] all = {{"globe", "Версія гри", "1.21.1"}, {"box", "Ядро", "Youer"}, {"wrench", "Версія ядра", "збірка 1058"}, {"gauge", "Оперативна пам'ять", "2 ГБ"}, {"chest", "Місце на диску", "10 ГБ"}, {"moon", "Сон без гравців", "Через 10 хв"}};
        for (String[] x : all) {
            JPanel one = HostHome.fact(x[0], x[1], x[2]);
            row.add(one);
        }
        row.setSize(720, 400);
        row.setSize(720, row.getPreferredSize().height);
        lay(row);
        row.paint(g);
        ImageIO.write(i, "png", new File(to));
    }

    private static void lay(Container c) {
        c.doLayout();
        for (java.awt.Component k : c.getComponents()) if (k instanceof Container && !(k instanceof JLabel)) lay((Container) k);
    }
}
