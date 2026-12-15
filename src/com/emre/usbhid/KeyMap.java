package com.emre.usbhid;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Karakter -> USB HID klavye kodu eşlemesi.
 * Bilgisayar tarafında hangi klavye düzeni seçiliyse aynısı seçilmeli,
 * çünkü HID sadece "tuş konumu" gönderir; harfi bilgisayardaki düzen belirler.
 */
public class KeyMap {
    public static final int MOD_SHIFT = 0x02;
    public static final int MOD_ALTGR = 0x40; // Sağ Alt

    public static final int KEY_ENTER = 0x28;
    public static final int KEY_SPACE = 0x2C;

    public static class Stroke {
        public final int mod, key;
        public final Stroke next; // ölü tuşsa ardından basılacak tuş (boşluk ya da harf), değilse null
        Stroke(int mod, int key, Stroke next) { this.mod = mod; this.key = key; this.next = next; }
    }

    private static final Stroke SPACE = new Stroke(0, KEY_SPACE, null);

    private final Map<Character, Stroke> map = new HashMap<>();
    private final Map<Character, Stroke> deadKeys = new HashMap<>(); // birleşen işaret -> ölü tuş
    private final Map<Integer, Character> legends = new HashMap<>(); // mod<<8|tuş -> tuş üstü yazısı
    private boolean altGr;
    public final String name;

    private KeyMap(String name) { this.name = name; }

    private void put(char c, int mod, int key) {
        map.put(c, new Stroke(mod, key, null));
        legend(c, mod, key);
    }

    private void dead(char c, int mod, int key) {
        map.put(c, new Stroke(mod, key, SPACE));
        int i = SPACING.indexOf(c);
        if (i >= 0) deadKeys.put(COMBINING.charAt(i), new Stroke(mod, key, null));
        legend(c, mod, key);
    }

    private void legend(char c, int mod, int key) {
        legends.put(mod << 8 | key, c);
        if ((mod & MOD_ALTGR) != 0) altGr = true;
    }

    /** Karakteri yazan vuruş; aksanlı harf doğrudan yoksa ölü tuş + harf (ê = ^ sonra e). */
    public Stroke get(char c) {
        Stroke st = map.get(c);
        if (st != null || c < 0x80) return st;
        String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        if (d.length() != 2) return null;
        Stroke dk = deadKeys.get(d.charAt(1)), base = map.get(d.charAt(0));
        return dk == null || base == null || base.next != null ? null : new Stroke(dk.mod, dk.key, base);
    }

    /** Tuşun verilen Shift/AltGr durumundaki yazısı; yoksa null. */
    public String legend(int key, boolean shift, boolean alt) {
        int m = (shift ? MOD_SHIFT : 0) | (alt && altGr ? MOD_ALTGR : 0);
        Character c = legends.get(m << 8 | key);
        if (c == null) return null;
        int t = Character.getType(c);
        boolean mark = t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK || t == Character.ENCLOSING_MARK;
        return mark ? "\u25CC" + c : String.valueOf(c);
    }

    public boolean has(int key) { return legends.containsKey(key) || legends.containsKey(MOD_SHIFT << 8 | key); }

    // ---------- düzen listesi (res/raw/layouts.txt, tools/gen_layouts.py üretir) ----------

    // Ölü tuşların birleşen işaretleri ve boşlukla verdikleri karakterler (aynı sırada)
    private static final String COMBINING = "\u0300\u0301\u0302\u0303\u0304\u0306\u0307\u0308\u030A\u030B\u030C\u0327\u0328";
    private static final String SPACING = "`\u00B4^~\u00AF\u02D8\u02D9\u00A8\u00B0\u02DD\u02C7\u00B8\u02DB";

    public static final class Info {
        public final String id, lang, title;
        final String data;
        Info(String id, String lang, String title, String data) { this.id = id; this.lang = lang; this.title = title; this.data = data; }

        /** Türkçe arayüzde dilin Türkçe adı da gösterilir (aramada da bulunur). */
        public String label() {
            if (!L.tr || lang.isEmpty()) return title;
            String two = iso2().get(lang);
            String n = new Locale(two == null ? lang : two).getDisplayLanguage(new Locale("tr"));
            return n.isEmpty() || n.equals(lang) || n.equals(two) ? title : n + " \u2014 " + title;
        }

        public String shortName() {
            if (id.equals("tr")) return "TR-Q";
            return id.replace("(", " ").replace(")", "").toUpperCase(Locale.ROOT);
        }
    }

    private static Map<String, String> iso2; // "deu" -> "de"

    private static synchronized Map<String, String> iso2() {
        if (iso2 == null) {
            Map<String, String> m = new HashMap<>();
            for (String l : Locale.getISOLanguages()) {
                try { m.put(new Locale(l).getISO3Language(), l); } catch (java.util.MissingResourceException ignored) {}
            }
            iso2 = m;
        }
        return iso2;
    }

    private static List<Info> infos = new ArrayList<>();
    private static KeyMap cached;
    private static String cachedId;

