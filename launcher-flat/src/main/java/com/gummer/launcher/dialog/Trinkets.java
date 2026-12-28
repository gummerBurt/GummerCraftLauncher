/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.look.LookTheme;

import javax.swing.Icon;
import javax.swing.ImageIcon;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 22.12.2026: як виглядають прикраси гравця ({@link Cosmetics}): рамка і шапка аватарки, фон сторінки, колір ніку і
 * повідомлень, плащ. Усе малюється кодом, без картинок: шапки і плащі пікселями, як скін. Невідома назва (новіший
 * сервер) не малюється.
 */
final class Trinkets {

    /** Колір символу піксельної картинки. */
    private static final Map<Character, Color> INK = new HashMap<Character, Color>();
    private static final Map<String, String[]> HATS = new HashMap<String, String[]>();
    private static final Map<String, Color[]> FRAMES = new HashMap<String, Color[]>();
    /** Колір ніку: на темній і на світлій темі. */
    private static final Map<String, Color[]> NICKS = new HashMap<String, Color[]>();
    private static final Map<String, Color> BUBBLES = new HashMap<String, Color>();
    /** Фон: верх, середина, колір дрібних пікселів, другий їх колір. */
    private static final Map<String, Color[]> BACKS = new HashMap<String, Color[]>();
    private static final Map<String, String[]> CAPES = new HashMap<String, String[]>();

    /** Рамки, що рухаються ({@link #ring}); перший колір і останній ідуть на підкладку. */
    private static final List<String> LIVE = java.util.Arrays.asList("fr_fire", "fr_bluefire", "fr_darkfire", "fr_rainbow", "fr_portal", "fr_lights", "fr_lava", "fr_frost", "fr_sculk", "fr_sakura", "fr_matrix", "fr_magic");
    /** Шапки, що рухаються: кадри по колу, кожен {@link #HAT_MS} мс. */
    private static final Map<String, String[][]> HATS_LIVE = new HashMap<String, String[][]>();
    private static final int HAT_MS = 180;

    /** Прикраса рухається (плитка позначена). */
    static boolean moves(String id) {
        return LIVE.contains(id) || HATS_LIVE.containsKey(id) || Scenes.has(id) || id.startsWith("bg_");
    }

    private static Color c(int rgb) {
        return new Color(rgb);
    }

