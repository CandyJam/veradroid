package com.veradroid.ime;

/**
 * Romaji → kana for the かな mode (docs/i18n.md): Hepburn and kunrei spellings, "nn" / "n'" / final n → ん,
 * doubled consonants → っ, x / l + vowel → small kana, '-' → ー. No kanji conversion (that needs a large dictionary).
 * Plain Java, no Android: tests-jvm/KanaTest.
 */
final class Kana {
    private Kana() { }

    private static final String[][] T = {
        // three letters first
        { "kya", "きゃ" }, { "kyu", "きゅ" }, { "kyo", "きょ" }, { "gya", "ぎゃ" }, { "gyu", "ぎゅ" }, { "gyo", "ぎょ" },
        { "sha", "しゃ" }, { "shi", "し" }, { "shu", "しゅ" }, { "she", "しぇ" }, { "sho", "しょ" },
        { "sya", "しゃ" }, { "syu", "しゅ" }, { "syo", "しょ" }, { "zya", "じゃ" }, { "zyu", "じゅ" }, { "zyo", "じょ" },
        { "jya", "じゃ" }, { "jyu", "じゅ" }, { "jyo", "じょ" },
        { "cha", "ちゃ" }, { "chi", "ち" }, { "chu", "ちゅ" }, { "che", "ちぇ" }, { "cho", "ちょ" },
        { "tya", "ちゃ" }, { "tyu", "ちゅ" }, { "tyo", "ちょ" }, { "tsu", "つ" }, { "dya", "ぢゃ" }, { "dyu", "ぢゅ" }, { "dyo", "ぢょ" },
        { "nya", "にゃ" }, { "nyu", "にゅ" }, { "nyo", "にょ" }, { "hya", "ひゃ" }, { "hyu", "ひゅ" }, { "hyo", "ひょ" },
        { "bya", "びゃ" }, { "byu", "びゅ" }, { "byo", "びょ" }, { "pya", "ぴゃ" }, { "pyu", "ぴゅ" }, { "pyo", "ぴょ" },
        { "mya", "みゃ" }, { "myu", "みゅ" }, { "myo", "みょ" }, { "rya", "りゃ" }, { "ryu", "りゅ" }, { "ryo", "りょ" },
        { "thi", "てぃ" }, { "dhi", "でぃ" }, { "xtu", "っ" }, { "ltu", "っ" }, { "xya", "ゃ" }, { "xyu", "ゅ" }, { "xyo", "ょ" },
        { "lya", "ゃ" }, { "lyu", "ゅ" }, { "lyo", "ょ" }, { "xwa", "ゎ" }, { "lwa", "ゎ" },
        // two letters
        { "ka", "か" }, { "ki", "き" }, { "ku", "く" }, { "ke", "け" }, { "ko", "こ" },
        { "ga", "が" }, { "gi", "ぎ" }, { "gu", "ぐ" }, { "ge", "げ" }, { "go", "ご" },
        { "sa", "さ" }, { "si", "し" }, { "su", "す" }, { "se", "せ" }, { "so", "そ" },
        { "za", "ざ" }, { "zi", "じ" }, { "zu", "ず" }, { "ze", "ぜ" }, { "zo", "ぞ" },
        { "ja", "じゃ" }, { "ji", "じ" }, { "ju", "じゅ" }, { "je", "じぇ" }, { "jo", "じょ" },
        { "ta", "た" }, { "ti", "ち" }, { "tu", "つ" }, { "te", "て" }, { "to", "と" },
        { "da", "だ" }, { "di", "ぢ" }, { "du", "づ" }, { "de", "で" }, { "do", "ど" },
        { "na", "な" }, { "ni", "に" }, { "nu", "ぬ" }, { "ne", "ね" }, { "no", "の" },
        { "ha", "は" }, { "hi", "ひ" }, { "hu", "ふ" }, { "he", "へ" }, { "ho", "ほ" },
        { "fa", "ふぁ" }, { "fi", "ふぃ" }, { "fu", "ふ" }, { "fe", "ふぇ" }, { "fo", "ふぉ" },
        { "ba", "ば" }, { "bi", "び" }, { "bu", "ぶ" }, { "be", "べ" }, { "bo", "ぼ" },
        { "pa", "ぱ" }, { "pi", "ぴ" }, { "pu", "ぷ" }, { "pe", "ぺ" }, { "po", "ぽ" },
        { "ma", "ま" }, { "mi", "み" }, { "mu", "む" }, { "me", "め" }, { "mo", "も" },
        { "ya", "や" }, { "yu", "ゆ" }, { "yo", "よ" },
        { "ra", "ら" }, { "ri", "り" }, { "ru", "る" }, { "re", "れ" }, { "ro", "ろ" },
        { "la", "ら" }, { "li", "り" }, { "lu", "る" }, { "le", "れ" }, { "lo", "ろ" },
        { "wa", "わ" }, { "wo", "を" }, { "wi", "うぃ" }, { "we", "うぇ" },
        { "va", "ゔぁ" }, { "vi", "ゔぃ" }, { "vu", "ゔ" }, { "ve", "ゔぇ" }, { "vo", "ゔぉ" },
        { "xa", "ぁ" }, { "xi", "ぃ" }, { "xu", "ぅ" }, { "xe", "ぇ" }, { "xo", "ぉ" },
        { "nn", "ん" }, { "n'", "ん" },
        // one letter
        { "a", "あ" }, { "i", "い" }, { "u", "う" }, { "e", "え" }, { "o", "お" }, { "-", "ー" }, { "'", "" },
    };

