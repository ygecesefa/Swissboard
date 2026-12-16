package com.emre.usbhid;

import android.content.Context;
import android.content.SharedPreferences;

/** Tüm ayarlar tek yerde (SharedPreferences). */
public class Settings {
    // Profiller: tuşArasıMin, tuşArasıMax, tutMin, tutMax, kelime, satır, mola%, molaMin, molaMax
    public static String[] profileNames() {
        return L.tr ? new String[]{"Switch (eski script: 32 ms)", "Çok yavaş (dikkatli yazan)", "Yavaş", "Normal insan",
                "Hızlı yazan", "Özel (elle ayarla)"}
                : new String[]{"Switch (old script: 32 ms)", "Very slow (careful typist)", "Slow", "Normal human",
                "Fast typist", "Custom (set manually)"};
    }
    public static final int[][] PROFILES = {
            {30, 36, 30, 36, 0, 0, 0, 0, 0},
            {250, 600, 70, 150, 450, 1500, 6, 1000, 3000},
            {150, 350, 55, 120, 280, 1000, 4, 700, 2000},
            {80, 220, 40, 100, 160, 600, 2, 400, 1200},
            {40, 110, 25, 60, 60, 300, 0, 0, 0},
    };
    public static String[] finishNames() { return new String[]{L.t("Nothing", "Hiçbir şey"), "Enter", "Numpad Enter", "Ctrl+Enter", "Tab + Enter"}; }
    public static final String[] FINISH_DUCKY = {"", "ENTER", "KP_ENTER", "CTRL ENTER", "TAB\nENTER"};

    // Genel
    public boolean langTr = false;  // arayüz dili: false = English (varsayılan), true = Türkçe
    public String layout = "us";    // KeyMap düzen kimliği ("us", "tr", "de" …)
    public boolean bluetooth = false; // PC modunda USB yerine Bluetooth
    public boolean haptic = true;   // anlık klavyede dokunma titreşimi
    public int profile = 3;
    public int charMin, charMax, holdMin, holdMax, wordPause, lineDelay, pauseChance, pauseMin, pauseMax;
    public int startDelay = 5;
    public int startLine = 1;
    public boolean enterAfterLine = true, trim = false, ascii = false;
    public int maxLen = 32;
    public int finish = 0;

    // Nintendo
    public boolean nintendo = true;   // ana ekrandaki Switch düğmesi: varsayılan açık
    public boolean nIsolate = true;     // diğer USB fonksiyonlarını (ADB/MTP) geçici kapat
    public String vid = "0x0f0d", pid = "0x0092";
    public int nPreamble = 5, nPreambleGap = 550;
    public boolean nEsc = true;
    public int nEscWait = 750, nAPress = 50, nPostA = 550;
    public int nOk = 0;                 // yazma kutusunu onayla: 0 = Enter (klavye), 1 = + (kumanda)
    public boolean nNewline = true;     // kaynak satır sonunda editöre Enter (gerçek yeni satır)
    public boolean nExtraA = true;      // parçalar arası ek A (eski script'teki gibi)
    public boolean nJoin32 = false;     // giriş zaten 32'lik parçalara bölünmüşse birleştir
    public boolean nKbdOpen = true;     // başlarken Keyboard + kullanıcı tarafından açılmış olur
    public int nEnterGap = 200, nPreA = 750;

    // Nintendo: klavyeyi her satırda kullanıcı açar; uygulama yazar, OK der, bekler.
    public static final String DEF_OK = "REM confirm: press + twice\nDELAY 150\nPAD PLUS\nDELAY 300\nPAD PLUS";
    public String tOk = DEF_OK;
    public int nLinePause = 3000;       // OK'den sonra kullanıcı alt satıra geçip klavyeyi açsın (ms)
    // Otomatik geçiş (boşsa elle): OK sonrası kumanda ile Line down + Keyboard +
    public String tDown = "", tOpen = DEF_OPEN;
    public boolean nAutoOpen = true;  // OK sonrası A ile Keyboard +'ı otomatik aç
    public static final String DEF_OPEN = "REM after closing, the cursor stays on Keyboard + → A\nDELAY 500\nPAD A\nDELAY 1000";