    static {
        String ink = "RrWwYyOoGgBbPpKLFCTMEl12345NnHhiq";
        int[] rgb = {0xD63A33, 0x9E231F, 0xF7F7F7, 0xD5DAE0, 0xFFD23F, 0xD99A1C, 0xFF8A2B, 0xB8561A, 0x4CB04A, 0x2E7A34, 0x3F7BE0, 0x274F9E,
                0x8A4BD8, 0x5A2C99, 0x23232B, 0xFFF6B8, 0xF07AB0, 0x7FD4F2, 0x0E4B3A, 0x0A7F5B, 0x00C46A, 0x7DFF5C, 0x2F8CFF, 0x7FE3FF, 0xEAFBFF, 0x1C3FA8, 0xB9F3FF, 0x1E2C63, 0x121B42, 0x7E5534, 0x4A2F1C, 0xA67A50, 0xEAD6A8};
        for (int i = 0; i < rgb.length; i++) INK.put(ink.charAt(i), c(rgb[i]));

        // ширина 10 пікселів при голові 8: шапка трохи ширша за голову, нижні рядки лежать на волоссі
        HATS.put("santa", new String[]{"......WW..", "...RRRWW..", "..RRRRRr..", ".RRRRRRRr.", "WWWWWWWWWw"});
        HATS.put("crown", new String[]{"Y..Y..Y..Y", "YY.YYYY.YY", "YYRYYBYYGY", "yyyyyyyyyy"});
        HATS.put("wizard", new String[]{"....PP....", "...PPPP...", "...PPYPp..", "..PYPPPPp.", "pppppppppp"});
        HATS.put("flower", new String[]{".FF..CC..Y", "GFLGGCLGGY", "gGGgGGgGGg"});
        HATS.put("miner", new String[]{"...YYYY...", "..YYLLYY..", ".YYYLLYYY.", "yyyyyyyyyy"});

        String[] cap = {"....KK....", "..RRYYBB..", ".RRRYYBBB.", "RRRYYYYBBB"};
        HATS_LIVE.put("ht_prop", new String[][]{over("RRRRKKGGGG", cap), over(".RRRKKGGG.", cap), over("...RKKG...", cap), over("...GKKR...", cap), over(".GGGKKRRR.", cap), over("GGGGKKRRRR", cap),
                over(".GGGKKRRR.", cap), over("...GKKR...", cap), over("...RKKG...", cap), over(".RRRKKGGG.", cap)});
        HATS_LIVE.put("ht_fire", new String[][]{{"..O....O..", ".OO.O..OO.", ".OYOOOOYO.", "OYLYOOYLYO", "yyRyyyyRyy"}, {".O...O....", ".OO..OO.O.", "OOYO.OYOO.", "OYLYOOYLYO", "yyRyyyyRyy"},
                {"....O...O.", ".O.OO..OO.", ".OOOYO.OYO", "OYOYLYOYLO", "yyRyyyyRyy"}, {"...O..O...", "O..OO.OO.O", "OO.OYOOYOO", "OYOYLYOLYO", "yyRyyyyRyy"}});
        // 25.12.2026 (гаммер): «Синій вогонь», прикраси лише для названих людей (LC_FOR на сервері): той самий вогонь іншими кольорами
        String[][] blue = new String[HATS_LIVE.get("ht_fire").length][];
        for (int i = 0; i < blue.length; i++) {
            blue[i] = HATS_LIVE.get("ht_fire")[i].clone();
            for (int k = 0; k < blue[i].length; k++) blue[i][k] = blue[i][k].replace('O', '1').replace('Y', '2').replace('L', '3').replace('y', '4').replace('R', '5');
        }
        HATS_LIVE.put("ht_bluefire", blue);
        // 25.12.2026 (гаммер: «LAYBRON такий самий набір як у Vemchik, але "фіолетовий + чорний"»): «Темний вогонь», теж лише для нього
        int[] dark = {0x7A2BE0, 0xC77DFF, 0xF6E8FF, 0x1B0B2E, 0xA83DFF};
        for (int i = 0; i < dark.length; i++) INK.put((char) ('6' + i), c(dark[i]));
        String[][] night = new String[blue.length][];
        for (int i = 0; i < night.length; i++) {
            night[i] = blue[i].clone();
            for (int k = 0; k < night[i].length; k++) {
                char[] row = night[i][k].toCharArray();
                for (int x = 0; x < row.length; x++) if (row[x] >= '1' && row[x] <= '5') row[x] += 5;
                night[i][k] = new String(row);
            }
        }
        HATS_LIVE.put("ht_darkfire", night);
        String[] cake = {"....RR....", ".WWWFFWWW.", ".FWFFFFWF.", ".oooooooo."};
        HATS_LIVE.put("ht_cake", new String[][]{over("....YY....", cake), over("....YO....", cake), over("....LY....", cake), over("....OY....", cake)});
        String[] rest = {"...GGGG...", "..GGGGGG..", "..GKGGKG..", "..GGGgGG..", "..gggggg.."};
        HATS_LIVE.put("ht_slime", new String[][]{rest, rest, {"..........", "..GGGGGG..", ".GGKGGKGG.", ".GGGGgGGG.", ".gggggggg."}, rest, {"..GGGGGG..", "..GKGGKG..", "..GGGGGG..", "..GGgGGG..", "..gggggg.."}, rest});
        HATS_LIVE.put("ht_tree", new String[][]{{"....YY....", "...GGGG...", "..GRGGBG..", ".GGGYGGRG.", "gGBgggYggg"}, {"....LL....", "...GGGG...", "..GRGGBG..", ".GGGYGGRG.", "gGBgggYggg"},
                {"....YY....", "...GRGG...", "..GGGYGG..", ".GBGGGRGG.", "gggYggggBg"}, {"....LL....", "...GRGG...", "..GGGYGG..", ".GBGGGRGG.", "gggYggggBg"}});
        INK.put('A', c(0x959CA8));
        INK.put('a', c(0x5B626E));
        HATS_LIVE.put("ht_raccoon", flag());
        INK.put('s', c(0x9C826A));
        INK.put('S', c(0x745C49));
        INK.put('D', c(0x523F32));
        INK.put('d', c(0x2E221B));
        INK.put('k', c(0x120D0B));
        HATS_LIVE.put("ht_sage", sage());
        for (Map.Entry<String, String[][]> e : HATS_LIVE.entrySet()) HATS.put(e.getKey(), e.getValue()[0]);

        FRAMES.put("gold", new Color[]{c(0xFFE58A), c(0xE0A21B), c(0xFFF2B8), c(0xB87A0C)});
        FRAMES.put("emerald", new Color[]{c(0x7CF2A2), c(0x17A34A), c(0xB9FFD0), c(0x0B7A34)});
        FRAMES.put("diamond", new Color[]{c(0xB4FBF5), c(0x2CC6C6), c(0xE8FFFD), c(0x1A8F9C)});
        FRAMES.put("amethyst", new Color[]{c(0xE1B8FF), c(0x9A4DE0), c(0xF4E1FF), c(0x6A2FB0)});
        FRAMES.put("redstone", new Color[]{c(0xFF8A7A), c(0xD32020), c(0xFFC2B5), c(0x8E1010)});
        FRAMES.put("aurora", new Color[]{c(0x5CF2C0), c(0x3FA8FF), c(0xB46BFF), c(0xFF6FB5)});

        NICKS.put("nk_aqua", new Color[]{c(0x5FD8F0), c(0x0B7285)});
        NICKS.put("nk_pink", new Color[]{c(0xFF8CC6), c(0xB02A72)});
        NICKS.put("nk_violet", new Color[]{c(0xBE9BFF), c(0x6A35C9)});
        NICKS.put("nk_lime", new Color[]{c(0xA8E05F), c(0x4A7A10)});
        NICKS.put("nk_orange", new Color[]{c(0xFFA45C), c(0xB4530A)});

        // білий текст читається на кожному (контраст від 4,5)
        BUBBLES.put("bb_blue", c(0x2563C9));
        BUBBLES.put("bb_violet", c(0x7A3FD1));
        BUBBLES.put("bb_pink", c(0xB8317A));
        BUBBLES.put("bb_orange", c(0xB4530A));
        BUBBLES.put("bb_teal", c(0x0E7A78));

        BACKS.put("night", new Color[]{c(0x16224D), c(0x24356B), c(0xFFFFFF), c(0xFFE9A8)});
        BACKS.put("nether", new Color[]{c(0x4A1010), c(0x7A2314), c(0xFF9A3D), c(0xFFD36B)});
        BACKS.put("end", new Color[]{c(0x1D1230), c(0x3B2460), c(0xD9B3FF), c(0xF2F0B8)});
        BACKS.put("ocean", new Color[]{c(0x0B3A5E), c(0x14658F), c(0xA8E6FF), c(0x5FC0E8)});
        BACKS.put("forest", new Color[]{c(0x173D22), c(0x2C6B38), c(0x7DCB63), c(0xE8A6C6)});
        // рухомі (22.12.2026): верх, середина, колір частинок, другий їх колір
        BACKS.put("bg_snow", new Color[]{c(0x1B2E52), c(0x35588A), c(0xFFFFFF), c(0xCFE6FF)});
        BACKS.put("bg_sparks", new Color[]{c(0x2A0F12), c(0x6B2412), c(0xFF9A3D), c(0xFFE08A)});
        BACKS.put("bg_bluesparks", new Color[]{c(0x0A1230), c(0x123C7A), c(0x3DA5FF), c(0xB8F1FF)});
        BACKS.put("bg_darksparks", new Color[]{c(0x07030F), c(0x2C0F52), c(0xA64BFF), c(0xE9C8FF)});
        BACKS.put("bg_stars", new Color[]{c(0x0D0B2E), c(0x2E2168), c(0xFFFFFF), c(0xC9B6FF)});

        CAPES.put("cp_ember", new String[]{"rrrrrrrrrr", "rRRRRRRRRr", "rRRROORRRr", "rRROYYORRr", "rRROYYORRr", "rRRROORRRr", "rRRRRRRRRr", "rRROROORRr",
                "rRRRRRRRRr", "rROROROORr", "rRRRRRRRRr", "rOROOROORr", "rRRRRRRRRr", "rOOROOOROr", "rOOOOOOOOr", "YYYYYYYYYY"});
        CAPES.put("cp_frost", new String[]{"bbbbbbbbbb", "bBBBBBBBBb", "bBBBWWBBBb", "bBWBWWBWBb", "bBBWWWWBBb", "bBWWCCWWBb", "bBWWCCWWBb", "bBBWWWWBBb",
                "bBWBWWBWBb", "bBBBWWBBBb", "bBBBBBBBBb", "bBCBBBBCBb", "bBBBCCBBBb", "bBCBBBBCBb", "bBBBBBBBBb", "CCCCCCCCCC"});
        CAPES.put("cp_leaf", new String[]{"gggggggggg", "gGGGGGGGGg", "gGGGGGYGGg", "gGGGGYYGGg", "gGGGYYYGGg", "gGGYYYYGGg", "gGGYYYGGGg", "gGGYYGGGGg",
                "gGoGGGGGGg", "gGGGGGGGGg", "gGGGYGGYGg", "gGYGGGGGGg", "gGGGGYGGGg", "gGGYGGGYGg", "gGGGGGGGGg", "YYYYYYYYYY"});
        CAPES.put("cp_moon", new String[]{"bbbbbbbbbb", "bpppppppLb", "bppLpppppb", "bpppYYYppb", "bppYYLpppb", "bppYYppppb", "bpYYYpppLb", "bpYYYppppb",
                "bppYYppppb", "bppYYYpppb", "bpppYYYppb", "bLppppppLb", "bppppLpppb", "bpLpppppLb", "bpppppLppb", "CCCCCCCCCC"});
        CAPES.put("cp_field", new String[]{"bbbbbbbbbb", "bBBYBBYBBb", "bBYYYYYYBb", "bYYYooYYYb", "bBYooooYBb", "bYYooooYYb", "bBYYooYYBb", "bBYYYYYYBb",
                "bBBYBBYBBb", "bBBBGGBBBb", "bBGBGGBGBb", "bBGGGGGGBb", "bBBGGGGBBb", "bBBBGGBBBb", "bYYYYYYYYb", "YYYYYYYYYY"});
        CAPES.put("cp_pick", new String[]{"KKKKKKKKKK", "KwwwwwwwwK", "KwCCCCCwwK", "KwwwCCCCwK", "KwwwwoCCwK", "KwwwowwCwK", "KwwowwwCwK", "KwowwwwCwK",
                "KowwwwwwwK", "KwwwwwwwwK", "KwCwwwCwwK", "KwwwwwwwwK", "KwwwCwwwwK", "KwCwwwwCwK", "KwwwwwwwwK", "CCCCCCCCCC"});
        CAPES.put("cp_crystal", new String[]{"pppppppppp", "pPPPPPPPPp", "pPPPPFPPPp", "pPPPFLFPPp", "pPFPFFFPPp", "pFLFFFPPPp", "pFFFFFFFPp", "pPFFFFLFFp",
                "pPPFFFFFPp", "pPPPFFFPPp", "pPPPPFPPPp", "pPFPPPPPPp", "pPPPPPPFPp", "pPPFPPPPPp", "pPPPPPPPPp", "FFFFFFFFFF"});
        CAPES.put("cp_heart", new String[]{"WWWWWWWWWW", "WFFFFFFFFW", "WFFFFFFFFW", "WFRRFFRRFW", "WRLRRRRRRW", "WRRRRRRRRW", "WRRRRRRRRW", "WFRRRRRRFW",
                "WFFRRRRFFW", "WFFFRRFFFW", "WFFFFFFFFW", "WFRFFFFRFW", "WFFFFFFFFW", "WFFFRRFFFW", "WFFFFFFFFW", "RRRRRRRRRR"});
        CAPES.put("cp_gc", new String[]{"TTTTTTTTTT", "TEEEEEMEMT", "TEEEEMEMMT", "TWWWlMWWWT", "TWlllEWllT", "TWlllMWllT", "TWlWlEWllT", "TWlWlMWllT",
                "TWWWlMWWWT", "TllllMlllT", "TEEEEMEMMT", "TEEEMEMEMT", "TEEMEMMMMT", "TMEMMEMMMT", "TMMMMMMMMT", "llllllllll"});
        CAPES.put("cp_creeper", new String[]{"gggggggggg", "gGGGGGGGGg", "gGGgGGGGGg", "gGKKGGKKGg", "gGKKGGKKGg", "gGGGKKGGGg", "gGGKKKKGGg", "gGGKKKKGGg",
                "gGGKGGKGGg", "gGGGGGGGGg", "gGGGGgGGGg", "gGgGGGGGGg", "gGGGGGGgGg", "gGGGgGGGGg", "gGGGGGGGGg", "KKKKKKKKKK"});
        // 25.12.2026, лише для rraccoon (LC_FOR на сервері), та сама картинка в resources/capes/cp_raccoon.png
        CAPES.put("cp_raccoon", new String[]{"gggggggggg", "gGGGGGGGGg", "gAAGGGGAAg", "gAaAAAAaAg", "gAAAAAAAAg", "gWWWAAWWWg", "gKKKWWKKKg", "gKWKAAKWKg",
                "gWKKWWKKWg", "gGWWKKWWGg", "gGGWWWWGGg", "gGGGGGGGGg", "gGAKAKAKGg", "gGAKAKAKKg", "gGGGGGGGGg", "gggggggggg"});
        // 28.12.2026: біла сова з листом уночі, та сама картинка в resources/capes/cp_owl.png
        CAPES.put("cp_owl", new String[]{"nnnnnnnnnn", "nNNNNNNLNn", "nNNWWWWNNn", "nNWWWWWWNn", "nWYYWWYYWn", "nWYKWWKYWn", "nWWWooWWWn", "nNWWooWWNn",
                "nWWwWWwWWn", "nWwWWWWwWn", "nWWWwwWWWn", "nNwWWWWwNn", "nNNoNNoNNn", "nNqqRRqqNn", "nNqqqqqqNn", "YYYYYYYYYY"});
    }

