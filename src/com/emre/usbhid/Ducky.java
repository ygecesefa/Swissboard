package com.emre.usbhid;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DuckyScript (1.0 + yaygın 3.0 komutları) derleyici ve "metin -> Ducky" çevirici.
 * Ek komut (Switch kumandası):  PAD A | PAD PLUS | PAD UP | PAD A B 120  (son sayı = basılı tutma ms)
 */
public class Ducky {
    public static final int T_TEXT = 0, T_KEY = 1, T_DELAY = 2, T_PAD = 3, T_DEFDELAY = 4;

    public static class Op {
        public int type;
        public String text;
        public boolean ln;
        public int mod, key, ms, buttons, hat = Hid.HAT_NONE;
        public int line;      // script satırı (1'den)
        public String label;  // son "REM satır ..." etiketi (ilerleme göstermek için)
        public int tag;       // metin modunda kaynak satır numarası (devam için)
        Op copy() {
            Op o = new Op();
            o.type = type; o.text = text; o.ln = ln; o.mod = mod; o.key = key; o.ms = ms;
            o.buttons = buttons; o.hat = hat; o.line = line; o.label = label; o.tag = tag;
            return o;
        }
    }

    public static class Program {
        public final List<Op> ops = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();
        public boolean usesPad;
    }

    private static final Map<String, Integer> KEYS = new HashMap<>();
    private static final Map<String, Integer> MODS = new HashMap<>();
    private static final Map<String, Integer> PAD_BTN = new HashMap<>();
    static {
        String[][] k = {
            {"ENTER", "40"}, {"RETURN", "40"}, {"ESC", "41"}, {"ESCAPE", "41"}, {"BACKSPACE", "42"},
            {"TAB", "43"}, {"SPACE", "44"}, {"CAPSLOCK", "57"}, {"PRINTSCREEN", "70"}, {"SCROLLLOCK", "71"},
            {"PAUSE", "72"}, {"BREAK", "72"}, {"INSERT", "73"}, {"HOME", "74"}, {"PAGEUP", "75"},
            {"DELETE", "76"}, {"DEL", "76"}, {"END", "77"}, {"PAGEDOWN", "78"},
            {"RIGHT", "79"}, {"RIGHTARROW", "79"}, {"LEFT", "80"}, {"LEFTARROW", "80"},
            {"DOWN", "81"}, {"DOWNARROW", "81"}, {"UP", "82"}, {"UPARROW", "82"},
            {"NUMLOCK", "83"}, {"KP_ENTER", "88"}, {"NUMPADENTER", "88"}, {"MENU", "101"}, {"APP", "101"},
        };
        for (String[] e : k) KEYS.put(e[0], Integer.parseInt(e[1]));
        for (int i = 1; i <= 12; i++) KEYS.put("F" + i, 0x3A + i - 1);
        MODS.put("CTRL", 0x01); MODS.put("CONTROL", 0x01);
        MODS.put("SHIFT", 0x02);
        MODS.put("ALT", 0x04); MODS.put("OPTION", 0x04);
        MODS.put("GUI", 0x08); MODS.put("WINDOWS", 0x08); MODS.put("WIN", 0x08);
        MODS.put("COMMAND", 0x08); MODS.put("META", 0x08);
        MODS.put("ALTGR", 0x40); MODS.put("RALT", 0x40);
        String[][] p = {
            {"A", "4"}, {"B", "2"}, {"X", "8"}, {"Y", "1"}, {"L", "16"}, {"R", "32"}, {"ZL", "64"}, {"ZR", "128"},
            {"MINUS", "256"}, {"-", "256"}, {"PLUS", "512"}, {"+", "512"},
            {"LSTICK", "1024"}, {"RSTICK", "2048"}, {"HOME", "4096"}, {"CAPTURE", "8192"},
        };
        for (String[] e : p) PAD_BTN.put(e[0], Integer.parseInt(e[1]));
    }

    private static final Pattern TAG = Pattern.compile("^(?:satır|parça|line|part) (\\d+)");

    private static int hat(boolean up, boolean down, boolean left, boolean right) {
        if (up && right) return 1;
        if (down && right) return 3;
        if (down && left) return 5;
        if (up && left) return 7;
        if (up) return 0;
        if (right) return 2;
        if (down) return 4;
        if (left) return 6;
        return Hid.HAT_NONE;
    }

