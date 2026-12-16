package com.emre.usbhid;

import android.annotation.TargetApi;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Bluetooth klavye + fare (Android 9+, BluetoothHidDevice). Root ve PC'de ek program gerekmez.
 * Yaşam döngüsünü BtService yönetir: uygulama öndeyken ya da servis çalışırken kayıtlı kalır.
 */
@TargetApi(28)
final class BtHid {
    private static final int ID_KBD = 1, ID_MOUSE = 2;

    private static final byte[] DESC = hex(
        // Klavye (rapor 1): değiştiriciler, ayrılmış, LED çıkışı, 6 tuş
        "05 01 09 06 a1 01 85 01 05 07 19 e0 29 e7 15 00 25 01 75 01 95 08 81 02 95 01 75 08 81 03 95 05 75 01" +
        " 05 08 19 01 29 05 91 02 95 01 75 03 91 03 95 06 75 08 15 00 26 ff 00 05 07 19 00 2a ff 00 81 00 c0" +
        // Fare (rapor 2): 3 düğme, X, Y, tekerlek
        " 05 01 09 02 a1 01 85 02 09 01 a1 00 05 09 19 01 29 03 15 00 25 01 95 03 75 01 81 02 95 01 75 05 81 03" +
        " 05 01 09 30 09 31 09 38 15 81 25 7f 75 08 95 03 81 06 c0 c0");

    private static BtHid instance;