    private Trinkets() {
    }

    /*
     * 25.12.2026 (rraccoon: «прапор з єнотом»), лише для нього (LC_FOR на сервері). Єнот у пікселі звичайної шапки не влазить,
     * тому пікселі прапора вдвічі дрібніші: полотнище над головою, а древко йде вниз поруч з обличчям.
     */
    private static final String FLAG = "ht_raccoon";
    /** Рядків над волоссям: полотнище і один піксель на хвилю. */
    private static final int FLAG_UP = 10, FLAG_ALL = 17, FLAG_W = 19;

    private static String[][] flag() {
        String[] face = {"AAA.......AAA", "AaAAAAAAAAAaA", "AAWWWAAAWWWAA", "AKKWKKAKKWKKA", "WKKKKWWWKKKKW", ".WWWWWKWWWWW.", "...WWWWWWW..."};
        int n = 8, tall = FLAG_UP - 1, wide = FLAG_W - 2;
        String[][] film = new String[n][];
        for (int k = 0; k < n; k++) {
            char[][] g = new char[FLAG_ALL][FLAG_W];
            for (char[] r : g) java.util.Arrays.fill(r, '.');
            for (int y = 0; y < FLAG_ALL; y++) g[y][1] = y == 0 ? 'Y' : 'o';
            // мордочка пливе цілою (порвана хвилею посередині на єнота не схожа), хвилюється лише полотнище навколо
            int whole = Math.sin(2 * Math.PI * (8 / 11.0 - k / (double) n)) > 0 ? 1 : 0;
            for (int x = 0; x < wide; x++) {
                // біля древка полотнище не рухається, далі хвиля в один піксель біжить від нього
                double a = 2 * Math.PI * (x / 11.0 - k / (double) n);
                int down = x < 2 || Math.sin(a) > 0 ? 1 : 0;
                boolean shade = x >= 2 && Math.cos(a) > .55;
                for (int y = 0; y < tall; y++) {
                    g[y + down][x + 2] = shade || y == tall - 1 ? 'g' : 'G';
                }
            }
            for (int y = 0; y < face.length; y++) {
                for (int x = 0; x < 13; x++) if (face[y].charAt(x) != '.') g[y + 1 + whole][x + 4] = face[y].charAt(x);
            }
            film[k] = new String[FLAG_ALL];
            for (int y = 0; y < FLAG_ALL; y++) film[k][y] = new String(g[y]);
        }
        return film;
    }

    /*
     * 28.12.2026 (гаммер: «шапка з очима і ротом»): стара пом'ята шапка чарівника, що кліпає і щось бурмоче. Перша була
     * круглою, з білими очима і червоним ротом, і в ній бачили не шапку, а какашку; у другій було забагато складок. Тепер
     * рівний конус із загнутим кінчиком, стрічка з пряжкою, широкі криси, а очі та рот це темні складки. Пікселі втричі
     * дрібніші за звичайні.
     */
    private static final String SAGE = "ht_sage";
    /** Рядків усього і скільки пікселів обличчя треба над ним, щоб кінчик не впирався у край значка. */
    private static final int SAGE_H = 21;
    private static final double SAGE_LOW = 1.5, SAGE_UP = SAGE_H / 3.0 - SAGE_LOW;