    public static Program compile(String script, KeyMap map, int defaultPadHold) {
        Program prog = new Program();
        String[] lines = script.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        String label = null;
        int tag = 0;
        Op last = null;
        for (int i = 0; i < lines.length; i++) {
            int ln = i + 1;
            String raw = lines[i];
            String line = raw.replaceFirst("^\\s+", "");
            if (line.isEmpty()) continue;
            int sp = line.indexOf(' ');
            String cmd = (sp < 0 ? line : line.substring(0, sp)).toUpperCase(Locale.ROOT);
            String arg = sp < 0 ? "" : line.substring(sp + 1);
            Op op = new Op();
            op.line = ln;
            try {
                switch (cmd) {
                    case "REM":
                    case "//":
                        if (arg.startsWith("satır") || arg.startsWith("parça") || arg.startsWith("line") || arg.startsWith("part") || arg.startsWith("⏬")) label = arg.trim();
                        Matcher m = TAG.matcher(arg.trim());
                        if (m.find()) tag = Integer.parseInt(m.group(1));
                        continue;
                    case "STRING":
                    case "STRINGLN":
                        op.type = T_TEXT;
                        op.text = arg;
                        op.ln = cmd.equals("STRINGLN");
                        break;
                    case "DELAY":
                    case "SLEEP":
                        op.type = T_DELAY;
                        op.ms = Integer.parseInt(arg.trim());
                        break;
                    case "DEFAULTDELAY":
                    case "DEFAULT_DELAY":
                        op.type = T_DEFDELAY;
                        op.ms = Integer.parseInt(arg.trim());
                        break;
                    case "REPEAT":
                    case "REPLAY": {
                        if (last == null) throw new IllegalArgumentException(L.t("no command before REPEAT", "REPEAT'ten önce komut yok"));
                        int n = Integer.parseInt(arg.trim());
                        for (int r = 0; r < n; r++) {
                            Op c = last.copy();
                            c.line = ln;
                            prog.ops.add(c);
                        }
                        continue;
                    }
                    case "PAD": {
                        op.type = T_PAD;
                        op.ms = defaultPadHold;
                        boolean u = false, d = false, l = false, r = false;
                        for (String t : arg.trim().split("\\s+")) {
                            if (t.isEmpty()) continue;
                            String T = t.toUpperCase(Locale.ROOT);
                            if (T.matches("\\d+")) { op.ms = Integer.parseInt(T); continue; }
                            switch (T) {
                                case "UP": case "DUP": u = true; continue;
                                case "DOWN": case "DDOWN": d = true; continue;
                                case "LEFT": case "DLEFT": l = true; continue;
                                case "RIGHT": case "DRIGHT": r = true; continue;
                            }
                            Integer b = PAD_BTN.get(T);
                            if (b == null) throw new IllegalArgumentException(L.t("unknown controller button: ", "bilinmeyen kumanda tuşu: ") + t);
                            op.buttons |= b;
                        }
                        op.hat = hat(u, d, l, r);
                        if (op.buttons == 0 && op.hat == Hid.HAT_NONE)
                            throw new IllegalArgumentException(L.t("PAD needs a button (e.g. PAD A)", "PAD için tuş yazılmamış (ör. PAD A)"));
                        prog.usesPad = true;
                        break;
                    }
                    default: {
                        // Tuş kombinasyonu: "CTRL ALT DELETE", "GUI r", "CTRL-SHIFT-ESC", "ENTER"
                        op.type = T_KEY;
                        List<String> toks = new ArrayList<>();
                        for (String t : line.trim().split("\\s+")) {
                            if (t.length() > 1 && t.contains("-")) {
                                for (String x : t.split("-")) if (!x.isEmpty()) toks.add(x);
                            } else toks.add(t);
                        }
                        for (String t : toks) {
                            String T = t.toUpperCase(Locale.ROOT);
                            Integer md = MODS.get(T);
                            if (md != null) { op.mod |= md; continue; }
                            Integer k = KEYS.get(T);
                            if (k != null) { setKey(op, k, t); continue; }
                            if (t.length() == 1) {
                                char c = t.charAt(0);
                                KeyMap.Stroke st = map.get(Character.isLetter(c) ? Character.toLowerCase(c) : c);
                                // Kiril/Arap vb. düzenlerde "CTRL c" gibi kısayollar US tuş yerine gider
                                if (st == null) st = KeyMap.us().get(Character.toLowerCase(c));
                                if (st == null) throw new IllegalArgumentException(L.t("key not in this layout: ", "bu düzende olmayan tuş: ") + t);
                                op.mod |= st.mod;
                                setKey(op, st.key, t);
                                continue;
                            }
                            throw new IllegalArgumentException(L.t("unknown command/key: ", "bilinmeyen komut/tuş: ") + t);
                        }
                    }
                }
            } catch (NumberFormatException e) {
                prog.errors.add(L.t("Line ", "Satır ") + ln + L.t(": number expected → ", ": sayı bekleniyordu → ") + raw.trim());
                continue;
            } catch (IllegalArgumentException e) {
                prog.errors.add(L.t("Line ", "Satır ") + ln + ": " + e.getMessage());
                continue;
            }
            op.label = label;
            op.tag = tag;
            prog.ops.add(op);
            last = op;
        }
        return prog;
    }

