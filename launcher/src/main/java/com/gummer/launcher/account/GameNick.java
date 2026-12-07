package com.gummer.launcher.account;

/**
 * 07.12.2026 (тікет #294): нік, який приймає сама гра. Нові версії Minecraft (1.18.2-26.3 точно, 1.17.1 і старіші ні) при
 * вході у свій світ чи на сервер перевіряють нік: до 16 символів, без пробілів і без символів поза ASCII. З кирилицею гра
 * пише «Invalid characters in username» і не пускає навіть в одиночну гру. Старі версії (StalDayZ 1.16.5) такий нік
 * приймають, тому наявний акаунт лаунчер не чіпає, а коли гра справді відмовила, пропонує додати поруч інший.
 */
public final class GameNick {

    /** Рядок лога гри, коли нік не пройшов перевірку. */
    public static final String REJECTED = "Invalid characters in username";

    private GameNick() {
    }

    /** Те саме правило, що в грі: 1-16 символів, кожен від «!» до «~». */
    public static boolean gameSafe(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= 32 || c >= 127) return false;
        }
        return true;
    }

    /** Новий офлайн-нік: 3-16 символів, які приймає гра. */
    public static boolean validNew(String name) {
        return name != null && name.length() >= 3 && gameSafe(name);
    }

    private static final String CYR = "абвгґдеєжзиіїйклмнопрстуфхцчшщьюяёэъы";
    private static final String[] LAT = {"a", "b", "v", "h", "g", "d", "e", "ye", "zh", "z", "y", "i", "yi", "y", "k", "l", "m",
            "n", "o", "p", "r", "s", "t", "u", "f", "kh", "ts", "ch", "sh", "shch", "", "yu", "ya", "yo", "e", "", "y"};

    /** Підказка нового ніка: кирилиця латиницею, решта недозволених символів прибрана; null, якщо нічого не лишилось. */
    public static String suggest(String name) {
        if (name == null) return null;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            int k = CYR.indexOf(Character.toLowerCase(c));
            if (k >= 0) {
                String t = LAT[k];
                if (!t.isEmpty() && Character.isUpperCase(c)) t = Character.toUpperCase(t.charAt(0)) + t.substring(1);
                b.append(t);
            } else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') {
                b.append(c);
            } else if (c == ' ' || c == '-') {
                b.append('_');
            }
        }
        String s = b.length() > 16 ? b.substring(0, 16) : b.toString();
        return s.length() >= 3 ? s : null;
    }
}