    private static String[][] sage() {
        String[] tipA = {"...........dddd...............", ".........ddSSSDdd.............", "........dsSSSSSDDd............", ".......dssdSSSSDDDd...........",
                "......dSSd.dsDDSSDDd..........", "......ddd..dsSDDSDDd..........", "..........dsSSSSSDDd.........."};
        String[] tipB = {"...........dddd...............", ".........ddSSSDdd.............", "........dsSSSSSDDd............", ".......dssSSSSSDDDd...........",
                "......dssddSSDDDDDDd..........", ".....dSSd..dsSDDSDDd..........", ".....ddd..dsSSSSSDDd.........."};
        // брови, очі, ніс
        String[] open = {"..........dssSSSSDDDd.........", "..........dDDSSSSDDDd.........", ".........dsdkDSSDkdDd.........", ".........dssdSssSdDDDd........",
                ".........dssSSsSDSDDDd........"};
        String[] shut = {"..........dssSSSSDDDd.........", "..........dDDSSSSDDDd.........", ".........dsDDDSSDDDDd.........", ".........dssSSssSDDDDd........",
                ".........dssSSsSDSDDDd........"};
        String[] up = {"..........dDDSSSSDDDd.........", "..........dsSSSSSSDDd.........", ".........dsdkkSSkkdDd.........", ".........dsDddSSddDDDd........",
                ".........dssSSsSDSDDDd........"};
        String[] high = {"..........dDDSSSSDDDd.........", "..........dsSSSSSSDDd.........", ".........dsdkDSSDkdDd.........", ".........dssdSssSdDDDd........",
                ".........dssSSsSDSDDDd........"};
        String[] calm = {"........dsDdSSSSSSdDDd........", "........dsSdddddddDdDDd.......", "........dsssSSSSSSDDDDd......."}, say = {"........dsDSSSSSSSDDDd........", "........dssSDdkkkdDDDDd.......", "........dsssSSSSSSDDDDd......."}, wide = {"........dsDSSDdddDSDDd........", "........dssSDdkkkdDDDDd.......", "........dsssSDdddDDDDDd......."};
        // стрічка з пряжкою і криси
        String[] brim = {".......dDDDDDDDDDDsssDDd......", "..ddddddddddddddddsdsdddddd...", "ddsssSSSDDDDDDDDDDsssDDDDDDdd.", "ddsssSSSSSSSSSSSSSSDDDDDDDDDDd",
                "..dddddSSSSSSSSSSSSDDDDDDDdddd", ".......ddddddddddddddddddd...."};
        // «.»: спокій, «-»: кліпає, «o» і «O»: говорить, «^»: здивувалась
        String film = "......-.....^^oO.oOo.OoO.o....-.....";
        String[][] out = new String[film.length()][];
        for (int k = 0; k < out.length; k++) {
            char c = film.charAt(k);
            java.util.List<String> l = new java.util.ArrayList<String>(java.util.Arrays.asList(k / 5 % 2 == 0 ? tipA : tipB));
            l.addAll(java.util.Arrays.asList(c == '-' ? shut : c == '^' ? up : c == 'O' ? high : open));
            l.addAll(java.util.Arrays.asList(c == 'o' ? say : c == 'O' ? wide : calm));
            l.addAll(java.util.Arrays.asList(brim));
            out[k] = l.toArray(new String[0]);
        }
        return out;
    }

    /** Дрібні пікселі на малій аватарці (чат, списки) злились би в сітку зі щілинами: готова картинка, зменшена з усередненням. */
    private static void fine(Graphics2D g, String id, String[] rows, double x, double y, double px) {
        double ds = g.getTransform().getScaleX();
        if (px * ds >= 2.5) {
            pixels(g, rows, x, y, px);
            return;
        }
        int w = Math.max(1, (int) Math.round(rows[0].length() * px * ds)), h = Math.max(1, (int) Math.round(rows.length * px * ds));
        java.awt.image.BufferedImage img;
        synchronized (RINGS) {
            String key = id + w + 'x' + h + ':' + java.util.Arrays.hashCode(rows);
            img = RINGS.get(key);
            if (img == null) {
                java.awt.image.BufferedImage big = new java.awt.image.BufferedImage(rows[0].length() * 8, rows.length * 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                Graphics2D b = big.createGraphics();
                pixels(b, rows, 0, 0, 8);
                b.dispose();
                img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                Graphics2D s = img.createGraphics();
                s.drawImage(new ImageIcon(big.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING)).getImage(), 0, 0, null);
                s.dispose();
                keep(key, img);
            }
        }
        Graphics2D d = (Graphics2D) g.create();
        d.translate(Math.round(x * ds) / ds, Math.round(y * ds) / ds);
        d.scale(1 / ds, 1 / ds);
        d.drawImage(img, 0, 0, null);
        d.dispose();
    }

    /** Кадр шапки: верхній ряд рухається, решта та сама. */
    private static String[] over(String top, String[] rest) {
        String[] out = new String[rest.length + 1];
        out[0] = top;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    static boolean known(String id) {
        return HATS.containsKey(id) || FRAMES.containsKey(id) || NICKS.containsKey(id) || BUBBLES.containsKey(id) || BACKS.containsKey(id) || CAPES.containsKey(id)
                || LIVE.contains(id) || Scenes.has(id);
    }

    /** Усі прикраси, які вміє малювати цей лаунчер. */
    static List<String> all() {
        java.util.TreeSet<String> s = new java.util.TreeSet<String>(HATS.keySet());
        for (Map<String, ?> m : java.util.Arrays.<Map<String, ?>>asList(FRAMES, NICKS, BUBBLES, BACKS, CAPES)) s.addAll(m.keySet());
        s.addAll(LIVE);
        s.addAll(Scenes.ids());
        return new java.util.ArrayList<String>(s);
    }

    /** Місце прикраси за її назвою (сервер каже те саме). */
    static String slot(String id) {
        return HATS.containsKey(id) ? Cosmetics.HAT : NICKS.containsKey(id) ? Cosmetics.NICK : BUBBLES.containsKey(id) ? Cosmetics.BUBBLE : CAPES.containsKey(id) ? Cosmetics.CAPE
                : BACKS.containsKey(id) || Scenes.has(id) ? Cosmetics.BG : Cosmetics.FRAME;
    }

    private static void pixels(Graphics2D g0, String[] rows, double x, double y, double unit) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        for (int r = 0; r < rows.length; r++) {
            for (int i = 0; i < rows[r].length(); i++) {
                Color k = INK.get(rows[r].charAt(i));
                if (k == null) continue;
                // краї сусідніх пікселів округлюються однаково: без щілин за дробового розміру
                int x0 = (int) Math.round(x + i * unit), x1 = (int) Math.round(x + (i + 1) * unit);
                int y0 = (int) Math.round(y + r * unit), y1 = (int) Math.round(y + (r + 1) * unit);
                g.setColor(k);
                g.fillRect(x0, y0, x1 - x0, y1 - y0);
            }
        }
        g.dispose();
    }

    // ------------------------------------------------------------------ аватарка

    /*
     * Рамка, шапка і обличчя вміщаються в той самий значок {@code d}, тож жодна розкладка не їде. Шапка сидить на обличчі,
     * воно тоді менше і нижче.
     *
     * 22.12.2026 (гаммер: «рамка чомусь виглядає як якийсь шарфік (при чому кожна). Виділи її якось»): рамка обіймала лише
     * обличчя, верх її ховала шапка, і знизу залишалась кольорова смужка під підборіддям. Тепер рамка це портрет: квадрат
     * навколо всього, з темною підкладкою всередині, обличчя стоїть у ньому з проміжком, а шапка трохи виступає над краєм.
     */
    /** Обличчя під шапкою: частка значка (решта вгорі для шапки). */
    private static final double UNDER = .72;
    /** Рамка під шапкою нижча на десяту частку: шапка виступає над нею. */
    private static final double RING = .9;

