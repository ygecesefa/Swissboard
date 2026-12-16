package com.emre.usbhid;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int REQ_OPEN = 1, REQ_BT_ON = 2, REQ_BT_VISIBLE = 3, REQ_BT_PERM = 4;
    private static final int MENU_SETTINGS = 1;

    private Settings s;
    private EditText box;
    private RadioGroup rg;
    private RadioButton rbText, rbDucky, rbLive;
    private TextView hidChip, status, current;
    private Button btnPlay, btnPause, btnStop, btnFromStart;
    private boolean applyingMode;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile Player player;
    private volatile boolean busy;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int accent() {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.colorAccent, tv, true);
        return tv.data;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        s = Settings.load(this);
        builtTr = L.tr;
        buildUi();
        handleShare(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            s = Settings.load(this); // ayarlar ekranından dönünce tazele
            if (builtTr != L.tr) { recreate(); return; } // dil değişti
            applyModeUi();
        }
        listenBluetooth();
        BtService.sync(this, s);
        refreshHidChip();
    }

    @Override
    protected void onPause() {
        super.onPause();
        storeBox();
        s.save(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    private void handleShare(Intent i) {
        if (i == null) return;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) { loadUri(i.getData()); return; }
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri st = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (st != null) { loadUri(st); return; }
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (t != null) setLoaded(t.toString(), L.t("Shared text", "Paylaşılan metin"));
        }
    }

    /** Dosya/paylaşım metnini kutuya koy ve 32 sınırına göre kontrol et. */
    private void setLoaded(String t, String what) {
        t = t.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        while (t.endsWith("\n")) t = t.substring(0, t.length() - 1);
        setMode(false);
        box.setText(t);
        storeBox();
        s.startLine = 1;
        s.save(this);
        refreshStartInfo();
        String[] ls = t.split("\n", -1);
        int max = 0, longL = 0, longN = 0, odd = 0, oddL = 0;
        int lim = s.maxLen > 0 ? s.maxLen : 32;
        for (int k = 0; k < ls.length; k++) {
            String l = ls[k];
            if (l.length() > max) max = l.length();
            if (l.length() > lim) { longN++; if (longL == 0) longL = k + 1; }
            for (int c = 0; c < l.length(); c++) {
                char ch = l.charAt(c);
                if (ch < 32 || ch > 126) { odd++; if (oddL == 0) oddL = k + 1; }
            }
        }
        StringBuilder m = new StringBuilder(what).append(": ").append(ls.length).append(L.t(" lines, ", " satır, "))
                .append(t.replace("\n", "").length()).append(L.t(" characters, longest ", " karakter, en uzun ")).append(max);
        boolean bad = false;
        if (s.nintendo && longN > 0) { m.append(" · ⚠ ").append(longN).append(L.t(" lines over " + lim + " (first: ", " satır " + lim + "'den uzun (ilki ")).append(longL).append(")"); bad = true; }
        if (s.nintendo && odd > 0) { m.append(" · ⚠ ").append(odd).append(L.t(" unusual characters (first on line ", " garip karakter (ilki satır ")).append(oddL).append(")"); bad = true; }
        if (!bad) m.append(" ✔");
        setStatus(m.toString(), bad);
    }

    private void loadUri(Uri u) {
        try (InputStream in = getContentResolver().openInputStream(u);
             BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 2_000_000) throw new IOException(L.t("file too large", "dosya çok büyük"));
            }
            setLoaded(sb.toString(), L.t("File", "Dosya"));
        } catch (Exception e) {
            setStatus(L.t("Could not read file: ", "Dosya okunamadı: ") + e.getMessage(), true);
        }
    }

    // ---------------- Arayüz ----------------

    private Button smallBtn(String t, View.OnClickListener c) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setOnClickListener(c);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(6), 0, dp(6), 0);
        return b;
    }

    private static LinearLayout.LayoutParams w(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
    }

    private View cleanItem;
    private boolean builtTr;
    private android.widget.Switch swMode;

    private void showMode() {
        applyingMode = true;
        swMode.setChecked(s.nintendo);
        applyingMode = false;
        swMode.setText(s.nintendo ? L.t("🎮 Switch · 32", "🎮 Switch · 32") : "💻 PC");
        showConnection();
    }

    // ---------------- Bağlantı: USB / Bluetooth ----------------

    private Button connBtn;

    private void showConnection() {
        if (connBtn == null) return;
        connBtn.setVisibility(s.nintendo ? View.GONE : View.VISIBLE);
        String t = L.t("🔌 USB cable", "🔌 USB kablosu");
        if (s.wireless()) {
            String h = BtHid.get(this).hostName();
            t = "📶 Bluetooth · " + (h.isEmpty() ? L.t("not connected", "bağlı değil") : h);
        }
        connBtn.setText(t + "  ▾");
    }

    private void listenBluetooth() {
        if (!BtService.supported()) return;
        BtHid.onChange = () -> ui.post(() -> { showConnection(); refreshHidChip(); });
    }

    private void pickConnection() {
        if (busy) { setStatus(L.t("Can't change the connection while playing.", "Oynatma sürerken bağlantı değiştirilemez."), true); return; }
        new android.app.AlertDialog.Builder(this)
                .setTitle(L.t("Connection to the PC", "PC bağlantısı"))
                .setItems(new String[]{L.t("🔌 USB cable (root, also works in BIOS)", "🔌 USB kablosu (root, BIOS'ta da çalışır)"),
                        L.t("📶 Bluetooth (wireless, no root)", "📶 Bluetooth (kablosuz, root gerekmez)")}, (d, i) -> {
                    if (i == 0) setBluetooth(false); else btChoose();
                }).show();
    }

    private void setBluetooth(boolean on) {
        s.bluetooth = on;
        s.save(this);
        BtService.sync(this, s);
        showConnection();
        refreshHidChip();
    }

    /** İzin ve Bluetooth açık mı diye bakar, sonra PC listesini gösterir. */
    private void btChoose() {
        if (!BtService.supported()) { setStatus(L.t("Bluetooth mode needs Android 9 or newer.", "Bluetooth modu Android 9 ve üstünü ister."), true); return; }
        if (!BtService.permitted(this)) {
            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_ADVERTISE"}, REQ_BT_PERM);
            return;
        }
        BtHid bt = BtHid.get(this);
        if (bt.adapter() == null) { setStatus(L.t("This phone has no Bluetooth.", "Bu telefonda Bluetooth yok."), true); return; }
        if (!bt.adapter().isEnabled()) {
            startActivityForResult(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT_ON);
            return;
        }
        setBluetooth(true);
        final java.util.List<android.bluetooth.BluetoothDevice> devs = bt.bonded();
        String[] items = new String[devs.size() + 1];
        items[0] = L.t("➕ Pair a new PC", "➕ Yeni PC eşleştir");
        for (int i = 0; i < devs.size(); i++) items[i + 1] = BtHid.name(devs.get(i));
        new android.app.AlertDialog.Builder(this)
                .setTitle(L.t("Bluetooth: choose the PC", "Bluetooth: PC'yi seç"))
                .setItems(items, (d, i) -> {
                    if (i == 0) btRun(L.t("Preparing the Bluetooth keyboard…", "Bluetooth klavye hazırlanıyor…"), () -> {
                        bt.ensureRegistered();
                        ui.post(() -> startActivityForResult(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                                .putExtra(android.bluetooth.BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180), REQ_BT_VISIBLE));
                    });
                    else btRun(L.t("Connecting to ", "Bağlanıyor: ") + items[i] + "…", () -> {
                        bt.switchTo(devs.get(i - 1));
                        setStatus(L.t("Bluetooth connected ✔", "Bluetooth bağlandı ✔"), false);
                    });
                }).show();
    }

    private interface BtJob { void run() throws IOException; }

    private void btRun(String msg, BtJob j) {
        setStatus(msg, false);
        new Thread(() -> {
            try { j.run(); } catch (IOException e) { setStatus(e.getMessage(), true); }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        super.onRequestPermissionsResult(req, p, r);
        if (req != REQ_BT_PERM) return;
        if (BtService.permitted(this)) btChoose();
        else setStatus(L.t("Bluetooth needs the “Nearby devices” permission (phone Settings → Apps → Swissboard).",
                "Bluetooth için “Yakındaki cihazlar” izni gerekli (telefon Ayarlar → Uygulamalar → Swissboard)."), true);
    }

    /** Switch (32 sınırı, kumanda) ⇄ PC (sınırsız, normal klavye). */
    private void setDeviceMode(boolean nin) {
        if (busy) { showMode(); setStatus(L.t("Can't change mode while playing.", "Oynatma sürerken mod değiştirilemez."), true); return; }
        if (nin == s.nintendo) return;
        storeBox();
        s.nintendo = nin;
        s.maxLen = nin ? 32 : 0;
        s.save(this);
        BtService.sync(this, s);
        showMode();
        setStatus(nin ? L.t("Switch mode: lines are typed in pieces of up to 32 characters.", "Switch modu: satırlar en fazla 32 karakterlik parçalarla yazılır.")
                : L.t("PC mode: normal USB keyboard, no 32-character limit.", "PC modu: normal USB klavye, 32 karakter sınırı yok."), false);
        new Thread(() -> {
            // Switch'ten çıkınca telefonun orijinal USB ayarlarını geri yükle; ▶ OYNAT gerekeni yeniden kurar.
            if (!nin) { try { Hid.get().teardown(); } catch (IOException ignored) {} }
            ui.post(this::refreshHidChip);
        }).start();
    }

    private RadioButton segment(String t) {
        RadioButton r = new RadioButton(this);
        r.setText(t);
        r.setId(View.generateViewId());
        r.setButtonDrawable(null);
        r.setGravity(Gravity.CENTER);
        r.setTextSize(14);
        r.setTypeface(null, Typeface.BOLD);
        r.setPadding(dp(20), dp(8), dp(20), dp(8));
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[]{android.R.attr.state_checked}, Ui.rect(Ui.INK, dp(20)));
        st.addState(new int[]{}, Ui.rect(Color.TRANSPARENT, dp(20)));
        r.setBackground(st);
        r.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Color.WHITE, Ui.INK2}));
        return r;
    }

    /** Switch 2 menüsündeki gibi: yuvarlak simge + altında küçük yazı. */
    private View dockItem(String icon, String label, View.OnClickListener c) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        Button b = new Button(this);
        b.setText(icon);
        b.setTextSize(19);
        b.setTextColor(Ui.INK);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(0);
        b.setOnClickListener(c);
        Ui.circle(b, Ui.SOFT);
        b.setElevation(0);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(48), dp(48));
        l.addView(b, bl);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(11);
        t.setTextColor(Ui.INK2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(4), 0, 0);
        l.addView(t);
        return l;
    }

    /** Anlık mod: tam fiziksel klavye ekranı (BIOS vb. için). */
    private void openLive() {
        applyModeUi(); // geri dönünce önceki mod seçili kalsın
        if (busy) { setStatus(L.t("Live keyboard can't be opened while playing.", "Oynatma sürerken anlık klavye açılamaz."), true); return; }
        storeBox();
        s.save(this);
        startActivity(new Intent(this, KeyboardActivity.class));
    }

    private void openSettings() {
        if (busy) { setStatus(L.t("Settings can't be opened while playing.", "Oynatma sürerken ayarlar açılamaz."), true); return; }
        storeBox();
        s.save(this);
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(dp(16), dp(12), dp(16), dp(10));

        // Üst çubuk: logo · başlık · HID durumu · ayarlar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        logo.setBackground(Ui.oval(Color.WHITE));
        logo.setClipToOutline(true);
        logo.setElevation(dp(2));
        top.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView title = new TextView(this);
        title.setText("Swissboard");
        title.setTextSize(19);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTextColor(Ui.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(dp(12), 0, 0, 0);
        top.addView(title, w(1));
        hidChip = new TextView(this);
        hidChip.setTextSize(13);
        hidChip.setTypeface(null, Typeface.BOLD);
        hidChip.setPadding(dp(12), dp(8), dp(12), dp(8));
        hidChip.setSingleLine(true);
        hidChip.setBackground(Ui.rect(Ui.CARD, dp(18)));
        hidChip.setElevation(Ui.dp(this, 1.5f));
        hidChip.setOnClickListener(v -> { if (!busy) new Thread(() -> doSetup()).start(); });
        top.addView(hidChip);
        Button gear = new Button(this);
        gear.setText("⚙");
        gear.setTextSize(20);
        gear.setTextColor(Ui.INK);
        gear.setPadding(0, 0, 0, 0);
        gear.setMinWidth(0); gear.setMinimumWidth(0); gear.setMinHeight(0); gear.setMinimumHeight(0);
        Ui.circle(gear, Ui.CARD);
        gear.setOnClickListener(v -> openSettings());
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(42), dp(42));
        gl.leftMargin = dp(10);
        top.addView(gear, gl);
        root.addView(top);

        // Mod seçimi (segment)
        rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.HORIZONTAL);
        rg.setBackground(Ui.rect(Color.parseColor("#DDDDE0"), dp(22)));
        rg.setPadding(dp(4), dp(4), dp(4), dp(4));
        rbText = segment(L.t("Text", "Metin"));
        rbDucky = segment("Ducky");
        rbLive = segment(L.t("Live", "Anlık"));
        rbText.setPadding(dp(14), dp(8), dp(14), dp(8));
        rbDucky.setPadding(dp(14), dp(8), dp(14), dp(8));
        rbLive.setPadding(dp(14), dp(8), dp(14), dp(8));
        rg.addView(rbText); rg.addView(rbDucky); rg.addView(rbLive);
        // Mod satırı: Metin/Ducky solda, Switch ⇄ PC düğmesi sağda
        LinearLayout modes = new LinearLayout(this);
        modes.setGravity(Gravity.CENTER_VERTICAL);
        modes.addView(rg);
        View sp = new View(this);
        modes.addView(sp, new LinearLayout.LayoutParams(0, 0, 1f)); // boş View WRAP_CONTENT ile tüm yüksekliği kaplıyordu
        swMode = new android.widget.Switch(this);
        swMode.setTextSize(14);
        swMode.setTypeface(null, Typeface.BOLD);
        swMode.setTextColor(Ui.INK);
        swMode.setSwitchPadding(dp(8));
        swMode.setPadding(dp(14), dp(6), dp(10), dp(6));
        swMode.setBackground(Ui.rect(Ui.CARD, dp(22)));
        swMode.setElevation(Ui.dp(this, 1.5f));
        swMode.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Ui.ACCENT, Color.parseColor("#F4F4F6")}));
        swMode.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Ui.ACCENT2, Color.parseColor("#C7C7CC")}));
        modes.addView(swMode);
        LinearLayout.LayoutParams rgl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rgl.topMargin = dp(14);
        rgl.bottomMargin = dp(10);
        root.addView(modes, rgl);

        // PC modunda bağlantı seçimi: USB kablosu ya da Bluetooth
        connBtn = new Button(this);
        Ui.pill(connBtn, Ui.CARD, Ui.INK);
        connBtn.setTextSize(14);
        connBtn.setSingleLine(true);
        connBtn.setOnClickListener(v -> pickConnection());
        LinearLayout.LayoutParams cnl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        cnl.bottomMargin = dp(10);
        root.addView(connBtn, cnl);

        // Yazı kartı
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        Ui.card(card);
        box = new EditText(this);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setHorizontallyScrolling(false);
        box.setTypeface(Typeface.MONOSPACE);
        box.setTextSize(14);
        box.setTextColor(Ui.INK);
        box.setHintTextColor(Color.parseColor("#B0B0B5"));
        box.setBackground(null);
        box.setPadding(0, 0, 0, 0);
        box.setVerticalScrollBarEnabled(true);
        card.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#ECECEF"));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dl.topMargin = dp(8);
        card.addView(div, dl);
        status = new TextView(this);
        status.setTextSize(13);
        status.setPadding(0, dp(6), 0, 0);
        card.addView(status);
        current = new TextView(this);
        current.setTypeface(Typeface.MONOSPACE);
        current.setTextSize(12);
        current.setTextColor(Ui.INK2);
        current.setSingleLine(true);
        current.setEllipsize(android.text.TextUtils.TruncateAt.START);
        card.addView(current);
        btnFromStart = smallBtn("", v -> { s.startLine = 1; s.save(this); refreshStartInfo(); });
        btnFromStart.setTextSize(12);
        btnFromStart.setTextColor(Ui.ACCENT);
        card.addView(btnFromStart, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        root.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Araç dock'u (Switch 2 menüsündeki yuvarlak simge sırası)
        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(6), dp(10), dp(6), dp(8));
        dock.setBackground(Ui.rect(Ui.CARD, dp(40)));
        dock.setElevation(Ui.dp(this, 1.5f));
        dock.addView(dockItem("📋", L.t("Paste", "Yapıştır"), v -> paste()), w(1));
        dock.addView(dockItem("🗑", L.t("Clear", "Sil"), v -> box.setText("")), w(1));
        cleanItem = dockItem("⏎", L.t("Clean", "Temizle"), v -> cleanEnters());
        dock.addView(cleanItem, w(1));
        dock.addView(dockItem("📂", L.t("File", "Dosya"), v -> openFile()), w(1));
        dock.addView(dockItem("🦆", L.t("To Ducky", "Ducky'ye"), v -> toDucky()), w(1));
        LinearLayout.LayoutParams dkl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dkl.topMargin = dp(12);
        root.addView(dock, dkl);

        // Kontrol satırı
        LinearLayout ctl = new LinearLayout(this);
        ctl.setGravity(Gravity.CENTER_VERTICAL);
        btnPlay = new Button(this);
        btnPlay.setText(L.t("▶  PLAY", "▶  OYNAT"));
        btnPlay.setTextSize(18);
        btnPlay.setTypeface(null, Typeface.BOLD);
        Ui.primary(btnPlay);
        btnPlay.setOnClickListener(v -> play());
        btnPause = new Button(this);
        btnPause.setText("❚❚");
        btnPause.setTextSize(18);
        btnPause.setTextColor(Ui.INK);
        Ui.circle(btnPause, Ui.CARD);
        btnPause.setOnClickListener(v -> togglePause());
        btnStop = new Button(this);
        btnStop.setText("■");
        btnStop.setTextSize(18);
        btnStop.setTextColor(Ui.INK);
        Ui.circle(btnStop, Ui.CARD);
        btnStop.setOnClickListener(v -> { Player p = player; if (p != null) p.stop = true; });
        ctl.addView(btnPlay, new LinearLayout.LayoutParams(0, dp(56), 1f));
        LinearLayout.LayoutParams cl1 = new LinearLayout.LayoutParams(dp(56), dp(56));
        cl1.leftMargin = dp(12);
        ctl.addView(btnPause, cl1);
        LinearLayout.LayoutParams cl2 = new LinearLayout.LayoutParams(dp(56), dp(56));
        cl2.leftMargin = dp(10);
        ctl.addView(btnStop, cl2);
        LinearLayout.LayoutParams ctll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctll.topMargin = dp(12);
        root.addView(ctl, ctll);

        // Alt ipucu çubuğu
        TextView hint = new TextView(this);
        hint.setText(L.t("⊕ Settings     Ⓐ Play", "⊕ Ayarlar     Ⓐ Oynat"));
        hint.setTextSize(12);
        hint.setTextColor(Ui.INK2);
        hint.setGravity(Gravity.END);
        hint.setPadding(0, dp(10), dp(4), 0);
        hint.setOnClickListener(v -> openSettings());
        root.addView(hint);

        setContentView(root);

        rg.setOnCheckedChangeListener((g, id) -> {
            if (applyingMode) return;
            if (id == rbLive.getId()) { openLive(); return; }
            setMode(id == rbDucky.getId());
        });
        swMode.setOnCheckedChangeListener((c, on) -> { if (!applyingMode) setDeviceMode(on); });
        applyModeUi();
        updateButtons();
        setStatus(L.t("Type or paste text and press ▶ PLAY. Settings: ⚙ top right.", "Yaz/yapıştır ve ▶ OYNAT'a bas. Ayarlar sağ üstte ⚙."), false);
    }

    private void applyModeUi() {
        applyingMode = true;
        (s.duckyMode ? rbDucky : rbText).setChecked(true);
        applyingMode = false;
        if (swMode != null) showMode();
        box.setText(s.duckyMode ? s.duckyBuf : s.textBuf);
        cleanItem.setVisibility(s.duckyMode ? View.GONE : View.VISIBLE);
        box.setHint(s.duckyMode
                ? L.t("Ducky Script…\nSTRING hello\nENTER\nDELAY 500\nGUI r\nPAD A   (Switch controller)", "Ducky Script…\nSTRING merhaba\nENTER\nDELAY 500\nGUI r\nPAD A   (Switch kumandası)")
                : L.t("Paste the text to type here…", "Yazılacak metni buraya yapıştır…"));
        refreshStartInfo();
    }

    private void storeBox() {
        if (box == null || s == null) return;
        if (s.duckyMode) s.duckyBuf = box.getText().toString();
        else s.textBuf = box.getText().toString();
    }

    private void setMode(boolean ducky) {
        if (ducky == s.duckyMode) return;
        storeBox();
        s.duckyMode = ducky;
        s.startLine = 1;
        s.save(this);
        applyModeUi();
    }

    private void refreshStartInfo() {
        if (btnFromStart == null) return;
        btnFromStart.setVisibility(s.startLine > 1 ? View.VISIBLE : View.GONE);
        btnFromStart.setText(L.t("Resume at line " + s.startLine + " · ↺ restart", "Kaldığı yer: " + s.startLine + ". satır · ↺ baştan al"));
    }

    private void refreshHidChip() {
        final boolean nin = s.nintendo;
        final String lay = s.keyMap().name;
        new Thread(() -> {
            boolean ok;
            try { ok = Hid.get().isReady(nin); } catch (IOException e) { ok = false; }
            final boolean r = ok;
            ui.post(() -> {
                String kb = nin ? "" : " · " + lay;
                hidChip.setText(r ? "● " + L.t("Ready", "Hazır") + kb : "○ " + L.t("Set up", "Kur"));
                hidChip.setTextColor(r ? Ui.OK : Ui.ERR);
            });
        }).start();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuItem it = menu.add(0, MENU_SETTINGS, 0, L.t("Settings", "Ayarlar"));
        it.setIcon(android.R.drawable.ic_menu_preferences);
        it.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_SETTINGS) {
            openSettings();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void paste() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData cd = cm.getPrimaryClip();
        if (cd != null && cd.getItemCount() > 0) {
            CharSequence t = cd.getItemAt(0).coerceToText(this);
            box.setText(t);
            s.startLine = 1;
            refreshStartInfo();
            setStatus(L.t("Pasted (" + t.length() + " characters).", "Yapıştırıldı (" + t.length() + " karakter)."), false);
        } else setStatus(L.t("Clipboard is empty.", "Pano boş."), true);
    }

    private void openFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/octet-stream", "application/x-lua"});
        try { startActivityForResult(i, REQ_OPEN); }
        catch (Exception e) { setStatus(L.t("Could not open file picker.", "Dosya seçici açılamadı."), true); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_BT_ON) { if (res == RESULT_OK) btChoose(); return; }
        if (req == REQ_BT_VISIBLE) {
            if (res == RESULT_CANCELED) setStatus(L.t("Pairing cancelled.", "Eşleştirme iptal edildi."), true);
            else setStatus(L.t("The phone is visible for 3 minutes. On the PC: Bluetooth settings → Add device → choose this phone, then confirm the code on both.\nAlready paired before? Remove the pairing on both first.",
                    "Telefon 3 dakika görünür. PC'de: Bluetooth ayarları → Cihaz ekle → bu telefonu seç, kodu iki tarafta da onayla.\nDaha önce eşleştiyse önce iki taraftan da eşleşmeyi sil."), false);
            return;
        }
        if (req != REQ_OPEN || res != RESULT_OK || data == null || data.getData() == null) return;
        loadUri(data.getData());
    }

    private void cleanEnters() {
        String before = box.getText().toString();
        if (before.trim().isEmpty()) { setStatus(L.t("Text box is empty.", "Kutu boş."), true); return; }
        int max = s.maxLen > 0 ? s.maxLen : 32;
        String after = Ducky.cleanEnters(before, max);
        box.setText(after);
        storeBox();
        s.startLine = 1;
        s.save(this);
        refreshStartInfo();
        int lb = before.split("\n", -1).length, la = after.split("\n", -1).length;
        setStatus(L.t("⏎ Cleaned: " + lb + " → " + la + " lines · " + Ducky.cleanJoined + " split pieces (" + max + " chars) joined · " + Ducky.cleanEmpty + " empty lines removed. Please check!",
                "⏎ Temizlendi: " + lb + " → " + la + " satır · " + Ducky.cleanJoined + " bölünmüş parça (" + max + " karakter) birleştirildi · " + Ducky.cleanEmpty + " boş satır silindi. Kontrol et!"), false);
    }

    private void toDucky() {
        if (s.duckyMode) { setStatus(L.t("You are already in Ducky mode. Switch to Text mode to convert text.", "Zaten Ducky modundasın. Metin moduna geçip metni çevirebilirsin."), true); return; }
        storeBox();
        if (s.textBuf.trim().isEmpty()) { setStatus(L.t("Enter some text first.", "Önce metin gir."), true); return; }
        s.startLine = 1;
        s.duckyBuf = Ducky.fromText(s.textBuf, s);
        s.duckyMode = true;
        s.save(this);
        applyModeUi();
        setStatus(L.t("Text converted to Ducky Script. Edit if you like, run with ▶ PLAY.", "Metin Ducky script'e çevrildi. İstersen düzenle, ▶ OYNAT ile çalıştır.")
                + (LineWrap.hardBreaks > 0 ? " ⚠ " + LineWrap.hardBreaks + L.t(" forced splits, please check!", " yerde zorla bölündü, kontrol et!") : ""),
                LineWrap.hardBreaks > 0);
    }

    private void setStatus(String t, boolean err) {
        ui.post(() -> {
            status.setText(t);
            status.setTextColor(err ? Ui.ERR : Ui.OK);
        });
    }

    private void updateButtons() {
        ui.post(() -> {
            Player p = player;
            btnPlay.setEnabled(!busy);
            btnPause.setEnabled(busy && p != null);
            btnStop.setEnabled(busy && p != null);
            btnPause.setText(p != null && p.paused ? "▶" : "❚❚");
            box.setEnabled(!busy);
            if (busy) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    private void togglePause() {
        Player p = player;
        if (p == null) return;
        p.paused = !p.paused;
        updateButtons();
    }

    /** HID'i kurar (arka plan iş parçacığında çağrılmalı). Başarılı mı döner. */
    private boolean doSetup() {
        setStatus(s.wireless() ? L.t("Connecting over Bluetooth…", "Bluetooth ile bağlanıyor…")
                : s.nintendo ? L.t("Setting up keyboard + Switch controller… (grant root)", "Klavye + Switch kumandası kuruluyor… (root izni ver)")
                : L.t("Setting up HID keyboard… (grant root)", "HID klavye kuruluyor… (root izni ver)"), false);
        boolean ok = false;
        try {
            RootShell.Result r = Hid.get().setup(s);
            ok = Hid.get().isReady(s.nintendo);
            setStatus(ok ? s.wireless() ? L.t("Bluetooth connected ✔", "Bluetooth bağlandı ✔") : L.t("HID ready ✔", "HID hazır ✔") : L.t("HID setup failed ✘\n", "HID kurulamadı ✘\n") + r.out, !ok);
        } catch (IOException e) {
            setStatus(L.t("Setup error: ", "Kurulum hatası: ") + e.getMessage(), true);
        }
        refreshHidChip();
        return ok;
    }

    private void play() {
        if (busy) return;
        storeBox();
        s.save(this);
        final boolean textMode = !s.duckyMode;
        String script;
        if (textMode) {
            if (s.textBuf.isEmpty()) { setStatus(L.t("Text box is empty.", "Kutu boş."), true); return; }
            script = Ducky.fromText(s.textBuf, s);
        } else {
            script = s.duckyBuf;
            if (script.trim().isEmpty()) { setStatus(L.t("Script is empty.", "Script boş."), true); return; }
        }
        Ducky.Program prog = Ducky.compile(script, s.keyMap(), s.nAPress);
        if (!prog.errors.isEmpty()) {
            StringBuilder sb = new StringBuilder(L.t("Script errors (", "Script hataları (") + prog.errors.size() + "):\n");
            for (int i = 0; i < Math.min(5, prog.errors.size()); i++) sb.append(prog.errors.get(i)).append('\n');
            setStatus(sb.toString().trim(), true);
            return;
        }
        if (!textMode && s.startLine > 1) {
            Ducky.Program cut = new Ducky.Program();
            for (Ducky.Op o : prog.ops)
                if (o.line >= s.startLine || o.type == Ducky.T_DEFDELAY) cut.ops.add(o);
            cut.usesPad = prog.usesPad;
            prog = cut;
        }
        if (prog.usesPad && !s.nintendo) {
            setStatus(L.t("Script uses PAD: enable Settings ⚙ > Nintendo mode.", "Script PAD komutu içeriyor: Ayarlar ⚙ > Nintendo modunu aç."), true);
            return;
        }
        final Ducky.Program fp = prog;
        final Settings fs = s;
        busy = true;
        player = null;
        updateButtons();
        new Thread(() -> {
            boolean ready;
            try { ready = Hid.get().isReady(fs.nintendo); } catch (IOException e) { ready = false; }
            if (!ready && !doSetup()) { busy = false; updateButtons(); return; }
            Player p = new Player(fs, new Player.Listener() {
                @Override public void status(String t, boolean err) { setStatus(t, err); }
                @Override public void current(String t) { ui.post(() -> current.setText(t)); }
                @Override public void cue() { beep(); }
                @Override public void finished(boolean ok, int tag, int line) {
                    int resume = textMode ? tag : line;
                    fs.startLine = ok ? 1 : Math.max(1, resume);
                    ui.post(() -> {
                        fs.save(MainActivity.this);
                        refreshStartInfo();
                        if (!ok && resume > 1)
                            status.append(L.t("\n▶ press again to resume at line " + resume + ".", "\n▶ tekrar basınca " + resume + ". satırdan devam eder."));
                    });
                }
            });
            player = p;
            updateButtons();
            p.run(fp, fs.startDelay);
            player = null;
            busy = false;
            updateButtons();
        }, "player").start();
    }

    private android.media.ToneGenerator tone;

    private void beep() {
        try {
            if (tone == null) tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 100);
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 300);
        } catch (Exception ignored) {}
        try {
            android.os.Vibrator v = (android.os.Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(200);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        Player p = player;
        if (p != null) p.stop = true;
        super.onDestroy();
    }
}