    private static void setKey(Op op, int k, String t) {
        if (op.key != 0) throw new IllegalArgumentException(L.t("more than one main key on the line: ", "aynı satırda birden fazla ana tuş: ") + t);
        op.key = k;
    }

    public static int cleanJoined, cleanEmpty;

    /**
     * Fazla Enter'ları temizler: tam max uzunluktaki satırı (bölünmüş parça) sonrakiyle Enter'sız
     * birleştirir, boş satırları ve satır sonu boşluklarını siler. Gerçek satır sonları kalır.
     */
    public static String cleanEnters(String text, int max) {
        cleanJoined = 0; cleanEmpty = 0;
        String[] raw = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> out = new ArrayList<>();
        StringBuilder acc = new StringBuilder();
        for (int i = 0; i < raw.length; i++) {
            String l = raw[i];
            if (acc.length() == 0 && l.trim().isEmpty()) { cleanEmpty++; continue; }
            acc.append(l);
            if (max > 0 && l.length() == max && i < raw.length - 1 && !raw[i + 1].trim().isEmpty()) {
                cleanJoined++;
                continue;
            }
            out.add(acc.toString().replaceFirst("\\s+$", ""));
            acc.setLength(0);
        }
        if (acc.length() > 0) out.add(acc.toString().replaceFirst("\\s+$", ""));
        return String.join("\n", out);
    }

    /** Satırı en fazla max karakterlik parçalara böler; parça başı/sonu boşluk olmaz. */
    static List<String> chunks(String l, int max) {
        List<String> out = new ArrayList<>();
        while (l.length() > max) {
            int k = max;
            while (k > 1 && (l.charAt(k - 1) == ' ' || l.charAt(k) == ' ')) k--;
            if (k <= 1) k = max;
            out.add(l.substring(0, k));
            l = l.substring(k);
        }
        out.add(l);
        return out;
    }

