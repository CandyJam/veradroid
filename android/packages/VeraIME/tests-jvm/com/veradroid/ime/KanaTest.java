package com.veradroid.ime;

/** Plain-JVM checks of romaji → kana:  java -cp out com.veradroid.ime.KanaTest */
public class KanaTest {
    static int fails;
    static void eq(String in, boolean done, String want) {
        String got = Kana.hiragana(in, done);
        if (!got.equals(want)) { fails++; System.out.println("FAIL " + in + " -> " + got + " (want " + want + ")"); }
    }
    public static void main(String[] a) {
        eq("konnichiha", true, "こんにちは");
        eq("arigatou", true, "ありがとう");
        eq("shinbun", true, "しんぶん");
        eq("kitte", true, "きって");
        eq("matcha", true, "まっちゃ");
        eq("kyouto", true, "きょうと");
        eq("tsukue", true, "つくえ");
        eq("hon", true, "ほん");
        eq("hon", false, "ほn");
        eq("kan'i", true, "かんい");
        eq("kani", true, "かに");
        eq("sya", true, "しゃ");
        eq("ra-men", true, "らーめん");
        eq("fairu", true, "ふぁいる");
        eq("k", false, "k");
        eq("ky", false, "ky");
        eq("xtu", true, "っ");
        eq("nyanko", true, "にゃんこ");
        eq("onna", true, "おんな");
        eq("Tokyo", true, "ときょ");
        String k = Kana.katakana("らーめん");
        if (!k.equals("ラーメン")) { fails++; System.out.println("FAIL katakana " + k); }
        if (!Kana.katakana("ゔぁいおりn").equals("ヴァイオリn")) { fails++; System.out.println("FAIL katakana vu"); }
        System.out.println(fails == 0 ? "KanaTest: ok" : "KanaTest: " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