    private static boolean vowel(char c) { return c == 'a' || c == 'i' || c == 'u' || c == 'e' || c == 'o'; }

    /** Hiragana for what is typed so far. done = the user is committing: a final "n" becomes ん, other leftovers stay as letters. */
    static String hiragana(CharSequence in, boolean done) {
        String s = in.toString().toLowerCase(java.util.Locale.US);
        StringBuilder out = new StringBuilder();
        int i = 0;
        outer:
        while (i < s.length()) {
            char c = s.charAt(i);
            // doubled consonant (not n): small っ
            if (i + 1 < s.length() && c == s.charAt(i + 1) && c != 'n' && !vowel(c) && Character.isLetter(c)) {
                out.append('っ'); i++; continue;
            }
            // "nn" + vowel / y (konnichiha, onna): the first n is ん, the second starts the next kana
            if (c == 'n' && i + 2 < s.length() && s.charAt(i + 1) == 'n' && (vowel(s.charAt(i + 2)) || s.charAt(i + 2) == 'y')) {
                out.append('ん'); i++; continue;
            }
            // "tch" (matcha): っ
            if (c == 't' && i + 2 < s.length() && s.charAt(i + 1) == 'c' && s.charAt(i + 2) == 'h') { out.append('っ'); i++; continue; }
            // n before a consonant (not y / n): ん
            if (c == 'n' && i + 1 < s.length()) {
                char d = s.charAt(i + 1);
                if (!vowel(d) && d != 'y' && d != 'n' && d != '\'') { out.append('ん'); i++; continue; }
            }
            for (int len = 3; len >= 1; len--) {
                if (i + len > s.length()) continue;
                String k = s.substring(i, i + len);
                for (String[] e : T) if (e[0].equals(k)) { out.append(e[1]); i += len; continue outer; }
            }
            if (c == 'n' && i + 1 == s.length() && done) { out.append('ん'); i++; continue; }
            out.append(c); i++;   // not (yet) a kana: keep the letter
        }
        return out.toString();
    }

    /** Hiragana → katakana (the letters left over stay). */
    static String katakana(String hira) {
        StringBuilder b = new StringBuilder(hira.length());
        for (int i = 0; i < hira.length(); i++) {
            char c = hira.charAt(i);
            b.append(c >= 'ぁ' && c <= 'ゖ' ? (char) (c + 0x60) : c);
        }
        return b.toString();
    }
}
