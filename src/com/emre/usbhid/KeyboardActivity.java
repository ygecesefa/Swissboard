package com.emre.usbhid;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Anlık mod: telefon ekranında tam bir fiziksel klavye. Bastığın tuş anında hedefe gider,
 * basılı tuttuğun sürece hedefte de basılı kalır (BIOS'a girerken F2/Del gibi).
 * Değiştiriciler (Ctrl/Shift/Alt/Win/AltGr): basılı tut + başka tuş, ya da dokun = sadece
 * sonraki tuş için, uzun bas = kilitle. Birden çok tuşa aynı anda basılabilir.
 */
public class KeyboardActivity extends Activity {
    // HID modifier bitleri
    private static final int LCTRL = 0x01, LSHIFT = 0x02, LALT = 0x04, LGUI = 0x08,
            RCTRL = 0x10, RSHIFT = 0x20, RALT = 0x40;

    private Settings s;
    private KeyMap km;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status;
    private EditText input;
    private String lastText = "";
    private boolean suppressWatch;

    // Durum (yalnız UI iş parçacığında değişir)
    private final List<Integer> held = new ArrayList<>();      // basılı normal tuşlar
    private int heldMods;                                      // parmakla basılı değiştiriciler
    private final Map<Integer, Integer> sticky = new HashMap<>(); // bit -> 1 bir kerelik, 2 kilitli
    private boolean usedWhileHeld;
    private final Map<Integer, List<Button>> modButtons = new HashMap<>();
    private final Map<Integer, Button> charKeys = new HashMap<>(); // düzene göre yazısı değişen tuşlar

    private LinearLayout rightNav, rightNum;
    private View board, padPanel;
    private TextView padMsg;
    private Button padToggle;

    // Fare durumu (birikmiş hareket, UI iş parçacığı)
    private int mouseBtn;
    private float accX, accY, accW;
    private int pendDx, pendDy, pendW;
    private boolean flushQueued;

    private int ioBtn; // hedefe son gönderilen düğmeler (yalnız io iş parçacığı)

    private int dp(float v) { return Ui.dp(this, v); }

    /** Anlık modda seçili düzen her zaman geçerli (metin modunda Switch hep US kullanır). */
    private KeyMap liveMap() { return KeyMap.byId(s.layout); }

    private void pickLayout() {
        LayoutPicker.show(this, s.layout, i -> {
            s.layout = i.id;
            s.save(this);
            recreate(); // ek tuşlar ve yazılar yeni düzene göre çizilsin
        });
    }

    /** Kısa dokunma titreşimi. */
    private void buzz() {
        if (!s.haptic) return;
        android.os.Vibrator v = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        if (android.os.Build.VERSION.SDK_INT >= 29)
            v.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_CLICK));
        else if (android.os.Build.VERSION.SDK_INT >= 26)
            v.vibrate(android.os.VibrationEffect.createOneShot(15, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
        else v.vibrate(15);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        s = Settings.load(this);
        km = liveMap();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        io.execute(() -> {
            try {
                if (!Hid.get().isReady(s.nintendo)) {
                    say(s.wireless() ? L.t("Connecting over Bluetooth…", "Bluetooth ile bağlanıyor…")
                            : L.t("Setting up HID keyboard… (grant root)", "HID klavye kuruluyor… (root izni ver)"), false);
                    Hid.get().setup(s);
                }
                if (!s.nintendo && !Hid.get().mouseReady()) Hid.get().setup(s); // eski kurulumda fare yoktu
                boolean ok = Hid.get().isReady(s.nintendo);
                refreshPadMsg();
                String st = ok ? Hid.get().usbState() : "";
                if (ok && !"configured".equals(st))
                    say(L.t("HID ready, but not connected (USB: ", "HID hazır ama bağlı değil (USB: ") + st
                            + L.t("). Plug into a running PC.", "). Açık bir PC'ye tak."), true);
                else
                    say(ok ? L.t("● Ready · ", "● Hazır · ") + (s.wireless() ? "Bluetooth · " : "") + km.name : L.t("HID setup failed ✘", "HID kurulamadı ✘"), !ok);
            } catch (IOException e) {
                say(L.t("Error: ", "Hata: ") + e.getMessage(), true);
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Arka plana geçerken hiçbir tuş basılı kalmasın.
        held.clear();
        heldMods = 0;
        sticky.clear();
        paintMods();
        boolean hadBtn = mouseBtn != 0;
        mouseBtn = 0;
        io.execute(() -> {
            try { Hid.get().release(); } catch (IOException ignored) {}
            ioBtn = 0;
            if (hadBtn) try { Hid.get().mouse(0, 0, 0, 0); } catch (IOException ignored) {}
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
    }

    private void say(String t, boolean err) {
        ui.post(() -> { status.setText(t); status.setTextColor(err ? Ui.ERR : Ui.OK); });
    }

    // ---------- gönderim ----------

    private interface Io { void run() throws IOException; }

    private void sendIo(Io r) {
        io.execute(() -> {
            try { r.run(); } catch (IOException e) { say(e.getMessage(), true); }
        });
    }

    private int mods() {
        int m = heldMods;
        for (Map.Entry<Integer, Integer> e : sticky.entrySet()) if (e.getValue() != 0) m |= e.getKey();
        return m;
    }

    /** Mevcut durumu (değiştiriciler + basılı tuşlar) hedefe gönder. */
    private void push() {
        final int m = mods();
        final int[] k = new int[held.size()];
        for (int i = 0; i < k.length; i++) k[i] = held.get(i);
        sendIo(() -> {
            if (m == 0 && k.length == 0) Hid.get().release();
            else Hid.get().reportKeys(m, k);
        });
    }

    private void clearOneShot() {
        boolean ch = false;
        for (Map.Entry<Integer, Integer> e : sticky.entrySet())
            if (e.getValue() == 1) { e.setValue(0); ch = true; }
        if (ch) paintMods();
    }

    private void keyDown(int key) {
        if (heldMods != 0) usedWhileHeld = true;
        if (!held.contains(key)) held.add(key);
        push();
    }

    private void keyUp(int key) {
        held.remove(Integer.valueOf(key));
        if (held.isEmpty()) clearOneShot();
        push();
    }

    /** Tek seferlik dokunuş (yazı kutusu ve kısayollar için). */
    private void tap(int mod, int key) {
        final int m = mod | mods();
        clearOneShot();
        final int after = mods();
        sendIo(() -> {
            Hid.get().tap(m, key);
            if (after != 0) Hid.get().reportKeys(after, new int[0]);
        });
    }

    private void typeChar(char c) {
        KeyMap.Stroke st = km.get(c);
        if (st == null) { say(L.t("No key for: ", "Tuş yok: ") + c, true); return; }
        tap(st.mod, st.key);
        if (st.next != null) tap(st.next.mod, st.next.key);
    }

    // ---------- arayüz ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(dp(8), dp(6), dp(8), dp(6));

        // Üst çubuk: geri · durum · yazı kutusu · kısayollar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button back = smallBtn("←");
        back.setTextSize(18);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(38), dp(38)));

        status = new TextView(this);
        status.setTextSize(12);
        status.setTypeface(null, Typeface.BOLD);
        status.setTextColor(Ui.INK2);
        status.setMaxLines(2);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setMessage(status.getText()).setPositiveButton("OK", null).show());
        status.setText(L.t("Checking HID…", "HID kontrol ediliyor…"));
        status.setPadding(dp(8), 0, dp(8), 0);
        top.addView(status, new LinearLayout.LayoutParams(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT));

        input = new EditText(this);
        input.setHint(L.t("⌨ phone keyboard: type here, sent instantly", "⌨ telefon klavyesi: buraya yaz, anında gider"));
        input.setTextSize(13);
        input.setTextColor(Ui.INK);
        input.setHintTextColor(Ui.INK2);
        input.setSingleLine(true);
        input.setBackground(Ui.rect(Ui.CARD, dp(18)));
        input.setPadding(dp(12), dp(6), dp(12), dp(6));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int st, int count, int after) {}
            @Override public void onTextChanged(CharSequence t, int st, int before, int count) {
                if (suppressWatch) return;
                // Klavye bir kelimeyi değiştirirse: ortak başı atla, kalanı sil ve yenisini yaz.
                int common = 0;
                while (common < before && common < count && lastText.length() > st + common
                        && lastText.charAt(st + common) == t.charAt(st + common)) common++;
                for (int i = common; i < before; i++) tap(0, 0x2A);
                for (int i = common; i < count; i++) typeChar(t.charAt(st + i));
            }
            @Override public void afterTextChanged(Editable e) {
                lastText = e.toString();
                if (e.length() > 100) {
                    suppressWatch = true;
                    e.clear();
                    lastText = "";
                    suppressWatch = false;
                }
            }
        });
        input.setOnEditorActionListener((v, id, ev) -> { tap(0, KeyMap.KEY_ENTER); return true; });
        input.setOnKeyListener((v, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DEL && input.length() == 0) { tap(0, 0x2A); return true; }
            if (code == KeyEvent.KEYCODE_ENTER) { tap(0, KeyMap.KEY_ENTER); return true; }
            return false;
        });
        top.addView(input, new LinearLayout.LayoutParams(0, dp(38), 1f));

        Button cad = smallBtn("Ctrl+Alt+Del");
        cad.setOnClickListener(v -> tap(LCTRL | LALT, 0x4C));
        Button lay = smallBtn(km.name + " ▾");
        lay.setOnClickListener(v -> pickLayout());
        top.addView(lay, topCell());
        top.addView(cad, topCell());
        Button numT = smallBtn(L.t("Numpad", "Numpad"));
        numT.setOnClickListener(v -> {
            boolean num = rightNum.getVisibility() != View.VISIBLE;
            rightNum.setVisibility(num ? View.VISIBLE : View.GONE);
            rightNav.setVisibility(num ? View.GONE : View.VISIBLE);
            numT.setText(num ? L.t("Nav keys", "Gezinme") : "Numpad");
        });
        top.addView(numT, topCell());
        padToggle = smallBtn("🖱 Touchpad");
        padToggle.setOnClickListener(v -> {
            boolean pad = padPanel.getVisibility() != View.VISIBLE;
            padPanel.setVisibility(pad ? View.VISIBLE : View.GONE);
            board.setVisibility(pad ? View.GONE : View.VISIBLE);
            numT.setVisibility(pad ? View.GONE : View.VISIBLE);
            padToggle.setText(pad ? L.t("⌨ Keyboard", "⌨ Klavye") : "🖱 Touchpad");
        });
        top.addView(padToggle, topCell());
        Button rel = smallBtn(L.t("Release all", "Hepsini bırak"));
        rel.setOnClickListener(v -> {
            held.clear(); heldMods = 0; sticky.clear(); paintMods();
            boolean hadBtn = mouseBtn != 0;
            mouseBtn = 0;
            sendIo(() -> Hid.get().release());
            if (hadBtn) sendMouse(0, 0, 0);
        });
        top.addView(rel, topCell());
        root.addView(top);

        // Klavye: sol ana blok + sağ blok (gezinme/oklar ya da numpad)
        LinearLayout board = new LinearLayout(this);
        this.board = board;
        board.setPadding(dp(4), dp(6), dp(4), dp(4));
        board.setBackground(Ui.rect(Ui.CARD, dp(16)));
        board.setElevation(Ui.dp(this, 1.5f));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bl.topMargin = dp(6);
        root.addView(board, bl);

        LinearLayout main = col();
        board.addView(main, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 15f));
        View gap = new View(this);
        board.addView(gap, new LinearLayout.LayoutParams(dp(8), 1));
        LinearLayout right = new LinearLayout(this);
        board.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 4f));
        rightNav = col();
        rightNum = col();
        right.addView(rightNav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        right.addView(rightNum, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rightNum.setVisibility(View.GONE);

        padPanel = buildPad();
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        pl.topMargin = dp(6);
        root.addView(padPanel, pl);
        padPanel.setVisibility(View.GONE);

        buildMain(main);
        buildNav(rightNav);
        buildNum(rightNum);
        paintMods();
        setContentView(root);
    }

    private void buildMain(LinearLayout m) {
        // 0: Esc + F tuşları
        LinearLayout r = row(m);
        key(r, "Esc", 0x29, 1);
        gap(r, 0.5f);
        for (int i = 0; i < 12; i++) {
            key(r, "F" + (i + 1), 0x3A + i, 1);
            if (i == 3 || i == 7) gap(r, 0.25f);
        }
        gap(r, 1f);

        // 1: sayı satırı
        r = row(m);
        int[] numK = {0x35, 0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x2D, 0x2E};
        for (int k : numK) charKey(r, k, 1);
        boolean yen = km.has(0x89); // Japon ¥ tuşu
        if (yen) charKey(r, 0x89, 1);
        key(r, yen ? "⌫" : "⌫ Backspace", 0x2A, yen ? 1 : 2);

        // 2: Q satırı
        r = row(m);
        key(r, "Tab ⇥", 0x2B, 1.5f);
        letters(r, "qwertyuiop");
        charKey(r, 0x2F, 1);
        charKey(r, 0x30, 1);
        charKey(r, 0x31, 1.5f);

        // 3: A satırı
        r = row(m);
        key(r, "Caps", 0x39, 1.75f);
        letters(r, "asdfghjkl");
        charKey(r, 0x33, 1);
        charKey(r, 0x34, 1);
        key(r, "Enter ⏎", 0x28, 2.25f);

        // 4: Z satırı (ISO ek tuşu solda, Brezilya/Japon ek tuşu sağda)
        r = row(m);
        boolean iso = km.has(0x64), ro = km.has(0x87);
        mod(r, "⇧ Shift", LSHIFT, iso ? 1.25f : 2.25f);
        if (iso) charKey(r, 0x64, 1);
        letters(r, "zxcvbnm");
        charKey(r, 0x36, 1);
        charKey(r, 0x37, 1);
        charKey(r, 0x38, 1);
        if (ro) charKey(r, 0x87, 1);
        mod(r, "⇧ Shift", RSHIFT, ro ? 1.75f : 2.75f);

        // 5: alt satır
        r = row(m);
        mod(r, "Ctrl", LCTRL, 1.5f);
        mod(r, "⊞ Win", LGUI, 1.25f);
        mod(r, "Alt", LALT, 1.25f);
        key(r, L.t("Space", "Boşluk"), 0x2C, 6.25f);
        mod(r, "AltGr", RALT, 1.25f);
        key(r, "☰", 0x65, 1);
        mod(r, "Ctrl", RCTRL, 1.25f);
        gap(r, 1.25f);
    }

    /** Harf tuşları, US klavyedeki yerlerine göre; üstündeki yazıyı düzen belirler. */
    private void letters(LinearLayout r, String usKeys) {
        for (char c : usKeys.toCharArray()) charKey(r, c - 'a' + 0x04, 1);
    }

    private void charKey(LinearLayout r, int code, float w) {
        Button b = key(r, "", code, w);
        b.setTextSize(15);
        charKeys.put(code, b);
    }

    /** Tuş yazıları: normalde küçük harf, Shift'te büyük, AltGr'de üçüncü seviye. */
    private void paintLegends() {
        int m = mods();
        boolean shift = (m & (LSHIFT | RSHIFT)) != 0, alt = (m & RALT) != 0;
        for (Map.Entry<Integer, Button> e : charKeys.entrySet()) {
            String t = km.legend(e.getKey(), shift, alt);
            e.getValue().setText(t == null ? "" : t);
        }
    }

    private void buildNav(LinearLayout n) {
        LinearLayout r = row(n);
        key(r, "PrtSc", 0x46, 1); key(r, "ScrLk", 0x47, 1); key(r, "Pause", 0x48, 1);
        r = row(n);
        key(r, "Ins", 0x49, 1); key(r, "Home", 0x4A, 1); key(r, "PgUp", 0x4B, 1);
        r = row(n);
        key(r, "Del", 0x4C, 1); key(r, "End", 0x4D, 1); key(r, "PgDn", 0x4E, 1);
        row(n);
        r = row(n);
        gap(r, 1); key(r, "↑", 0x52, 1); gap(r, 1);
        r = row(n);
        key(r, "←", 0x50, 1); key(r, "↓", 0x51, 1); key(r, "→", 0x4F, 1);
    }

    private void buildNum(LinearLayout n) {
        LinearLayout r = row(n);
        key(r, "Num", 0x53, 1); key(r, "/", 0x54, 1); key(r, "*", 0x55, 1); key(r, "−", 0x56, 1);
        r = row(n);
        key(r, "7", 0x5F, 1); key(r, "8", 0x60, 1); key(r, "9", 0x61, 1); key(r, "+", 0x57, 1);
        r = row(n);
        key(r, "4", 0x5C, 1); key(r, "5", 0x5D, 1); key(r, "6", 0x5E, 1); key(r, "+", 0x57, 1);
        r = row(n);
        key(r, "1", 0x59, 1); key(r, "2", 0x5A, 1); key(r, "3", 0x5B, 1); key(r, "⏎", 0x58, 1);
        r = row(n);
        key(r, "0", 0x62, 2); key(r, ".", 0x63, 1); key(r, "⏎", 0x58, 1);
        r = row(n);
        key(r, "Ins", 0x49, 1); key(r, "Del", 0x4C, 1); key(r, "Home", 0x4A, 1); key(r, "End", 0x4D, 1);
    }

    // ---------- touchpad ----------

    private View buildPad() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setMotionEventSplittingEnabled(true);

        padMsg = new TextView(this);
        padMsg.setTextSize(13);
        padMsg.setTextColor(Ui.ERR);
        padMsg.setPadding(dp(6), 0, dp(6), dp(4));
        padMsg.setVisibility(View.GONE);
        padMsg.setOnClickListener(v -> switchToPc());
        p.addView(padMsg);

        LinearLayout top = new LinearLayout(this);
        top.setMotionEventSplittingEnabled(true);
        p.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Yüzey
        TextView surf = new TextView(this);
        surf.setText(L.t("Touchpad\n\n1 finger: move · tap: left click\n2-finger tap: right click · 2-finger drag: scroll\nDouble-tap and hold + move: drag",
                "Touchpad\n\n1 parmak: hareket · dokun: sol tık\n2 parmakla dokun: sağ tık · 2 parmakla kaydır: kaydırma\nÇift dokun, ikincide basılı tut + hareket: sürükle"));
        surf.setGravity(Gravity.CENTER);
        surf.setTextColor(Ui.INK2);
        surf.setTextSize(13);
        surf.setBackground(Ui.rect(Ui.CARD, dp(18)));
        surf.setElevation(Ui.dp(this, 1.5f));
        surf.setOnTouchListener(new PadTouch());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        sl.setMargins(dp(2), dp(2), dp(6), dp(2));
        top.addView(surf, sl);

        // Kaydırma şeridi
        TextView wheel = new TextView(this);
        wheel.setText("▲\n\n" + L.t("scroll", "kaydır") + "\n\n▼");
        wheel.setGravity(Gravity.CENTER);
        wheel.setTextColor(Ui.INK2);
        wheel.setTextSize(11);
        wheel.setBackground(Ui.rect(Ui.SOFT, dp(18)));
        final float[] wy = {0};
        wheel.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: wy[0] = e.getY(); break;
                case MotionEvent.ACTION_MOVE:
                    accW += (wy[0] - e.getY()) / dp(14);
                    wy[0] = e.getY();
                    flushMove(0, 0);
                    break;
            }
            return true;
        });
        top.addView(wheel, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.MATCH_PARENT));

        // Düğmeler
        LinearLayout btns = new LinearLayout(this);
        btns.setMotionEventSplittingEnabled(true);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        bl.topMargin = dp(6);
        p.addView(btns, bl);
        mouseButton(btns, L.t("Left", "Sol"), 1, 2f);
        mouseButton(btns, L.t("Middle", "Orta"), 4, 1f);
        mouseButton(btns, L.t("Right", "Sağ"), 2, 2f);
        return p;
    }

    private void mouseButton(LinearLayout r, String label, int bit, float w) {
        Button b = baseBtn(label);
        b.setTextSize(14);
        keyLook(b, Ui.SOFT, Ui.INK);
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    keyLook(b, Ui.ACCENT2, Color.WHITE);
                    buzz();
                    mouseBtn |= bit;
                    sendMouse(0, 0, 0);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    keyLook(b, Ui.SOFT, Ui.INK);
                    mouseBtn &= ~bit;
                    sendMouse(0, 0, 0);
                    break;
            }
            return true;
        });
        r.addView(b, keyLp(w));
    }

    /** Touchpad hareketleri: tek parmak hareket/tık, iki parmak sağ tık/kaydırma. */
    private class PadTouch implements View.OnTouchListener {
        static final int TAP_MS = 300;
        float lx, ly, sx, sy, tapX, tapY;
        long t0, lastTap;
        int maxPtr;
        boolean moving, drag;

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lx = sx = e.getX(); ly = sy = e.getY();
                    t0 = e.getEventTime(); maxPtr = 1; moving = false;
                    // Az önce dokunulduysa: sol düğme basılı kalır (çabuk kalkarsa çift tık, kayarsa sürükleme)
                    drag = lastTap != 0 && t0 - lastTap < TAP_MS && Math.hypot(sx - tapX, sy - tapY) < dp(48);
                    lastTap = 0;
                    if (drag) { buzz(); mouseBtn |= 1; sendMouse(0, 0, 0); }
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    maxPtr = Math.max(maxPtr, e.getPointerCount());
                    lx = sx = avgX(e); ly = sy = avgY(e);
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    // kalan parmaklardan devam et (sıçramasın)
                    lx = sx = avgXExcept(e); ly = sy = avgYExcept(e);
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float x = avgX(e), y = avgY(e);
                    if (!moving) {
                        // dokunuştaki küçük titreme hareket sayılmasın
                        if (Math.hypot(x - sx, y - sy) < dp(8) && e.getEventTime() - t0 < TAP_MS) return true;
                        moving = true;
                        lx = x; ly = y;
                        return true;
                    }
                    float dx = x - lx, dy = y - ly;
                    lx = x; ly = y;
                    if (e.getPointerCount() >= 2) {
                        accW += -dy / dp(14); // iki parmak: kaydırma
                        flushMove(0, 0);
                    } else if (maxPtr == 1) {
                        float d = (float) Math.hypot(dx, dy) / Ui.dp(KeyboardActivity.this, 1);
                        float gain = 1.0f + Math.min(2.5f, d * 0.08f); // hızlı hareket = daha uzağa
                        float k = gain / getResources().getDisplayMetrics().density * 1.6f;
                        flushMove(dx * k, dy * k);
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean tap = e.getActionMasked() == MotionEvent.ACTION_UP && !moving && e.getEventTime() - t0 < TAP_MS;
                    if (drag) {
                        drag = false;
                        mouseBtn &= ~1;
                        sendMouse(0, 0, 0);
                    } else if (tap) {
                        buzz();
                        clickMouse(maxPtr >= 2 ? 2 : 1);
                    }
                    if (tap && maxPtr == 1) { lastTap = e.getEventTime(); tapX = e.getX(); tapY = e.getY(); }
                    break;
                }
            }
            return true;
        }
        private float avgX(MotionEvent e) { float s = 0; for (int i = 0; i < e.getPointerCount(); i++) s += e.getX(i); return s / e.getPointerCount(); }
        private float avgY(MotionEvent e) { float s = 0; for (int i = 0; i < e.getPointerCount(); i++) s += e.getY(i); return s / e.getPointerCount(); }
        private float avgXExcept(MotionEvent e) { float s = 0; int n = 0; for (int i = 0; i < e.getPointerCount(); i++) if (i != e.getActionIndex()) { s += e.getX(i); n++; } return n == 0 ? lx : s / n; }
        private float avgYExcept(MotionEvent e) { float s = 0; int n = 0; for (int i = 0; i < e.getPointerCount(); i++) if (i != e.getActionIndex()) { s += e.getY(i); n++; } return n == 0 ? ly : s / n; }
    }

    /** Hareketi biriktirir; kök kabuk meşgulken gelenler tek rapora toplanır. */
    private void flushMove(float dx, float dy) {
        accX += dx; accY += dy;
        int ix = (int) accX, iy = (int) accY, iw = (int) accW;
        accX -= ix; accY -= iy; accW -= iw;
        if (ix == 0 && iy == 0 && iw == 0) return;
        synchronized (this) {
            pendDx += ix; pendDy += iy; pendW += iw;
            if (flushQueued) return;
            flushQueued = true;
        }
        io.execute(this::drainMouse);
    }

    private void drainMouse() {
        while (true) {
            int dx, dy, w, b;
            synchronized (this) {
                if (pendDx == 0 && pendDy == 0 && pendW == 0) { flushQueued = false; return; }
                dx = Math.max(-127, Math.min(127, pendDx));
                dy = Math.max(-127, Math.min(127, pendDy));
                w = Math.max(-127, Math.min(127, pendW));
                pendDx -= dx; pendDy -= dy; pendW -= w;
                b = ioBtn;
            }
            try { Hid.get().mouse(b, dx, dy, w); }
            catch (IOException e) {
                say(e.getMessage(), true);
                synchronized (this) { pendDx = pendDy = pendW = 0; flushQueued = false; }
                return;
            }
        }
    }

    private void sendMouse(int dx, int dy, int w) {
        final int b = mouseBtn;
        sendIo(() -> { ioBtn = b; Hid.get().mouse(b, dx, dy, w); });
    }

    private void clickMouse(int bit) {
        sendIo(() -> {
            Hid.get().mouse(ioBtn | bit, 0, 0, 0);
            android.os.SystemClock.sleep(25); // hedef basışı kaçırmasın
            Hid.get().mouse(ioBtn, 0, 0, 0);
        });
    }

    private void refreshPadMsg() {
        ui.post(() -> {
            if (padMsg == null) return;
            if (s.nintendo) {
                padMsg.setText(L.t("🖱 The mouse works in PC mode. Tap here to switch to 💻 PC mode.",
                        "🖱 Fare PC modunda çalışır. PC moduna (💻) geçmek için buraya dokun."));
                padMsg.setVisibility(View.VISIBLE);
            } else padMsg.setVisibility(View.GONE);
        });
    }

    private void switchToPc() {
        s.nintendo = false;
        s.maxLen = 0;
        s.save(this);
        km = liveMap();
        refreshPadMsg();
        say(L.t("Switching to PC mode…", "PC moduna geçiliyor…"), false);
        io.execute(() -> {
            try {
                Hid.get().setup(s);
                boolean ok = Hid.get().isReady(false) && Hid.get().mouseReady();
                say(ok ? L.t("● Ready · PC · mouse ✔", "● Hazır · PC · fare ✔") : L.t("Mouse could not be set up ✘", "Fare kurulamadı ✘"), !ok);
            } catch (IOException e) {
                say(L.t("Error: ", "Hata: ") + e.getMessage(), true);
            }
        });
    }

    // ---------- yapı taşları ----------

    private LinearLayout col() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private LinearLayout row(LinearLayout c) {
        LinearLayout r = new LinearLayout(this);
        r.setMotionEventSplittingEnabled(true);
        c.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return r;
    }

    private void gap(LinearLayout r, float w) {
        r.addView(new View(this), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w));
    }

    private LinearLayout.LayoutParams keyLp(float w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        return lp;
    }

    private LinearLayout.LayoutParams topCell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        lp.leftMargin = dp(6);
        return lp;
    }

    private Button baseBtn(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextSize(t.length() > 5 ? 10 : 13);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(0);
        b.setSingleLine(true);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private Button smallBtn(String t) {
        Button b = baseBtn(t);
        b.setTextSize(12);
        b.setPadding(dp(12), 0, dp(12), 0);
        Ui.pill(b, Ui.CARD, Ui.INK);
        return b;
    }

    private void keyLook(Button b, int fill, int text) {
        b.setBackground(Ui.rect(fill, dp(7)));
        b.setTextColor(text);
        b.setStateListAnimator(null);
        b.setElevation(0);
    }

    /** Normal tuş: basılıyken hedefte de basılı. */
    private Button key(LinearLayout r, String label, int code, float w) {
        Button b = baseBtn(label);
        keyLook(b, Ui.SOFT, Ui.INK);
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    keyLook(b, Ui.ACCENT2, Color.WHITE);
                    buzz();
                    keyDown(code);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    keyLook(b, Ui.SOFT, Ui.INK);
                    keyUp(code);
                    break;
            }
            return true;
        });
        r.addView(b, keyLp(w));
        return b;
    }

    /** Değiştirici: basılı tut + başka tuş · dokun = bir kerelik · uzun bas = kilit. */
    private void mod(LinearLayout r, String label, int bit, float w) {
        Button b = baseBtn(label);
        List<Button> list = modButtons.get(bit);
        if (list == null) { list = new ArrayList<>(); modButtons.put(bit, list); }
        list.add(b);
        final long[] t0 = {0};
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    t0[0] = SystemClock.uptimeMillis();
                    usedWhileHeld = false;
                    heldMods |= bit;
                    buzz();
                    paintLegends();
                    keyLook(b, Ui.ACCENT2, Color.WHITE);
                    push();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    heldMods &= ~bit;
                    if (!usedWhileHeld && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        Integer cur = sticky.get(bit);
                        int c = cur == null ? 0 : cur;
                        boolean longP = SystemClock.uptimeMillis() - t0[0] > 450;
                        sticky.put(bit, longP ? (c == 2 ? 0 : 2) : (c == 0 ? 1 : 0));
                    }
                    paintMods();
                    push();
                    break;
            }
            return true;
        });
        r.addView(b, keyLp(w));
    }

    private void paintMods() {
        paintLegends();
        for (Map.Entry<Integer, List<Button>> e : modButtons.entrySet()) {
            Integer st = sticky.get(e.getKey());
            int v = st == null ? 0 : st;
            for (Button b : e.getValue()) {
                if (v == 2) keyLook(b, Ui.ACCENT, Color.WHITE);
                else if (v == 1) keyLook(b, Ui.ACCENT2, Color.WHITE);
                else keyLook(b, Color.parseColor("#E2E2E6"), Ui.INK);
                String base = b.getText().toString().replace(" 🔒", "");
                b.setText(v == 2 ? base + " 🔒" : base);
            }
        }
    }
}