    /** Metni Ducky script'e çevirir (ayarlar: Nintendo modu, satır sınırı, Enter, başlangıç satırı…). */
    public static String fromText(String text, Settings s) {
        String t = KeyMap.normalize(text, s.ascii);
        if (t.endsWith("\n")) t = t.substring(0, t.length() - 1);
        StringBuilder sb = new StringBuilder();
        String fin = Settings.FINISH_DUCKY[Math.min(s.finish, Settings.FINISH_DUCKY.length - 1)];

        if (s.nintendo) {
            int max = s.maxLen > 0 ? s.maxLen : 32;
            List<String> lines = new ArrayList<>(java.util.Arrays.asList(t.split("\n", -1)));
            int n = lines.size();
            sb.append(L.t("REM Switchboard — Nintendo mode (", "REM Switchboard — Nintendo modu (")).append(n).append(L.t(" lines)\n", " satır)\n"));
            sb.append(L.t("REM Flow: open keyboard → type the line → OK (+ +) → wait.\n", "REM Akış: klavyeyi aç → satırı yaz → OK (+ +) → bekle.\n"));
            sb.append(L.t("REM Text is typed exactly as given.\n", "REM Metin olduğu gibi yazılır.\n"));
            String ok = s.tOk.trim();
            int pause = s.nLinePause;
            String tDown = s.tDown.trim(), tOpen = s.tOpen.trim();
            boolean auto = s.nAutoOpen && !tOpen.isEmpty();   // alt satıra inme isteğe bağlı
            int from = Math.max(1, Math.min(s.startLine, n));
            while (from < n && lines.get(from - 1).isEmpty()) from++;   // baştaki boş satırları atla
            boolean firstTyped = true;
            for (int i = from - 1; i < n; i++) {
                String line = lines.get(i);
                if (line.isEmpty()) continue; // boş satır: yazılmaz, bir önceki uyarıda "N satır aşağı" denir
                if (!firstTyped) {
                    // bir önceki yazılan satırdan bu yana kaç satır aşağı inilecek
                    int prev = i - 1;
                    while (prev >= 0 && lines.get(prev).isEmpty()) prev--;
                    int down = i - prev;
                    if (auto) {
                        sb.append(L.t("REM auto: next line", "REM otomatik: alt satır")).append(down > 1 ? " ×" + down : "").append(L.t(" → line ", " → satır ")).append(i + 1).append('\n');
                        sb.append("DELAY ").append(pause).append('\n');
                        if (!tDown.isEmpty()) for (int d = 0; d < down; d++) sb.append(tDown).append('\n');
                        sb.append(tOpen).append('\n');
                    } else {
                        sb.append(L.t("REM ⏬ MOVE TO NEXT LINE", "REM ⏬ ALT SATIRA GEÇ")).append(down > 1 ? L.t(" (" + down + " lines down, blank lines between)", " (" + down + " satır aşağı, arada boş satır)") : "")
                          .append(L.t(" and open the keyboard → line ", " ve klavyeyi aç → satır ")).append(i + 1).append('\n');
                        sb.append("DELAY ").append(pause).append('\n');
                    }
                }
                if (firstTyped && auto) sb.append(L.t("REM first line: open the keyboard automatically\n", "REM ilk satır: klavyeyi otomatik aç\n")).append(tOpen).append('\n');
                firstTyped = false;
                List<String> parts = chunks(line, max);
                sb.append(L.t("REM line ", "REM satır ")).append(i + 1).append('/').append(n)
                  .append(parts.size() > 1 ? " (" + parts.size() + L.t(" parts)", " parça)") : "").append('\n');
                for (int j = 0; j < parts.size(); j++) {
                    boolean lastPart = j == parts.size() - 1;
                    sb.append("STRING ").append(parts.get(j)).append('\n');
                    if (!ok.isEmpty()) sb.append(ok).append('\n');
                    if (!lastPart) {
                        if (auto) {
                            sb.append(L.t("REM auto: same line, open keyboard (line ", "REM otomatik: aynı satır, klavyeyi aç (satır ")).append(i + 1).append(L.t(", part ", ", parça ")).append(j + 2).append(")\n");
                            sb.append("DELAY ").append(pause).append('\n').append(tOpen).append('\n');
                        } else {
                            sb.append(L.t("REM ⏬ SAME LINE: just reopen the keyboard (line ", "REM ⏬ AYNI SATIR: sadece klavyeyi tekrar aç (satır ")).append(i + 1)
                              .append(L.t(", part ", ", parça ")).append(j + 2).append('/').append(parts.size()).append(")\n");
                            sb.append("DELAY ").append(pause).append('\n');
                        }
                    }
                }
            }
            if (!fin.isEmpty()) sb.append(L.t("REM finish\nDELAY 500\n", "REM bitiş\nDELAY 500\n")).append(fin).append('\n');
            return sb.toString();
        }

        int max = s.maxLen;
        t = LineWrap.wrapText(t, max);
        String[] lines = t.split("\n", -1);
        int from = Math.max(1, Math.min(s.startLine, lines.length));
        int n = lines.length;
        sb.append(L.t("REM Switchboard — generated from text (", "REM Switchboard — metinden üretildi (")).append(n).append(L.t(" lines", " satır"))
          .append(max > 0 ? L.t(", max " + max + " characters", ", en fazla " + max + " karakter") : "").append(")\n");
        for (int i = from - 1; i < n; i++) {
            String line = lines[i];
            if (s.trim) line = line.replaceFirst("^[ \\t]+", "");
            boolean lastLine = i == n - 1;
            sb.append(L.t("REM line ", "REM satır ")).append(i + 1).append('/').append(n).append('\n');
            if (!line.isEmpty()) sb.append("STRING ").append(line).append('\n');
            if (s.enterAfterLine && !lastLine) sb.append("ENTER\n");
            if (s.lineDelay > 0 && !lastLine) sb.append("DELAY ").append(s.lineDelay).append('\n');
        }
        if (!fin.isEmpty()) sb.append(L.t("REM finish\nDELAY 500\n", "REM bitiş\nDELAY 500\n")).append(fin).append('\n');
        return sb.toString();
    }
}
