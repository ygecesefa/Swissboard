package com.emre.usbhid;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends Activity {
    interface IntSet { void set(int v); }
    interface BoolSet { void set(boolean v); }
    interface StrSet { void set(String v); }

    private Settings s;
    private LinearLayout root, page;
    private final List<Runnable> commits = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView hidStatus;
    private EditText[] timing;
    private Spinner profileSpin;
    private CheckBox cbNintendo;
    private EditText maxLenField;
    private CheckBox trimBox;
    private int lastProfile;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle(L.t("Settings", "Ayarlar"));
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        s = Settings.load(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(2), dp(14), dp(24));
        root = page;
        sv.addView(page);
        build();
        setContentView(sv);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onPause() {
        super.onPause();
        commit();
    }

    private void commit() {
        for (Runnable r : commits) r.run();
        Settings cur = Settings.load(this); // ana ekrandaki metinleri koru
        s.textBuf = cur.textBuf; s.duckyBuf = cur.duckyBuf; s.duckyMode = cur.duckyMode;
        s.save(this);
    }

    // ---------- yardımcılar ----------

    /** Her bölüm Switch 2 tarzı beyaz, yuvarlak köşeli bir kart. */
    private void header(String t) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        Ui.card(card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        page.addView(card, lp);
        root = card;
        TextView h = new TextView(this);
        h.setText(t);
        h.setTextSize(17);
        h.setTextColor(Ui.INK);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.setPadding(0, 0, 0, dp(8));
        root.addView(h);
    }

    private void note(String t) {
        TextView n = new TextView(this);
        n.setText(t);
        n.setTextSize(12);
        n.setTextColor(Ui.INK2);
        n.setPadding(0, 0, 0, dp(4));
        root.addView(n);
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(l);
        return l;
    }

    private static LinearLayout.LayoutParams w(float f) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, f);
    }

    private LinearLayout labeled(String label, View v) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, 0, dp(6), 0);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12);
        l.addView(t);
        l.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    private static int num(EditText e, int def) {
        try { return Math.max(0, Integer.parseInt(e.getText().toString().trim())); }
        catch (NumberFormatException ex) { return def; }
    }

    private EditText num(LinearLayout parent, String label, int value, IntSet set) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setSelectAllOnFocus(true);
        e.setGravity(Gravity.CENTER);
        e.setText(String.valueOf(value));
        commits.add(() -> set.set(num(e, value)));
        parent.addView(labeled(label, e), w(1));
        return e;
    }

    private EditText text(LinearLayout parent, String label, String value, StrSet set) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER);
        e.setText(value);
        commits.add(() -> set.set(e.getText().toString().trim()));
        parent.addView(labeled(label, e), w(1));
        return e;
    }

    private CheckBox check(String label, boolean value, BoolSet set) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(value);
        commits.add(() -> set.set(c.isChecked()));
        root.addView(c);
        return c;
    }

    private Spinner spinner(String label, String[] items, int sel) {
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(a);
        sp.setSelection(Math.min(sel, items.length - 1));
        root.addView(labeled(label, sp));
        return sp;
    }

    private Button button(LinearLayout parent, String t, View.OnClickListener c) {
        Button b = new Button(this);
        b.setText(t);
        b.setOnClickListener(c);
        Ui.pill(b, Ui.SOFT, Ui.INK);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        parent.addView(b, lp);
        return b;
    }

    private void setHidStatus(String t, boolean err) {
        ui.post(() -> {
            hidStatus.setText(t);
            hidStatus.setTextColor(err ? Ui.ERR : Ui.OK);
        });
    }

    // ---------- ekran ----------

    private void build() {
        // --- Bağlantı ---
        header("Language / Dil");
        Spinner langSpin = spinner("App language / Uygulama dili:", new String[]{"English", "Türkçe"}, s.langTr ? 1 : 0);
        langSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                boolean want = pos == 1;
                if (want == s.langTr) return;
                commit();
                s.langTr = want;
                L.tr = want;
                commit();
                recreate();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        header(L.t("Connection (USB HID)", "Bağlantı (USB HID)"));
        hidStatus = new TextView(this);
        hidStatus.setTextSize(13);
        root.addView(hidStatus);
        LinearLayout r = row();
        button(r, L.t("Set up HID", "HID Kur"), v -> {
            commit();
            setHidStatus(L.t("Setting up… (grant root)", "Kuruluyor… (root izni ver)"), false);
            new Thread(() -> {
                try {
                    RootShell.Result res = Hid.get().setup(s);
                    boolean ok = Hid.get().isReady(s.nintendo);
                    setHidStatus((ok ? L.t("Ready ✔\n", "Hazır ✔\n") : L.t("Setup failed ✘\n", "Kurulamadı ✘\n")) + res.out, !ok);
                } catch (IOException e) { setHidStatus(L.t("Error: ", "Hata: ") + e.getMessage(), true); }
            }).start();
        });
        button(r, L.t("Remove HID", "HID Kaldır"), v -> {
            setHidStatus(L.t("Returning to normal USB mode…", "Normal USB moduna dönülüyor…"), false);
            new Thread(() -> {
                try { setHidStatus(Hid.get().teardown().out, false); }
                catch (IOException e) { setHidStatus(L.t("Error: ", "Hata: ") + e.getMessage(), true); }
            }).start();
        });
        note(L.t("▶ PLAY sets up HID automatically if needed. 'Remove HID' returns the phone to normal USB mode (ADB/MTP).", "▶ OYNAT, HID kurulu değilse kendisi kurar. 'HID Kaldır' telefonun normal USB moduna (ADB/MTP) döner."));

        // --- Nintendo ---
        header("🎮 Nintendo Switch");
        cbNintendo = check(L.t("Nintendo mode (keyboard + Switch controller)", "Nintendo modu (klavye + Switch kumandası)"), s.nintendo, v -> s.nintendo = v);
        cbNintendo.setOnCheckedChangeListener((c, on) -> {
            maxLenField.setText(on ? "32" : "0");   // Switch: 32 sınırı · PC: sınırsız
        });
        check(L.t("★ AUTO-open the keyboard after each line (A = Keyboard +)", "★ Her satırdan sonra klavyeyi OTOMATİK aç (A = Keyboard +)"), s.nAutoOpen, v -> s.nAutoOpen = v);
        note(L.t("Flow: keyboard CLOSED, cursor on the open-keyboard button → ▶ PLAY. The app opens the keyboard, types the line → OK (+ +) → waits 'Pause between lines' → "
                + "opens the keyboard again with A → next line. No Enter is pressed; entries are appended one after another. "
                + "With ★ off, you open the keyboard yourself each time. After changing settings, press 'Set up HID' again.",
                "Akış: Klavye KAPALI, seçim Keyboard + üstünde → ▶ OYNAT. Uygulama klavyeyi açar, satırı yazar → OK (+ +) → 'Satır arası bekleme' kadar bekler → "
                + "A ile Keyboard +'ı açar → sonraki satır. Enter basılmaz, yazılar peş peşe eklenir (rehberdeki yöntem). "
                + "★ kapalıysa her seferinde klavyeyi sen açarsın. Ayar değiştirince 'HID Kur'a tekrar bas."));
        check(L.t("Temporarily disable other USB functions (ADB/MTP) — recommended for Switch", "Diğer USB fonksiyonlarını (ADB/MTP) geçici kapat — Switch için önerilir"), s.nIsolate, v -> s.nIsolate = v);
        LinearLayout n2 = row();
        num(n2, L.t("Pause between lines (ms)", "Satır arası bekleme (ms)"), s.nLinePause, v -> s.nLinePause = v);
        num(n2, L.t("Controller button hold (ms)", "Kumanda tuşu basılı (ms)"), s.nAPress, v -> s.nAPress = v);
        template(L.t("Confirm (OK)", "Onayla (OK)"), s.tOk, Settings.DEF_OK, v -> s.tOk = v);
        note(L.t("AUTOMATIC: paste lines of up to 32 characters, one per line. The app types a line → OK (+ +) → "
                + "waits → runs the 'Open keyboard' template (default: A) → next line. Everything is appended, "
                + "no Enter. If 'Open keyboard' is empty you open the keyboard yourself. "
                + "Fill 'Move down a line' only if you really want to go to the next editor line (usually leave EMPTY). "
                + "To record controller buttons into a template, pick it under 'Record' and press the buttons below.",
                "OTOMATİK (rehberdeki yöntem): 32'lik satırları alt alta yapıştır. Uygulama satırı yazar → OK (+ +) → "
                + "bekler → 'Klavyeyi aç' kutusundakini yapar (varsayılan: A = Keyboard +) → sonraki satır. Hepsi peş peşe eklenir, "
                + "Enter basılmaz. 'Klavyeyi aç' boşsa eski usul: klavyeyi sen açarsın. "
                + "'Alt satıra in' sadece editörde gerçekten alt satıra geçmek istersen doldurulur (genelde BOŞ bırak). "
                + "Kumanda tuşlarını kutuya kaydetmek için aşağıdan 'Kaydet' seç ve tuşlara bas."));
        tDownEdit = template(L.t("Move down a line (usually empty)", "Alt satıra in (genelde boş)"), s.tDown, "", v -> s.tDown = v);
        tOpenEdit = template(L.t("Open keyboard (Keyboard +) — automatic if filled", "Klavyeyi aç (Keyboard +) — doluysa otomatik"), s.tOpen, Settings.DEF_OPEN, v -> s.tOpen = v);
        recSpin = spinner(L.t("Record controller presses into:", "Kumanda tuşuna basınca kaydet:"), new String[]{L.t("Don't record (send only)", "Kaydetme (sadece gönder)"), L.t("→ Move down a line", "→ Alt satıra in"), L.t("→ Open keyboard", "→ Klavyeyi aç")}, 0);
        LinearLayout n0 = row();
        text(n0, "USB VID", s.vid, v -> s.vid = v);
        text(n0, "USB PID", s.pid, v -> s.pid = v);
        TextView pt = new TextView(this);
        pt.setText(L.t("Controller test:", "Kumanda testi:"));
        pt.setTextSize(12);
        root.addView(pt);
        LinearLayout p1 = row();
        padBtn(p1, "A", Hid.BTN_A, Hid.HAT_NONE, "A");
        padBtn(p1, "B", Hid.BTN_B, Hid.HAT_NONE, "B");
        padBtn(p1, "X", Hid.BTN_X, Hid.HAT_NONE, "X");
        padBtn(p1, "Y", Hid.BTN_Y, Hid.HAT_NONE, "Y");
        padBtn(p1, "+", Hid.BTN_PLUS, Hid.HAT_NONE, "PLUS");
        padBtn(p1, "−", Hid.BTN_MINUS, Hid.HAT_NONE, "MINUS");
        LinearLayout p2 = row();
        padBtn(p2, "↑", 0, 0, "UP");
        padBtn(p2, "↓", 0, 4, "DOWN");
        padBtn(p2, "←", 0, 6, "LEFT");
        padBtn(p2, "→", 0, 2, "RIGHT");
        padBtn(p2, "L", Hid.BTN_L, Hid.HAT_NONE, "L");
        padBtn(p2, "R", Hid.BTN_R, Hid.HAT_NONE, "R");
        padBtn(p2, "⌂", Hid.BTN_HOME, Hid.HAT_NONE, "HOME");

        // --- Klavye ---
        header(L.t("Keyboard", "Klavye"));
        note(L.t("Keyboard layout on the target device:", "Hedef cihazdaki klavye düzeni:"));
        Button lay = new Button(this);
        Ui.pill(lay, Ui.SOFT, Ui.INK);
        KeyMap.Info li = KeyMap.info(s.layout);
        lay.setText((li == null ? s.layout : li.label()) + "  ▾");
        lay.setOnClickListener(v -> LayoutPicker.show(this, s.layout, i -> { s.layout = i.id; lay.setText(i.label() + "  ▾"); }));
        root.addView(lay);
        check(L.t("Vibrate on key press (Live keyboard)", "Tuşa basınca titreşim (Anlık klavye)"), s.haptic, v -> s.haptic = v);
        check(L.t("Transliterate Turkish letters (ş→s, ı→i …)", "Türkçe harfleri sadeleştir (ş→s, ı→i …)"), s.ascii, v -> s.ascii = v);

        // --- Hız ---
        header(L.t("Typing speed (random timing per key)", "Yazma hızı (her tuşta rastgele süre)"));
        profileSpin = spinner(L.t("Preset:", "Hazır profil:"), Settings.profileNames(), s.profile);
        lastProfile = s.profile;
        commits.add(() -> s.profile = profileSpin.getSelectedItemPosition());
        LinearLayout h1 = row();
        EditText cMin = num(h1, L.t("Key gap min", "Tuş arası en az"), s.charMin, v -> s.charMin = v);
        EditText cMax = num(h1, L.t("Key gap max", "Tuş arası en çok"), s.charMax, v -> s.charMax = v);
        LinearLayout h2 = row();
        EditText hMin = num(h2, L.t("Hold min", "Basılı tutma en az"), s.holdMin, v -> s.holdMin = v);
        EditText hMax = num(h2, L.t("Hold max", "Basılı tutma en çok"), s.holdMax, v -> s.holdMax = v);
        LinearLayout h3 = row();
        EditText wp = num(h3, L.t("Word end extra (ms)", "Kelime sonu ek (ms)"), s.wordPause, v -> s.wordPause = v);
        EditText ld = num(h3, L.t("Line end wait (ms)", "Satır sonu bekle (ms)"), s.lineDelay, v -> s.lineDelay = v);
        LinearLayout h4 = row();
        EditText pc = num(h4, L.t("Break %", "Mola %"), s.pauseChance, v -> s.pauseChance = v);
        EditText pMin = num(h4, L.t("Break min", "Mola en az"), s.pauseMin, v -> s.pauseMin = v);
        EditText pMax = num(h4, L.t("Break max", "Mola en çok"), s.pauseMax, v -> s.pauseMax = v);
        timing = new EditText[]{cMin, cMax, hMin, hMax, wp, ld, pc, pMin, pMax};
        profileSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == lastProfile) return;
                lastProfile = pos;
                if (pos < Settings.PROFILES.length)
                    for (int i = 0; i < timing.length; i++) timing[i].setText(String.valueOf(Settings.PROFILES[pos][i]));
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        note(L.t("Times are in milliseconds. If the target misses letters, raise 'Hold min' first, then 'Key gap min'.", "Süreler milisaniye. Karşı cihaz harf kaçırırsa önce 'basılı tutma en az'ı, sonra 'tuş arası en az'ı artır."));

        // --- Metin ---
        header(L.t("Text mode", "Metin modu"));
        check(L.t("Press Enter after each line", "Her satırdan sonra Enter bas"), s.enterAfterLine, v -> s.enterAfterLine = v);
        trimBox = check(L.t("Skip leading spaces (indentation)", "Satır başındaki boşlukları (girinti) atla"), s.trim, v -> s.trim = v);
        LinearLayout m1 = row();
        maxLenField = num(m1, L.t("Line length limit (0 = none)", "Satır uzunluğu sınırı (0 = yok)"), s.maxLen, v -> s.maxLen = v);
        num(m1, L.t("Start line", "Başlangıç satırı"), s.startLine, v -> s.startLine = Math.max(1, v));
        note(L.t("Line limit: long lines are split at code-safe points, never inside a word or a \"string\".", "Satır sınırı: uzun satırlar kelime ve \"metin\" bölünmeden, kod için güvenli yerlerden bölünür."));
        LinearLayout m2 = row();
        num(m2, L.t("Countdown before start (s)", "Başlamadan bekle (sn)"), s.startDelay, v -> s.startDelay = v);
        Spinner fin = spinner(L.t("Press when finished:", "Bitince otomatik bas:"), Settings.finishNames(), s.finish);
        commits.add(() -> s.finish = fin.getSelectedItemPosition());

        // --- Test ---
        header(L.t("Single key test (keyboard)", "Tek tuş testi (klavye)"));
        String[][] keys = {
                {"Enter", "ENTER"}, {"Numpad Enter", "KP_ENTER"}, {"Ctrl+Enter", "CTRL ENTER"}, {"Shift+Enter", "SHIFT ENTER"},
                {"Tab", "TAB"}, {"Esc", "ESC"}, {"↓", "DOWN"}, {"→", "RIGHT"},
                {"←", "LEFT"}, {"↑", "UP"}, {"Backspace", "BACKSPACE"}, {"F1", "F1"}};
        LinearLayout kr = null;
        for (int i = 0; i < keys.length; i++) {
            if (i % 4 == 0) kr = row();
            final String[] k = keys[i];
            Button kb = button(kr, k[0], v -> sendKey(k[0], k[1]));
            kb.setTextSize(12);
        }
        note(L.t("Swissboard · kelexine/hid-gadget-module method (ConfigFS HID). USB needs root, Bluetooth does not.", "Swissboard · kelexine/hid-gadget-module yöntemi (ConfigFS HID). USB root ister, Bluetooth istemez."));
    }

    private EditText tDownEdit, tOpenEdit;
    private Spinner recSpin;

    private EditText template(String label, String value, String def, StrSet set) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        root.addView(t);
        EditText e = new EditText(this);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(12);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setHorizontallyScrolling(false);
        e.setText(value);
        root.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        commits.add(() -> set.set(e.getText().toString()));
        LinearLayout r = row();
        button(r, L.t("▶ Test this step", "▶ Bu adımı test et"), v -> runSnippet(label, e.getText().toString()));
        button(r, L.t("Default", "Varsayılan"), v -> e.setText(def));
        return e;
    }

    private void runSnippet(String label, String script) {
        commit();
        Ducky.Program p = Ducky.compile(script, s.keyMap(), s.nAPress);
        if (!p.errors.isEmpty()) { setHidStatus(L.t("Error: ", "Hata: ") + p.errors.get(0), true); return; }
        setHidStatus("Test: " + label + L.t(" … (in 3 s)", " … (3 sn sonra)"), false);
        new Thread(() -> {
            try {
                if (!Hid.get().isReady(s.nintendo)) { setHidStatus(L.t("HID not set up: press 'Set up HID'.", "HID kurulu değil: 'HID Kur'a bas."), true); return; }
                Thread.sleep(3000);
                new Player(s, new Player.Listener() {
                    @Override public void status(String t, boolean err) { if (err) setHidStatus(t, true); }
                    @Override public void current(String t) {}
                    @Override public void finished(boolean ok, int tag, int line) {
                        if (ok) setHidStatus(L.t("Test done: ", "Test bitti: ") + label, false);
                    }
                }).run(p, 0);
            } catch (Exception ex) { setHidStatus(L.t("Error: ", "Hata: ") + ex.getMessage(), true); }
        }).start();
    }

    private void padBtn(LinearLayout parent, String label, int buttons, int hat, String ducky) {
        Button b = button(parent, label, v -> { record(ducky); new Thread(() -> {
            try {
                if (!Hid.get().isReady(true)) { setHidStatus(L.t("No controller: enable Nintendo mode and press 'Set up HID'.", "Kumanda yok: Nintendo modunu aç, 'HID Kur'a bas."), true); return; }
                Hid.get().pad(buttons, hat);
                Thread.sleep(Math.max(30, s.nAPress));
                Hid.get().pad(0, Hid.HAT_NONE);
                setHidStatus(L.t("Controller: " + label + " sent", "Kumanda: " + label + " gönderildi"), false);
            } catch (Exception e) { setHidStatus(L.t("Error: ", "Hata: ") + e.getMessage(), true); }
        }).start(); });
        b.setMinWidth(0);
        b.setMinimumWidth(0);
    }

    /** Öğrenme: seçili şablon kutusuna "PAD X" + bekleme ekle. */
    private void record(String ducky) {
        int w = recSpin == null ? 0 : recSpin.getSelectedItemPosition();
        EditText e = w == 1 ? tDownEdit : w == 2 ? tOpenEdit : null;
        if (e == null) return;
        String cur = e.getText().toString();
        if (!cur.isEmpty() && !cur.endsWith("\n")) cur += "\n";
        e.setText(cur + "PAD " + ducky + "\nDELAY 400\n");
    }

    private void sendKey(String name, String ducky) {
        new Thread(() -> {
            try {
                Ducky.Program p = Ducky.compile(ducky, KeyMap.us(), 50);
                Ducky.Op o = p.ops.get(0);
                if (!Hid.get().isReady(s.nintendo)) { setHidStatus(L.t("HID not set up: press 'Set up HID'.", "HID kurulu değil: 'HID Kur'a bas."), true); return; }
                Hid.get().tap(o.mod, o.key);
                setHidStatus(L.t("Sent: ", "Gönderildi: ") + name, false);
            } catch (Exception e) { setHidStatus(L.t("Error: ", "Hata: ") + e.getMessage(), true); }
        }).start();
    }
}