    public static synchronized void load(InputStream in) throws IOException {
        if (!infos.isEmpty()) { in.close(); return; }
        List<Info> l = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            for (String s; (s = r.readLine()) != null; ) {
                String[] p = s.split("\t");
                if (p.length != 4) continue;
                Info i = new Info(p[0], p[1], p[2], p[3]);
                // En çok kullanılanlar üstte
                if (i.id.equals("us")) l.add(0, i);
                else if (i.id.equals("tr")) l.add(Math.min(1, l.size()), i);
                else if (i.id.equals("tr(f)")) l.add(Math.min(2, l.size()), i);
                else l.add(i);
            }
        }
        infos = l;
    }

    public static synchronized List<Info> list() { return infos; }

    public static synchronized Info info(String id) {
        for (Info i : infos) if (i.id.equals(id)) return i;
        return null;
    }

    /** Düzen kimliğine göre harita ("us", "tr", "de", "fr(bepo)" …); bilinmiyorsa US. */
    public static synchronized KeyMap byId(String id) {
        if (id.equals(cachedId)) return cached;
        Info i = info(id);
        KeyMap m = id.equals("tr") ? trQ() : id.equals("us") || i == null ? us() : parse(i);
        cached = m;
        cachedId = id;
        return m;
    }

    private static KeyMap parse(Info info) {
        KeyMap m = new KeyMap(info.shortName());
        m.put('\n', 0, KEY_ENTER);
        m.put('\t', 0, 0x2B);
        m.put(' ', 0, KEY_SPACE);
        int[] mods = {0, MOD_SHIFT, MOD_ALTGR, MOD_ALTGR | MOD_SHIFT};
        String[] keys = info.data.split(";");
        // Önce kolay seviyeler: aynı karakter birkaç yerdeyse en az değiştirici isteyen kazanır
        for (int lv = 0; lv < 4; lv++) {
            for (String k : keys) {
                int c = k.indexOf(':');
                int code = Integer.parseInt(k.substring(0, c), 16);
                String[] v = k.substring(c + 1).split(",");
                if (lv >= v.length || v[lv].isEmpty()) continue;
                String x = v[lv];
                if (x.charAt(0) != 'd' || x.length() != 4) {
                    char ch = (char) Integer.parseInt(x, 16);
                    Stroke old = m.map.get(ch);
                    // XKB, AltGr+harfe Windows'ta olmayan işaretler de koyar (AltGr+Q = @): rakam/işaret tuşu tercih edilir
                    boolean better = old != null && old.mod == mods[lv] && lv >= 2 && old.key < 0x1E && code >= 0x1E;
                    if (old == null || better) m.map.put(ch, new Stroke(mods[lv], code, null));
                    m.legend(ch, mods[lv], code);
                } else {
                    char mark = (char) Integer.parseInt(x.substring(1), 16);
                    if (!m.deadKeys.containsKey(mark)) m.deadKeys.put(mark, new Stroke(mods[lv], code, null));
                    int si = COMBINING.indexOf(mark);
                    m.legend(si >= 0 ? SPACING.charAt(si) : mark, mods[lv], code);
                }
            }
        }
        for (int i = 0; i < COMBINING.length(); i++) m.deadFallback(COMBINING.charAt(i), SPACING.charAt(i));
        m.deadFallback('\u0301', '\''); // US-International: ´ ve ¨ tuşları boşlukla ' ve " verir
        m.deadFallback('\u0308', '"');
        return m;
    }

    private void deadFallback(char mark, char c) {
        Stroke d = deadKeys.get(mark);
        if (d == null) return;
        Stroke direct = map.get(c);
        // AltGr'li doğrudan tuş yerine AltGr'siz ölü tuş + boşluk (US-International'da ' gibi)
        if (direct == null || (direct.next == null && (direct.mod & MOD_ALTGR) != 0 && (d.mod & MOD_ALTGR) == 0)) map.put(c, new Stroke(d.mod, d.key, SPACE));
    }

    private void common() {
        for (int i = 0; i < 9; i++) put((char) ('1' + i), 0, 0x1E + i);
        put('0', 0, 0x27);
        put('\n', 0, KEY_ENTER);
        put('\t', 0, 0x2B);
        put(' ', 0, KEY_SPACE);
    }

    private void letters() {
        for (int i = 0; i < 26; i++) {
            put((char) ('a' + i), 0, 0x04 + i);
            put((char) ('A' + i), MOD_SHIFT, 0x04 + i);
        }
    }

    public static KeyMap us() {
        KeyMap m = new KeyMap("US");
        m.common();
        m.letters();
        String shifted = "!@#$%^&*()";
        for (int i = 0; i < 10; i++) m.put(shifted.charAt(i), MOD_SHIFT, i == 9 ? 0x27 : 0x1E + i);
        m.put('-', 0, 0x2D); m.put('_', MOD_SHIFT, 0x2D);
        m.put('=', 0, 0x2E); m.put('+', MOD_SHIFT, 0x2E);
        m.put('[', 0, 0x2F); m.put('{', MOD_SHIFT, 0x2F);
        m.put(']', 0, 0x30); m.put('}', MOD_SHIFT, 0x30);
        m.put('\\', 0, 0x31); m.put('|', MOD_SHIFT, 0x31);
        m.put(';', 0, 0x33); m.put(':', MOD_SHIFT, 0x33);
        m.put('\'', 0, 0x34); m.put('"', MOD_SHIFT, 0x34);
        m.put('`', 0, 0x35); m.put('~', MOD_SHIFT, 0x35);
        m.put(',', 0, 0x36); m.put('<', MOD_SHIFT, 0x36);
        m.put('.', 0, 0x37); m.put('>', MOD_SHIFT, 0x37);
        m.put('/', 0, 0x38); m.put('?', MOD_SHIFT, 0x38);
        return m;
    }

    /** Windows / Linux "Türkçe Q" düzeni. */
    public static KeyMap trQ() {
        KeyMap m = new KeyMap("TR-Q");
        m.common();
        m.letters();
        // i / ı / İ / I
        m.put('ı', 0, 0x0C);          m.put('I', MOD_SHIFT, 0x0C);
        m.put('i', 0, 0x34);          m.put('İ', MOD_SHIFT, 0x34);
        m.put('ğ', 0, 0x2F);          m.put('Ğ', MOD_SHIFT, 0x2F);
        m.put('ü', 0, 0x30);          m.put('Ü', MOD_SHIFT, 0x30);
        m.put('ş', 0, 0x33);          m.put('Ş', MOD_SHIFT, 0x33);
        m.put('ö', 0, 0x36);          m.put('Ö', MOD_SHIFT, 0x36);
        m.put('ç', 0, 0x37);          m.put('Ç', MOD_SHIFT, 0x37);
        m.put('.', 0, 0x38);          m.put(':', MOD_SHIFT, 0x38);
        m.put(',', 0, 0x31);          m.put(';', MOD_SHIFT, 0x31);
        m.put('<', 0, 0x64);          m.put('>', MOD_SHIFT, 0x64);
        m.put('"', 0, 0x35);          m.put('é', MOD_SHIFT, 0x35);
        m.put('*', 0, 0x2D);          m.put('?', MOD_SHIFT, 0x2D);
        m.put('-', 0, 0x2E);          m.put('_', MOD_SHIFT, 0x2E);
        // Shift + rakamlar
        m.put('!', MOD_SHIFT, 0x1E);
        m.put('\'', MOD_SHIFT, 0x1F);
        m.dead('^', MOD_SHIFT, 0x20);
        m.put('+', MOD_SHIFT, 0x21);
        m.put('%', MOD_SHIFT, 0x22);
        m.put('&', MOD_SHIFT, 0x23);
        m.put('/', MOD_SHIFT, 0x24);
        m.put('(', MOD_SHIFT, 0x25);
        m.put(')', MOD_SHIFT, 0x26);
        m.put('=', MOD_SHIFT, 0x27);
        // AltGr
        m.put('£', MOD_ALTGR, 0x1F);
        m.put('#', MOD_ALTGR, 0x20);
        m.put('$', MOD_ALTGR, 0x21);
        m.put('½', MOD_ALTGR, 0x22);
        m.put('{', MOD_ALTGR, 0x24);
        m.put('[', MOD_ALTGR, 0x25);
        m.put(']', MOD_ALTGR, 0x26);
        m.put('}', MOD_ALTGR, 0x27);
        m.put('\\', MOD_ALTGR, 0x2D);
        m.put('|', MOD_ALTGR, 0x2E);
        m.put('@', MOD_ALTGR, 0x14);  // AltGr+Q
        m.put('€', MOD_ALTGR, 0x08);  // AltGr+E
        m.put('æ', MOD_ALTGR, 0x04);
        m.put('ß', MOD_ALTGR, 0x16);
        m.dead('¨', MOD_ALTGR, 0x2F);
        m.dead('~', MOD_ALTGR, 0x30);
        m.dead('´', MOD_ALTGR, 0x33);
        m.dead('`', MOD_ALTGR, 0x31);
        return m;
    }

    /** Klavyede olmayan yaygın karakterleri benzerine çevirir. */
    public static String normalize(String s, boolean asciiOnly) {
        s = s.replace("\r\n", "\n").replace('\r', '\n')
             .replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
             .replace('“', '"').replace('”', '"').replace('„', '"')
             .replace('‘', '\'').replace('’', '\'').replace('‚', '\'')
             .replace('–', '-').replace('—', '-').replace('−', '-')
             .replace("…", "...").replace("​", "").replace("﻿", "");
        if (asciiOnly) {
            s = s.replace('ı', 'i').replace('İ', 'I').replace('ğ', 'g').replace('Ğ', 'G')
                 .replace('ş', 's').replace('Ş', 'S').replace('ç', 'c').replace('Ç', 'C')
                 .replace('ö', 'o').replace('Ö', 'O').replace('ü', 'u').replace('Ü', 'U');
        }
        return s;
    }
}