    static synchronized BtHid get(Context c) {
        if (instance == null) instance = new BtHid(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final BluetoothAdapter adapter;
    private BluetoothHidDevice proxy;
    private boolean wanted, proxyAsked;
    private volatile boolean registered;
    private volatile BluetoothDevice host;
    /** Bağlantı durumu değişince çağrılır (herhangi bir iş parçacığında). */
    static volatile Runnable onChange;

    private BtHid(Context c) {
        ctx = c;
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = m == null ? null : m.getAdapter();
    }

    private static byte[] hex(String s) {
        String[] p = s.trim().split("\\s+");
        byte[] r = new byte[p.length];
        for (int i = 0; i < p.length; i++) r[i] = (byte) Integer.parseInt(p[i], 16);
        return r;
    }

    BluetoothAdapter adapter() { return adapter; }

    boolean connected() { return host != null; }

    String hostName() { BluetoothDevice d = host; return d == null ? "" : name(d); }

    static String name(BluetoothDevice d) {
        try { String n = d.getName(); return n == null || n.isEmpty() ? d.getAddress() : n; }
        catch (SecurityException e) { return d.getAddress(); }
    }

    List<BluetoothDevice> bonded() {
        try { return new ArrayList<>(adapter.getBondedDevices()); }
        catch (RuntimeException e) { return new ArrayList<>(); }
    }

    private static void changed() { Runnable r = onChange; if (r != null) r.run(); }

    /** Klavyeyi Bluetooth'a kaydet (zaten kayıtlıysa bir şey yapmaz). */
    synchronized void start() {
        wanted = true;
        if (adapter == null || registered) return;
        try {
            if (!adapter.isEnabled()) return;
            if (proxy != null) { register(); return; }
            if (proxyAsked) return;
            proxyAsked = adapter.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile p) {
                    synchronized (BtHid.this) {
                        proxy = (BluetoothHidDevice) p;
                        if (wanted) register();
                    }
                }
                @Override public void onServiceDisconnected(int profile) { // Bluetooth kapandı
                    synchronized (BtHid.this) { proxy = null; registered = false; host = null; }
                    changed();
                }
            }, BluetoothProfile.HID_DEVICE);
        } catch (SecurityException ignored) {} // izin yok: setup() anlaşılır hata verir
    }

    private void register() {
        try {
            proxy.registerApp(new BluetoothHidDeviceAppSdpSettings("Swissboard", "Keyboard and touchpad", "Swissboard",
                    BluetoothHidDevice.SUBCLASS1_COMBO, DESC), null, null, Runnable::run, callback);
        } catch (SecurityException ignored) {}
    }

    synchronized void stop() {
        wanted = false;
        BluetoothDevice d = host;
        host = null;
        registered = false;
        if (proxy != null) {
            try {
                if (d != null) proxy.disconnect(d);
                proxy.unregisterApp();
            } catch (SecurityException ignored) {}
        }
        changed();
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice d, boolean reg) {
            registered = reg;
            if (!reg) host = null;
            changed();
        }

        @Override public void onConnectionStateChanged(BluetoothDevice d, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = d;
                saveHost(ctx, d.getAddress());
            } else if (state == BluetoothProfile.STATE_DISCONNECTED && d.equals(host)) {
                host = null;
            }
            changed();
        }

        @Override public void onGetReport(BluetoothDevice d, byte type, byte id, int size) {
            try {
                if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && (id == ID_KBD || id == ID_MOUSE))
                    proxy.replyReport(d, type, id, new byte[id == ID_KBD ? 8 : 4]);
                else proxy.reportError(d, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            } catch (RuntimeException ignored) {}
        }

        @Override public void onSetReport(BluetoothDevice d, byte type, byte id, byte[] data) {
            try { proxy.reportError(d, BluetoothHidDevice.ERROR_RSP_SUCCESS); } catch (RuntimeException ignored) {}
        }
    };

    static void saveHost(Context c, String addr) {
        c.getSharedPreferences("ayar", Context.MODE_PRIVATE).edit().putString("btHost", addr).apply();
    }

    static String savedHost(Context c) {
        return c.getSharedPreferences("ayar", Context.MODE_PRIVATE).getString("btHost", "");
    }

    /** Kayıt tamamlanana kadar bekler. Arka plan iş parçacığında çağrılmalı. */
    void ensureRegistered() throws IOException {
        if (adapter == null) throw new IOException(L.t("this phone has no Bluetooth", "bu telefonda Bluetooth yok"));
        if (!BtService.permitted(ctx)) throw new IOException(L.t("Bluetooth permission missing: tap the connection button on the main screen",
                "Bluetooth izni yok: ana ekranda bağlantı düğmesine dokun"));
        if (!adapter.isEnabled()) throw new IOException(L.t("Bluetooth is off", "Bluetooth kapalı"));
        start();
        long end = SystemClock.uptimeMillis() + 6000;
        while (!registered && SystemClock.uptimeMillis() < end) SystemClock.sleep(50);
        if (!registered) throw new IOException(L.t("the phone didn't enable its Bluetooth keyboard role (some phones disable it, or another keyboard app is using it)",
                "telefon Bluetooth klavye özelliğini açmadı (bazı telefonlarda kapalıdır ya da başka bir klavye uygulaması kullanıyordur)"));
    }

    /** Son kullanılan PC'ye bağlan. Arka plan iş parçacığında çağrılmalı. */
    void connect() throws IOException {
        if (connected()) return;
        ensureRegistered();
        String addr = savedHost(ctx);
        if (addr.isEmpty()) throw new IOException(L.t("no PC paired yet: tap the connection button on the main screen",
                "henüz PC eşleştirilmedi: ana ekranda bağlantı düğmesine dokun"));
        try {
            BluetoothDevice d = adapter.getRemoteDevice(addr);
            proxy.connect(d);
            long end = SystemClock.uptimeMillis() + 10000;
            while (!connected() && SystemClock.uptimeMillis() < end) SystemClock.sleep(50);
            if (!connected()) throw new IOException(L.t("could not connect to ", "bağlanılamadı: ") + name(d)
                    + L.t(". Is its Bluetooth on? If it was paired before, remove the pairing on both devices and pair again.",
                    ". Bluetooth'u açık mı? Daha önce eşleştiyse iki cihazdan da eşleşmeyi silip yeniden eşleştir."));
        } catch (RuntimeException e) {
            throw new IOException(L.t("Bluetooth error: ", "Bluetooth hatası: ") + e.getMessage());
        }
    }

    void switchTo(BluetoothDevice d) throws IOException {
        BluetoothDevice old = host;
        if (old != null && !old.equals(d)) {
            try { proxy.disconnect(old); } catch (RuntimeException ignored) {}
            long end = SystemClock.uptimeMillis() + 3000;
            while (connected() && SystemClock.uptimeMillis() < end) SystemClock.sleep(50);
        }
        saveHost(ctx, d.getAddress());
        connect();
    }

    void keys(int mod, int... keys) throws IOException {
        byte[] r = new byte[8];
        r[0] = (byte) mod;
        for (int i = 0; i < keys.length && i < 6; i++) r[2 + i] = (byte) keys[i];
        send(ID_KBD, r);
    }

    void mouse(int buttons, int dx, int dy, int wheel) throws IOException {
        send(ID_MOUSE, new byte[]{(byte) (buttons & 7), (byte) dx, (byte) dy, (byte) wheel});
    }

    private void send(int id, byte[] data) throws IOException {
        for (int i = 0; i < 10; i++) {
            BluetoothDevice d = host;
            BluetoothHidDevice p = proxy;
            if (d == null || p == null) break;
            try { if (p.sendReport(d, id, data)) return; }
            catch (RuntimeException e) { break; }
            SystemClock.sleep(10); // kuyruk doluysa kısa bekle
        }
        throw new Hid.NotConnected(L.t("Bluetooth is not connected. Nothing was sent.", "Bluetooth bağlı değil. Hiçbir şey gönderilmedi."));
    }
}
