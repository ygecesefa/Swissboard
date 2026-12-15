package com.emre.usbhid;

import java.io.IOException;
import java.util.Random;

/** Derlenmiş Ducky programını insan gibi zamanlamayla çalıştırır. */
public class Player {
    public interface Listener {
        void status(String s, boolean err);
        void current(String s);
        void finished(boolean ok, int tag, int line);
        default void cue() {}
    }

    public volatile boolean paused, stop;
    private final Hid hid = Hid.get();
    private final Random rng = new Random();
    private final Settings s;
    private final KeyMap map;
    private final Listener L;

    private static String t(String en, String trk) { return com.emre.usbhid.L.t(en, trk); }

    public Player(Settings s, Listener l) {
        this.s = s;
        this.map = s.keyMap();
        this.L = l;
    }

    static long rnd(Random r, int a, int b) {
        if (b < a) { int t = a; a = b; b = t; }
        return a + Math.round((b - a) * (r.nextDouble() + r.nextDouble()) / 2.0);
    }

    private static boolean isWordEnd(char c) {
        return c == ' ' || c == '\t' || ".,;:!?)]}".indexOf(c) >= 0;
    }

    private void waitPause() throws InterruptedException {
        while (paused && !stop) Thread.sleep(100);
    }

    /** Durdurulabilir uyku. */
    private void sleep(long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!stop) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            Thread.sleep(Math.min(left, 100));
        }
    }

    /** Gerçek klavye gibi: (Shift/AltGr önce) bas, rastgele süre tut, bırak. */
    private void stroke(int mod, int key) throws IOException, InterruptedException {
        if (s.holdMax <= 0) { hid.tap(mod, key); return; }
        if (mod != 0) {
            hid.report(mod, 0);
            Thread.sleep(s.profile == 0 ? 10 : rnd(rng, 20, 70));
        }
        long t0 = System.nanoTime();
        hid.report(mod, key);
        long wait = rnd(rng, s.holdMin, s.holdMax) - (System.nanoTime() - t0) / 1_000_000L;
        if (wait > 0) Thread.sleep(wait);
        if (mod != 0 && key != 0) {
            hid.report(mod, 0);
            Thread.sleep(s.profile == 0 ? 5 : rnd(rng, 10, 40));
        }
        hid.release();
    }

    public void run(Ducky.Program p, int countdown) {
        int skipped = 0, keys = 0;
        Ducky.Op cur = null;
        int defDelay = 0;
        String lastCue = null;
        try {
            for (int c = countdown; c > 0 && !stop; c--) {
                L.status(t("Starting: ", "Başlıyor: ") + c + " …", false);
                Thread.sleep(1000);
            }
            int total = p.ops.size();
            for (int i = 0; i < total && !stop; i++) {
                waitPause();
                if (stop) break;
                cur = p.ops.get(i);
                if (cur.label != null && cur.label.startsWith("⏬") && !cur.label.equals(lastCue)) { lastCue = cur.label; L.cue(); }
                String where = cur.label != null ? cur.label : t("command ", "komut ") + (i + 1) + "/" + total;
                L.status((paused ? t("Paused · ", "Duraklatıldı · ") : t("Playing · ", "Oynatılıyor · ")) + where, false);
                switch (cur.type) {
                    case Ducky.T_TEXT: {
                        String t = cur.text;
                        for (int ci = 0; ci < t.length() && !stop; ci++) {
                            waitPause();
                            if (stop) break;
                            char ch = t.charAt(ci);
                            KeyMap.Stroke st = map.get(ch);
                            if (st == null) { skipped++; continue; }
                            L.current(t.substring(0, ci + 1) + "▌");
                            stroke(st.mod, st.key);
                            if (st.next != null) {
                                Thread.sleep(rnd(rng, s.charMin, s.charMax) / 2);
                                stroke(st.next.mod, st.next.key);
                            }
                            keys++;
                            long gap = rnd(rng, s.charMin, s.charMax);
                            if (isWordEnd(ch) && s.wordPause > 0) gap += rnd(rng, s.wordPause / 3, s.wordPause);
                            if (s.pauseChance > 0 && rng.nextInt(100) < s.pauseChance)
                                gap += rnd(rng, s.pauseMin, s.pauseMax);
                            sleep(gap);
                        }
                        if (cur.ln && !stop) { stroke(0, KeyMap.KEY_ENTER); keys++; }
                        break;
                    }
                    case Ducky.T_KEY:
                        stroke(cur.mod, cur.key);
                        keys++;
                        break;
                    case Ducky.T_DELAY:
                        sleep(cur.ms);
                        break;
                    case Ducky.T_DEFDELAY:
                        defDelay = cur.ms;
                        break;
                    case Ducky.T_PAD:
                        L.current("🎮 PAD");
                        hid.pad(cur.buttons, cur.hat);
                        Thread.sleep(cur.ms);
                        hid.pad(0, Hid.HAT_NONE);
                        break;
                }
                if (defDelay > 0 && cur.type != Ducky.T_DEFDELAY) sleep(defDelay);
            }
            if (stop) {
                L.status(t("Stopped", "Durduruldu") + (cur != null && cur.label != null ? " · " + cur.label : ""), true);
                L.finished(false, cur == null ? 0 : cur.tag, cur == null ? 0 : cur.line);
            } else {
                L.status(t("Done ✔ ", "Bitti ✔ ") + keys + t(" keys", " tuş")
                        + (skipped > 0 ? " · " + skipped + t(" characters not in this layout, skipped", " karakter bu düzende yok, atlandı") : ""), skipped > 0);
                L.finished(true, 0, 0);
            }
        } catch (InterruptedException e) {
            L.status(t("Interrupted.", "Kesildi."), true);
            L.finished(false, cur == null ? 0 : cur.tag, cur == null ? 0 : cur.line);
        } catch (IOException e) {
            L.status(t("Error", "Hata") + (cur != null ? t(" (script line ", " (script satırı ") + cur.line + ")" : "") + ": " + e.getMessage(), true);
            L.finished(false, cur == null ? 0 : cur.tag, cur == null ? 0 : cur.line);
        } finally {
            try { hid.release(); } catch (IOException ignored) {}
            if (p.usesPad) try { hid.pad(0, Hid.HAT_NONE); } catch (IOException ignored) {}
        }
    }
}