    // Ana ekran
    public boolean duckyMode = false;
    public String textBuf = "", duckyBuf = "";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ayar", Context.MODE_PRIVATE);
    }

    public static Settings load(Context c) {
        SharedPreferences p = prefs(c);
        Settings s = new Settings();
        s.langTr = p.getBoolean("langTr", false);
        L.tr = s.langTr;
        try { KeyMap.load(c.getResources().openRawResource(R.raw.layouts)); } catch (java.io.IOException ignored) {}
        s.layout = p.getString("layoutId", p.getInt("layout", 1) == 0 ? "tr" : "us"); // eski ayar: 0 = TR-Q
        s.haptic = p.getBoolean("haptic", true);
        s.bluetooth = p.getBoolean("bluetooth", false);
        s.profile = p.getInt("profile2", 3);
        int[] d = PROFILES[s.profile < PROFILES.length ? s.profile : 3];
        s.charMin = p.getInt("charMin", d[0]);
        s.charMax = p.getInt("charMax", d[1]);
        s.holdMin = p.getInt("holdMin", d[2]);
        s.holdMax = p.getInt("holdMax", d[3]);
        s.wordPause = p.getInt("wordPause", d[4]);
        s.lineDelay = p.getInt("lineDelay2", d[5]);
        s.pauseChance = p.getInt("pauseChance", d[6]);
        s.pauseMin = p.getInt("pauseMin", d[7]);
        s.pauseMax = p.getInt("pauseMax", d[8]);
        s.startDelay = p.getInt("startDelay", 5);
        s.startLine = p.getInt("startLine", 1);
        s.enterAfterLine = p.getBoolean("enter", true);
        s.trim = p.getBoolean("trim", false);
        s.ascii = p.getBoolean("ascii", false);
        s.maxLen = p.getInt("maxLen", 32);
        s.finish = p.getInt("finish", 0);
        s.nintendo = p.getBoolean("nintendo", true);
        s.nIsolate = p.getBoolean("nIsolate", true);
        s.vid = p.getString("vid", "0x0f0d");
        s.pid = p.getString("pid", "0x0092");
        s.nPreamble = p.getInt("nPreamble", 5);
        s.nPreambleGap = p.getInt("nPreambleGap", 550);
        s.nEsc = p.getBoolean("nEsc", true);
        s.nEscWait = p.getInt("nEscWait", 750);
        s.nAPress = p.getInt("nAPress", 50);
        s.nPostA = p.getInt("nPostA", 550);
        s.nOk = p.getInt("nOk", 0);
        s.nNewline = p.getBoolean("nNewline", true);
        s.nExtraA = p.getBoolean("nExtraA", true);
        s.nJoin32 = p.getBoolean("nJoin32", false);
        s.nKbdOpen = p.getBoolean("nKbdOpen", true);
        s.tOk = p.getString("tOk2", DEF_OK);
        s.nLinePause = p.getInt("nLinePause", 3000);
        s.tDown = p.getString("tDown", "");
        s.tOpen = p.getString("tOpen2", DEF_OPEN);
        if (s.tOpen.trim().isEmpty()) s.tOpen = DEF_OPEN;
        s.nAutoOpen = p.getBoolean("nAutoOpen", true);
        s.nEnterGap = p.getInt("nEnterGap", 200);
        s.nPreA = p.getInt("nPreA", 750);
        s.duckyMode = p.getBoolean("duckyMode", false);
        s.textBuf = p.getString("text", "");
        s.duckyBuf = p.getString("ducky", "");
        Hid.route(c, s.wireless());
        return s;
    }

    /** Bluetooth yalnız PC modunda (Switch, Bluetooth klavye kabul etmez). */
    public boolean wireless() { return bluetooth && !nintendo && BtService.supported(); }

    public void save(Context c) {
        prefs(c).edit()
                .putBoolean("langTr", langTr).putString("layoutId", layout).putBoolean("haptic", haptic).putBoolean("bluetooth", bluetooth).putInt("profile2", profile)
                .putInt("charMin", charMin).putInt("charMax", charMax)
                .putInt("holdMin", holdMin).putInt("holdMax", holdMax)
                .putInt("wordPause", wordPause).putInt("lineDelay2", lineDelay)
                .putInt("pauseChance", pauseChance).putInt("pauseMin", pauseMin).putInt("pauseMax", pauseMax)
                .putInt("startDelay", startDelay).putInt("startLine", startLine)
                .putBoolean("enter", enterAfterLine).putBoolean("trim", trim).putBoolean("ascii", ascii)
                .putInt("maxLen", maxLen).putInt("finish", finish)
                .putBoolean("nintendo", nintendo).putBoolean("nIsolate", nIsolate)
                .putString("vid", vid).putString("pid", pid)
                .putInt("nPreamble", nPreamble).putInt("nPreambleGap", nPreambleGap)
                .putBoolean("nEsc", nEsc).putInt("nEscWait", nEscWait)
                .putInt("nAPress", nAPress).putInt("nPostA", nPostA)
                .putInt("nOk", nOk).putBoolean("nNewline", nNewline).putBoolean("nExtraA", nExtraA).putBoolean("nJoin32", nJoin32).putBoolean("nKbdOpen", nKbdOpen).putString("tOk2", tOk).putInt("nLinePause", nLinePause).putString("tDown", tDown).putString("tOpen2", tOpen).putBoolean("nAutoOpen", nAutoOpen).putInt("nEnterGap", nEnterGap).putInt("nPreA", nPreA)
                .putBoolean("duckyMode", duckyMode)
                .putString("text", textBuf).putString("ducky", duckyBuf)
                .apply();
        Hid.route(c, wireless());
    }

    /** Switch klavyesi US düzenindedir; Nintendo modunda her zaman US. */
    public KeyMap keyMap() { return nintendo ? KeyMap.us() : KeyMap.byId(layout); }
}