    private static boolean framed(String id) {
        return id != null && (FRAMES.containsKey(id) || LIVE.contains(id));
    }

    /** Рухома рамка чи шапка. */
    static boolean live(String id) {
        return LIVE.contains(id) || HATS_LIVE.containsKey(id);
    }

    static Rectangle2D.Double face(String hat, String frame, int x, int y, int d) {
        boolean h = hat != null && HATS.containsKey(hat);
        if (!framed(frame)) {
            double s = SAGE.equals(hat) ? tall(d) : h ? d * UNDER : d;
            return new Rectangle2D.Double(x + (d - s) / 2, y + d - s, s, s);
        }
        double in = edge(d) + gap(d);
        if (!h) return new Rectangle2D.Double(x + in, y + in, d - 2 * in, d - 2 * in);
        double s = SAGE.equals(hat) ? tall(d - in) : (d * RING - 2 * in) * .84;
        return new Rectangle2D.Double(x + (d - s) / 2, y + d - in - s, s, s);
    }

    /** Обличчя під високою шапкою: менше, щоб над ним вмістився кінчик. {@code h}: від верху значка до підборіддя. */
    private static double tall(double h) {
        return h * 8 / (8 + SAGE_UP);
    }

    private static double edge(int d) {
        return Math.max(2, d * .075);
    }

    /** Темний проміжок між рамкою і обличчям. */
    private static double gap(int d) {
        return Math.max(1, d * .025);
    }

    /** Рамка значка {@code d}; малюється під обличчям ({@link #face}). {@code c}: де малюється, рухома просить там наступний кадр. */
    static void frame(Graphics2D g, String hat, String id, int x, int y, int d, Component c) {
        if (!framed(id)) return;
        double s = hat != null && HATS.containsKey(hat) ? d * RING : d, rx = x + (d - s) / 2, ry = y + d - s, t = edge(d), arc = s * .36;
        Paint old = g.getPaint();
        Color back;
        if (LIVE.contains(id)) {
            boolean live = c != null && d >= SMALL;
            if (live) Alive.ask(c, x, y, d, d);
            g.drawImage(ring(id, (int) Math.ceil(s * 2), live ? (int) (Alive.now() * STEPS / 2600 % STEPS) : 0), (int) Math.floor(rx), (int) Math.floor(ry), (int) Math.ceil(s), (int) Math.ceil(s), null);
            back = c(0x17131F);
        } else {
            Color[] k = FRAMES.get(id);
            g.setPaint(new LinearGradientPaint((float) rx, (float) ry, (float) (rx + s), (float) (ry + s), new float[]{0f, .4f, .62f, 1f}, k));
            g.fill(new RoundRectangle2D.Double(rx, ry, s, s, arc, arc));
            back = new Color((int) (k[3].getRed() * .26), (int) (k[3].getGreen() * .26), (int) (k[3].getBlue() * .26) + 8);
        }
        g.setColor(back);
        g.fill(new RoundRectangle2D.Double(rx + t, ry + t, s - 2 * t, s - 2 * t, arc * .72, arc * .72));
        g.setPaint(old);
    }

    /** Дрібніша аватарка (чат, списки) не рухається: перемальовувати весь чат заради рамки в кілька пікселів марно. */
    private static final int SMALL = 44;
    /** Кадрів у колі рухомої рамки. */
    private static final int STEPS = 28;
    /**
     * Готові кадри, найдавніші викидаються за сумою пікселів. 22.12.2026: межа була «шість рамок», а в гардеробі їх тепер
     * видно десять одразу, і кожен кадр малювався б заново.
     */
    private static final Map<String, java.awt.image.BufferedImage> RINGS = new java.util.LinkedHashMap<String, java.awt.image.BufferedImage>(64, .75f, true);
    private static final long RINGS_MAX = 6_000_000L;
    private static long ringsHave;

    private static void keep(String key, java.awt.image.BufferedImage img) {
        if (RINGS.put(key, img) != null) return;
        ringsHave += (long) img.getWidth() * img.getHeight();
        for (java.util.Iterator<java.awt.image.BufferedImage> i = RINGS.values().iterator(); ringsHave > RINGS_MAX && i.hasNext(); ) {
            java.awt.image.BufferedImage old = i.next();
            if (old == img) break;
            ringsHave -= (long) old.getWidth() * old.getHeight();
            i.remove();
        }
    }

    /** Кадр {@code k} рухомої рамки: колір за кутом навколо середини, рівно по колу за {@link #STEPS} кадрів. */
    private static java.awt.image.BufferedImage ring(String id, int px, int k) {
        synchronized (RINGS) {
            java.awt.image.BufferedImage img = RINGS.get(id + px + ':' + k);
            if (img != null) return img;
            /*
             * 23.12.2026: решта кола рахується у фоні, а поки стоїть останній готовий кадр. Раніше кожен новий кадр кожної рамки
             * рахувався посеред малювання (три мільйони кутів на коло): «Крамничка» і гардероб першу секунду смикались.
             */
            if (TURNING.add(id + px)) TURN.execute(() -> {
                try {
                    for (int i = 0; i < STEPS; i++) {
                        String key = id + px + ':' + i;
                        synchronized (RINGS) {
                            if (RINGS.containsKey(key)) continue;
                        }
                        java.awt.image.BufferedImage made = turn(id, px, i);
                        synchronized (RINGS) {
                            keep(key, made);
                        }
                    }
                } finally {
                    synchronized (RINGS) {
                        TURNING.remove(id + px);
                    }
                }
            });
            for (int i = 1; i < STEPS; i++) {
                img = RINGS.get(id + px + ':' + (k + STEPS - i) % STEPS);
                if (img != null) return img;
            }
            img = turn(id, px, k);
            keep(id + px + ':' + k, img);
            return img;
        }
    }

    private static final java.util.Set<String> TURNING = new java.util.HashSet<String>();
    private static final java.util.concurrent.ExecutorService TURN = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft trinkets");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private static java.awt.image.BufferedImage turn(String id, int px, int k) {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        double turn = 2 * Math.PI * k / STEPS, in = px * .16;
        for (int y = 0; y < px; y++) {
            for (int x = 0; x < px; x++) {
                if (x > in && y > in && x < px - in && y < px - in) continue; // там підкладка
                double a = Math.atan2(y - px / 2.0, x - px / 2.0);
                int rgb;
                if (id.equals("fr_rainbow")) {
                    rgb = Color.HSBtoRGB((float) (a / (2 * Math.PI) - k / (double) STEPS), .62f, 1f);
                } else if (id.equals("fr_fire") || id.equals("fr_bluefire") || id.equals("fr_darkfire")) {
                    double v = .5 + .24 * Math.sin(a * 5 + turn * 2) + .18 * Math.sin(a * 9 - turn * 3) + .22 * Math.sin(a) + .08 * Math.sin(turn * 4 + a * 2);
                    // догори темніше, знизу жар
                    rgb = id.equals("fr_fire") ? ramp(v, 0xFFF0A0, 0xFFC02E, 0xFF7A18, 0xD8330E, 0x7E1408) 
                            : id.equals("fr_bluefire") ? ramp(v, 0xE6FBFF, 0x7FE3FF, 0x2F9BFF, 0x1B4FE0, 0x0A1A6E) : ramp(v, 0xEBCBFF, 0xB45CFF, 0x6A1FC0, 0x260A4A, 0x07030D);
                } else if (!id.equals("fr_portal")) {
                    rgb = theme(id, x, y, px, a, turn, k);
                } else {
                    double v = .5 + .3 * Math.sin(a * 3 - turn) + .2 * Math.sin(a * 7 + turn * 2);
                    rgb = ramp(v, 0x3A0F78, 0x6A1FC0, 0xA64BFF, 0xE9B8FF);
                }
                img.setRGB(x, y, 0xFF000000 | rgb);
            }
        }
        Graphics2D g = img.createGraphics(); // рівний край: маска зі згладжуванням
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (id.equals("fr_lights")) bulbs(g, px, k);
        if (id.equals("fr_magic")) magic(g, px, k);
        for (int i = 0; i < 5 && SPARKS.containsKey(id); i++) { // іскри біжать рамкою
            double a = 2 * Math.PI * (i * .2 + (i % 2 == 0 ? 1 : -1) * k / (double) STEPS), r = px / 2.0 * .93 / Math.max(Math.abs(Math.cos(a)), Math.abs(Math.sin(a)));
            int u = Math.max(2, px / 26);
            g.setColor(SPARKS.get(id));
            g.fillRect((int) (px / 2.0 + r * Math.cos(a) - u / 2.0), (int) (px / 2.0 + r * Math.sin(a) - u / 2.0), u, u);
        }
        g.dispose();
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Double(0, 0, px, px, px * .36, px * .36));
        g.setComposite(AlphaComposite.SrcIn);
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return out;
    }

    /** Колір іскор рамки; немає: без іскор. */
    private static final Map<String, Color> SPARKS = new HashMap<String, Color>();

    static {
        Color white = new Color(255, 255, 255, 215);
        for (String id : new String[]{"fr_fire", "fr_bluefire", "fr_darkfire", "fr_rainbow", "fr_portal", "fr_frost"}) SPARKS.put(id, white);
        SPARKS.put("fr_lava", new Color(255, 214, 92, 230));
        SPARKS.put("fr_sakura", new Color(255, 236, 244, 240));
        SPARKS.put("fr_sculk", new Color(120, 255, 244, 220));
    }

    /**
     * 22.12.2026: тематичні рамки. Малюнок рівно повторюється за {@link #STEPS} кадрів, тому час входить лише цілими
     * обертами {@code turn}. {@code x}, {@code y}: точка картинки {@code px} на {@code px}; {@code a}: кут від середини.
     */
    private static int theme(String id, int x, int y, int px, double a, double turn, int k) {
        int cell = Math.max(1, px / 26), cx = x / cell, cy = y / cell; // пікселями, як у грі
        double qa = Math.atan2((cy + .5) * cell - px / 2.0, (cx + .5) * cell - px / 2.0), h = noise(cx, cy);
        switch (id) {
            case "fr_lava": { // темна кірка, крізь неї повільно світить лава
                double v = .42 + .26 * Math.sin(qa * 4 + turn) + .2 * Math.sin(qa * 7 - turn) + .5 * (h - .5);
                return ramp(v, 0x24100C, 0x5A1C0E, 0xD8440C, 0xFF9A1F, 0xFFE27A);
            }
            case "fr_frost": { // крига з відблиском, що біжить по колу
                double shine = Math.pow(Math.max(0, Math.cos(a - turn)), 24);
                return ramp(.3 + .45 * h + .5 * shine, 0x3D86C6, 0x76BCEB, 0xB4E2FA, 0xFFFFFF);
            }
            case "fr_sculk": { // скалк темний, спалахи розходяться від одного місця, як від кроку
                double wave = Math.pow(Math.max(0, Math.cos(Math.abs(qa) - turn)), 10), dot = h > .72 ? .35 + .3 * Math.sin(turn + h * 40) : 0;
                return ramp(.08 + .25 * h + .6 * wave + dot, 0x05141A, 0x0B2F3A, 0x0F6B75, 0x2CE0D6);
            }
            case "fr_sakura": {
                double v = .45 + .25 * Math.sin(a * 3 - turn) + .5 * (h - .5);
                return ramp(v, 0xB8477F, 0xE97BA8, 0xFFB5D0, 0xFFE6F0);
            }
            case "fr_matrix": { // стовпчики біжать униз, кожен зі своїм зсувом
                double q = (noise(cx, 7) + k / (double) STEPS - cy / 26.0) % 1;
                if (q < 0) q++;
                return h < .16 ? 0x04210C : ramp(Math.pow(1 - q, 3) * 1.05, 0x03180A, 0x0B5220, 0x22B84A, 0xD6FFE0);
            }
            case "fr_magic": {
                double edge = Math.min(Math.min(x, y), Math.min(px - 1 - x, px - 1 - y)) / (double) px;
                if (edge < .014 || edge > .062) return ramp(.35 + .3 * h + .35 * Math.cos(a - turn), 0x8A5A12, 0xD99A1C, 0xFFE27A);
                return ramp(.25 + .5 * h + .2 * Math.sin(a * 3 + turn), 0x3A0A16, 0x6A1226, 0x8E1D34);
            }
            default: // fr_lights: хвойна гілка під гірлянду
                return ramp(.2 + .8 * h, 0x0D3B1E, 0x155C2D, 0x1F7A3B);
        }
    }

    /** Стале «випадкове» число від 0 до 1 для клітинки. */
    private static double noise(int x, int y) {
        int n = x * 374761393 + y * 668265263;
        n = (n ^ n >>> 13) * 1274126177;
        return ((n ^ n >>> 16) & 0xFFFF) / 65535.0;
    }

    /**
     * 28.12.2026, рамка «Чари»: бордове оксамитове поле між золотими обідками, на кутах чотири самоцвіти, а навколо
     * облітає золота кулька з крильцями і лишає по собі іскри.
     */
    private static void magic(Graphics2D g, int px, int k) {
        int[] gem = {0xE2453B, 0x3F8CFF, 0x35C46A, 0xFFD23F};
        double at = px * .083, r = px * .05;
        for (int i = 0; i < 4; i++) {
            double x = i == 0 || i == 3 ? at : px - at, y = i < 2 ? at : px - at, on = .5 + .5 * Math.sin(2 * Math.PI * (k / (double) STEPS + i / 4.0));
            Color c = c(gem[i]);
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) (120 * on)));
            g.fill(new java.awt.geom.Ellipse2D.Double(x - r * 1.6, y - r * 1.6, r * 3.2, r * 3.2));
            java.awt.geom.Path2D.Double d = new java.awt.geom.Path2D.Double();
            d.moveTo(x, y - r);
            d.lineTo(x + r, y);
            d.lineTo(x, y + r);
            d.lineTo(x - r, y);
            d.closePath();
            g.setColor(new Color(ramp(on, c.darker().getRGB(), c.getRGB(), c.brighter().getRGB()) | 0xFF000000));
            g.fill(d);
            g.setColor(new Color(255, 255, 255, 120 + (int) (120 * on)));
            g.fill(new java.awt.geom.Ellipse2D.Double(x - r * .45, y - r * .45, r * .5, r * .5));
        }
        for (int i = 16; i >= 0; i--) {
            double[] q = around(px, k / (double) STEPS - i * .013);
            if (i > 0) { // іскри позаду
                double u = px * .016 * (1 - i / 20.0), off = (noise(i, k) - .5) * px * .035;
                g.setColor(new Color(255, 236, 150, (int) (235 * (1 - i / 17.0))));
                g.fill(new java.awt.geom.Rectangle2D.Double(q[0] + off - u, q[1] - off - u, 2 * u, 2 * u));
                continue;
            }
            double b = px * .034, flap = k % 2 == 0 ? .1 : .75, wx = Math.cos(q[2]), wy = Math.sin(q[2]);
            g.setColor(new Color(255, 214, 92, 110));
            g.fill(new java.awt.geom.Ellipse2D.Double(q[0] - 2 * b, q[1] - 2 * b, 4 * b, 4 * b));
            g.setColor(new Color(255, 255, 255, 235));
            for (int side = -1; side <= 1; side += 2) { // крильця вздовж рамки: вшир вона завузька
                java.awt.geom.Path2D.Double wing = new java.awt.geom.Path2D.Double();
                double ex = q[0] + wx * side * b * 3, ey = q[1] + wy * side * b * 3;
                wing.moveTo(q[0] + wy * b * .7, q[1] - wx * b * .7);
                wing.quadTo(q[0] + wx * side * b * 1.6 + wy * b * 1.5, q[1] + wy * side * b * 1.6 - wx * b * 1.5, ex + wy * b * flap, ey - wx * b * flap);
                wing.lineTo(q[0] + wx * side * b * .8 - wy * b * .4, q[1] + wy * side * b * .8 + wx * b * .4);
                wing.closePath();
                g.fill(wing);
            }
            g.setColor(c(0xD99A1C));
            g.fill(new java.awt.geom.Ellipse2D.Double(q[0] - b, q[1] - b, 2 * b, 2 * b));
            g.setColor(c(0xFFE27A));
            g.fill(new java.awt.geom.Ellipse2D.Double(q[0] - b * .75, q[1] - b * .8, b * 1.25, b * 1.25));
        }
    }

    /** Точка посередині рамки за часткою кола (рівною швидкістю, з округленими кутами) і напрям руху. */
    private static double[] around(int px, double part) {
        double m = px * .042, a = px * .18 - m, side = px - 2 * m - 2 * a, turn = Math.PI / 2 * a, one = side + turn;
        double at = (part - Math.floor(part)) * 4 * one;
        int i = (int) Math.min(3, at / one);
        at -= i * one;
        double x, y, dir;
        if (at < side) {
            x = m + a + at;
            y = m;
            dir = 0;
        } else {
            dir = (at - side) / a;
            x = px - m - a + a * Math.sin(dir);
            y = m + a - a * Math.cos(dir);
        }
        for (int j = 0; j < i; j++) { // решта сторін це та сама, повернута на чверть
            double t = x;
            x = px - y;
            y = t;
        }
        return new double[]{x, y, dir + i * Math.PI / 2};
    }

    /** Гірлянда: ліхтарики по колу загоряються через один. */
    private static void bulbs(Graphics2D g, int px, int k) {
        int[] c = {0xFF4B45, 0xFFD23F, 0x4AA8FF, 0x62E06A, 0xFF7BD0};
        int n = 15;
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n, r = px / 2.0 * .925 / Math.max(Math.abs(Math.cos(a)), Math.abs(Math.sin(a)));
            r = Math.min(r, px / 2.0 * 1.2); // у круглому кутку ближче до середини
            double on = .5 + .5 * Math.sin(2 * Math.PI * (k / (double) STEPS * 2 + i % 3 / 3.0)), s = px * .085, x = px / 2.0 + r * Math.cos(a), y = px / 2.0 + r * Math.sin(a);
            Color b = c(c[i % c.length]);
            g.setColor(new Color(b.getRed(), b.getGreen(), b.getBlue(), (int) (110 * on)));
            g.fill(new java.awt.geom.Ellipse2D.Double(x - s, y - s, 2 * s, 2 * s));
            double d = .35 + .65 * on;
            g.setColor(new Color((int) (b.getRed() * d), (int) (b.getGreen() * d), (int) (b.getBlue() * d)));
            g.fill(new java.awt.geom.Ellipse2D.Double(x - s * .62, y - s * .62, s * 1.24, s * 1.24));
        }
    }

    /** Колір з переходу {@code c} за часткою {@code v}. */
    private static int ramp(double v, int... c) {
        double at = Math.max(0, Math.min(.9999, v)) * (c.length - 1);
        int i = (int) at;
        double f = at - i;
        int out = 0;
        for (int s = 16; s >= 0; s -= 8) out |= (int) (((c[i] >> s) & 255) * (1 - f) + ((c[i + 1] >> s) & 255) * f) << s;
        return out;
    }

    /** Шапка поверх обличчя {@code f} ({@link #face}); вище за {@code top} не вилазить. {@code d}: значок, {@code c}: де рухома просить кадр. */
    static void hat(Graphics2D g, String id, Rectangle2D.Double f, int top, int d, Component c) {
        String[] rows = id == null ? null : HATS.get(id);
        if (rows == null) return;
        String[][] film = HATS_LIVE.get(id);
        if (film != null && c != null && d >= SMALL) {
            rows = film[(int) (Alive.now() / HAT_MS % film.length)];
            int side = (int) Math.ceil(f.width / 8) + 1;
            Alive.ask(c, (int) Math.floor(f.x) - side, top, (int) Math.ceil(f.width) + 2 * side, (int) Math.ceil(f.y + f.height * .4) - top);
        }
        // 22.12.2026 (гаммер: «Їх треба трішки підняти»): піксель шапки як піксель скіна, і вона сідає на півтора верхні ряди
        // волосся. Раніше п'ять рядів шапки не влазили над обличчям, і вона з'їжджала на очі
        double unit = f.width / 8, low = f.y + unit * 1.5;
        if (id.equals(FLAG)) {
            fine(g, id, rows, f.x - unit * 1.25, Math.max(top, low - FLAG_UP * unit / 2), unit / 2);
            return;
        }
        if (id.equals(SAGE)) { // криси лягають на волосся, як у звичайних шапок
            fine(g, id, rows, f.x - unit, Math.max(top, low - SAGE_H * unit / 3), unit / 3);
            return;
        }
        pixels(g, rows, f.x - unit, Math.max(top, low - rows.length * unit), unit);
    }

    // ------------------------------------------------------------------ кольори

    private static boolean dark() {
        Color bg = LookTheme.palette().bg;
        return bg.getRed() + bg.getGreen() + bg.getBlue() < 384;
    }

    static Color nick(String id) {
        Color[] c = id == null ? null : NICKS.get(id);
        return c == null ? null : c[dark() ? 0 : 1];
    }

    /** Колір бульбашки автора з такими значками або {@code usual}. Текст на кольоровій завжди білий. */
    static Color bubble(List<String> badges, Color usual) {
        return bubble(Cosmetics.of(badges, Cosmetics.BUBBLE), usual);
    }

    static Color bubble(String id, Color usual) {
        Color c = id == null ? null : BUBBLES.get(id);
        return c == null ? usual : c;
    }

    // ------------------------------------------------------------------ фон і плащ

    /** Фон сторінки зразком (плитка, приміряння) на {@code w} x {@code h}; широкий показує всю сцену. {@code c}: де просити наступний кадр. */
    static void back(Graphics2D g, String id, int w, int h, Component c) {
        if (Scenes.has(id == null ? "" : id)) {
            Scenes.paint(g, id, w, h, 0, 0, Alive.now());
            if (c != null) Alive.ask(c, 0, 0, c.getWidth(), c.getHeight());
        } else {
            back(g, id, w, h, null, c);
        }
    }

    /**
     * Фон сторінки: згори колір, донизу тане в тло вікна; дрібні пікселі завжди на тих самих місцях, у рухомих падають чи
     * летять угору. {@code busy}: де на сторінці картки й написи, там пікселів немає, щоб не заважали читати.
     */
    static void back(Graphics2D g, String id, int w, int h, List<Rectangle> busy, Component on) {
        Color[] c = id == null ? null : BACKS.get(id);
        if (c == null || w <= 0 || h <= 0) return;
        if (LookTheme.palette().text.getRed() < 128) {
            // світла тема: темний напис на темному фоні не читається, тому той самий колір, але блідий
            c = new Color[]{pale(c[0], .72), pale(c[1], .72), pale(c[2], .1), pale(c[3], .1)};
        }
        Paint old = g.getPaint();
        g.setPaint(new LinearGradientPaint(0, 0, 0, h, new float[]{0f, .5f, 1f}, new Color[]{DockUi.alpha(c[0], 235), DockUi.alpha(c[1], 150), DockUi.alpha(c[1], 0)}));
        g.fillRect(0, 0, w, h);
        g.setPaint(old);
        Random r = new Random(id.hashCode());
        if (flies(id)) {
            fly(g, id, w, h, busy, c, r, Alive.now() / 1000.0);
            if (on != null) Alive.ask(on, 0, 0, on.getWidth(), Math.min(on.getHeight(), h));
            return;
        }
        int n = Math.max(8, w * h / 5200);
        for (int i = 0; i < n; i++) {
            double fall = r.nextDouble();
            int size = 2 + r.nextInt(3), px = (int) (r.nextDouble() * w), py = (int) (fall * h * .9);
            g.setColor(DockUi.alpha(r.nextInt(4) == 0 ? c[3] : c[2], (int) ((1 - fall) * (90 + r.nextInt(120)))));
            if (!hits(busy, px, py, size)) g.fillRect(px, py, size, size);
        }
    }

    private static boolean hits(List<Rectangle> busy, int x, int y, int size) {
        if (busy != null) for (Rectangle r : busy) if (r.intersects(x, y, size, size)) return true;
        return false;
    }

    /** Фон рухається: малюнок залежить від {@link Alive#now}. */
    static boolean flies(String id) {
        return id.startsWith("bg_");
    }

    /** Рухомі пікселі фону: сніг, іскри, зорі. {@code t}: секунди. */
    private static void fly(Graphics2D g, String id, int w, int h, List<Rectangle> busy, Color[] c, Random r, double t) {
        boolean snow = id.equals("bg_snow"), sparks = id.equals("bg_sparks") || id.equals("bg_bluesparks") || id.equals("bg_darksparks");
        int n = Math.max(14, w * h / (snow ? 2600 : 3400));
        for (int i = 0; i < n; i++) {
            double x0 = r.nextDouble(), y0 = r.nextDouble(), v = r.nextDouble(), z = r.nextDouble();
            int size = 2 + (int) (z * 3), px, py;
            double a;
            if (snow) {
                double q = (y0 + t * (.05 + .07 * v)) % 1;
                px = (int) (x0 * w + Math.sin(t * (.6 + v) + i) * 9);
                py = (int) (q * h * .95) - size;
                a = 1 - q * q;
            } else if (sparks) {
                double q = (y0 + t * (.07 + .12 * v)) % 1;
                px = (int) (x0 * w + Math.sin(t * (1 + v) + i) * 12);
                py = (int) ((1 - q) * h * .92);
                a = (1 - q) * q * 4 * (.6 + .4 * Math.sin(t * 7 + i));
                a *= 1 - py / (double) h * .5;
            } else {
                px = (int) (x0 * w);
                py = (int) (y0 * h * .85);
                a = (1 - y0) * (.45 + .55 * Math.sin(t * (.8 + 1.6 * v) + i * 2));
            }
            if (a <= .03 || hits(busy, px, py, size)) continue;
            g.setColor(DockUi.alpha(i % 4 == 0 ? c[3] : c[2], (int) (Math.min(1, a) * (120 + 120 * z))));
            g.fillRect(px, py, size, size);
        }
        if (snow || sparks) return;
        for (int k = 0; k < 2; k++) { // падають зорі: одна за одною, щоразу в іншому місці
            double period = 3.4 + k * 1.7, turn = Math.floor(t / period), q = (t - turn * period) / 1.1;
            if (q > 1) continue;
            Random s = new Random((long) (turn * 31 + k));
            double x0 = s.nextDouble() * w * .9, y0 = s.nextDouble() * h * .3, far = Math.min(w, 420) * .6;
            for (int i = 0; i < 16; i++) {
                double d = q * far - i * 5;
                if (d < 0) break;
                int px = (int) (x0 + d), py = (int) (y0 + d * .45), size = i < 4 ? 4 : i < 9 ? 3 : 2;
                if (hits(busy, px, py, size)) continue;
                g.setColor(DockUi.alpha(c[2], (int) (255 * (1 - i / 16.0) * (1 - q * .7))));
                g.fillRect(px, py, size, size);
            }
        }
    }

    private static Color pale(Color c, double k) {
        return new Color((int) (c.getRed() + (255 - c.getRed()) * k), (int) (c.getGreen() + (255 - c.getGreen()) * k), (int) (c.getBlue() + (255 - c.getBlue()) * k));
    }

    /** Плащ (10x16 пікселів) заввишки {@code h}. */
    static void cape(Graphics2D g, String id, int x, int y, int h) {
        String[] rows = id == null ? null : CAPES.get(id);
        if (rows != null) pixels(g, rows, x, y, h / 16.0);
    }

    /** Плащ на розгортці, як у грі ({@link SkinModel}: 64 пікселі в ряду): зовні малюнок, зсередини і з боків колір краю. Невідомий: null. */
    static int[] capeSkin(String id) {
        String[] rows = id == null ? null : CAPES.get(id);
        if (rows == null) return null;
        int[] p = new int[SkinModel.N];
        for (int y = 0; y < 17; y++) {
            String r = rows[Math.max(0, y - 1)];
            for (int x = 0; x < 22; x++) p[y * SkinModel.S + x] = INK.get(r.charAt(y > 0 && x >= 1 && x <= 10 ? x - 1 : 0)).getRGB();
        }
        for (int x = 11; x < 21; x++) p[x] = INK.get(rows[15].charAt(x - 11)).getRGB(); // низ
        return p;
    }

    /** Плащ окремим значком (сторінка гравця): з тінню праворуч і застібкою, щоб читався плащем, а не прапорцем. */
    static Icon cape(final String id, final int h) {
        final int w = Math.round(h * 10 / 16f);
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(new Color(0, 0, 0, 70));
                g.fillRoundRect(x + 3, y + 4, w, h, 6, 6);
                cape(g, id, x, y, h);
                g.setPaint(new GradientPaint(x, y, new Color(255, 255, 255, 34), x + w, y, new Color(0, 0, 0, 70)));
                g.fillRect(x, y, w, h);
                int u = Math.max(2, h / 16);
                g.setColor(new Color(0xE3B341));
                g.fillRect(x, y, 2 * u, u);
                g.fillRect(x + w - 2 * u, y, 2 * u, u);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return w + 3;
            }

            @Override
            public int getIconHeight() {
                return h + 4;
            }
        };
    }
}
