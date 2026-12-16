package com.emre.usbhid;

import java.io.IOException;

/**
 * USB HID gadget (ConfigFS, kelexine/hid-gadget-module yöntemi).
 *  - Klavye : functions/hid.gs1 -> /dev/hidg0
 *  - Nintendo modunda ek olarak Switch kumandası (HORI uyumlu): functions/hid.pad -> /dev/hidg1
 *    Kumanda arayüzü 0, klavye arayüzü 1 olur (eski script'teki sırayla aynı).
 * Tüm işlemler kalıcı bir "su" kabuğu üzerinden yapılır.
 */
public class Hid {
    private static final Hid INSTANCE = new Hid();
    public static Hid get() { return INSTANCE; }

    public static final String KBD = "/dev/hidg0";
    public static final String PAD = "/dev/hidg1";
    /** Fare düğümü: hidg numarası değişebildiği için fonksiyonun kendi dev numarasından oluşturulur. */
    public static final String MOUSE = "/dev/hidg_mouse";
    private static final String SAVED = "/data/local/tmp/usbklavye_saved";

    // Standart boot klavye (modüldeki keyboard-desc.bin ile aynı)
    private static final int[] KBD_DESC = hex(
        "05 01 09 06 a1 01 05 07 19 e0 29 e7 15 00 25 01 75 01 95 08 81 02 95 01 75 08 81 03 95 05 75 01" +
        " 05 08 19 01 29 05 91 02 95 01 75 03 91 03 95 06 75 08 15 00 25 65 05 07 19 00 29 65 81 00 c0");
    // PC modu: aynı klavye, ama tuş aralığı 0-255 (Brezilya/Japon ek tuşları 0x87, 0x89 için)
    private static final int[] KBD_DESC_PC = hex(
        "05 01 09 06 a1 01 05 07 19 e0 29 e7 15 00 25 01 75 01 95 08 81 02 95 01 75 08 81 03 95 05 75 01" +
        " 05 08 19 01 29 05 91 02 95 01 75 03 91 03 95 06 75 08 15 00 26 ff 00 05 07 19 00 2a ff 00 81 00 c0");
    // Standart boot fare: 3 düğme, göreli X/Y, tekerlek (4 bayt rapor)
    private static final int[] MOUSE_DESC = hex(
        "05 01 09 02 a1 01 09 01 a1 00 05 09 19 01 29 03 15 00 25 01 95 03 75 01 81 02 95 01 75 05 81 03" +
        " 05 01 09 30 09 31 09 38 15 81 25 7f 75 08 95 03 81 06 c0 c0");
    // Switch kumandası (eski script'teki GAMEPAD_DESCRIPTOR ile aynı)
    private static final int[] PAD_DESC = hex(
        "05 01 09 05 a1 01 15 00 25 01 35 00 45 01 75 01 95 10 05 09 19 01 29 10" +
        " 81 02 05 01 25 07 46 3b 01 75 04 95 01 65 14 09 39 81 42 65 00 95 01 81" +
        " 01 26 ff 00 46 ff 00 09 30 09 31 09 32 09 35 75 08 95 04 81 02 06 00 ff" +
        " 09 20 95 01 81 02 0a 21 26 95 08 91 02 c0");

    // Switch kumanda tuşları
    public static final int BTN_Y = 0x01, BTN_B = 0x02, BTN_A = 0x04, BTN_X = 0x08,
            BTN_L = 0x10, BTN_R = 0x20, BTN_ZL = 0x40, BTN_ZR = 0x80,
            BTN_MINUS = 0x100, BTN_PLUS = 0x200, BTN_LSTICK = 0x400, BTN_RSTICK = 0x800,
            BTN_HOME = 0x1000, BTN_CAPTURE = 0x2000;
    public static final int HAT_NONE = 8;

    private final RootShell sh = new RootShell();
    private boolean kbdOpen = false, padOpen = false, mouseOpen = false;

    private static int[] hex(String s) {
        String[] p = s.trim().split("\\s+");
        int[] r = new int[p.length];
        for (int i = 0; i < p.length; i++) r[i] = Integer.parseInt(p[i], 16);
        return r;
    }

    private static String oct(int[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int b : bytes) sb.append('\\').append(String.format("%03o", b & 0xff));
        return sb.toString();
    }

    private static final String COMMON = String.join("\n",
        "G=/config/usb_gadget/g1",
        "[ -d /config/usb_gadget ] || mount -t configfs none /config 2>/dev/null",
        "C=''; for c in b.1 c.1; do [ -d $G/configs/$c ] && { C=$G/configs/$c; break; }; done",
        "[ -z \"$C\" ] && for d in $G/configs/*; do [ -d \"$d\" ] && { C=$d; break; }; done",
        "U=$(cat $G/UDC 2>/dev/null)",
        "[ -z \"$U\" ] && U=$(ls /sys/class/udc | head -n1)",
        "mk() { [ -e /dev/hidg$1 ] || { [ -f /sys/class/hidg/hidg$1/dev ] && mknod /dev/hidg$1 c $(cut -d: -f1 /sys/class/hidg/hidg$1/dev) $(cut -d: -f2 /sys/class/hidg/hidg$1/dev); }; chmod 666 /dev/hidg$1 2>/dev/null; }",
        "mkfn() { F=$G/functions/$1; mkdir -p $F && echo $2 > $F/protocol && echo $3 > $F/subclass && echo $4 > $F/report_length && printf \"$5\" > $F/report_desc; }",
        "");

    private static String setupScript(Settings s) {
        if (!s.nintendo) {
            return COMMON + String.join("\n",
                "if [ ! -d $G ]; then echo \"" + L.t("ERROR: $G missing (kernel lacks ConfigFS gadget support)", "HATA: $G yok (çekirdek ConfigFS gadget desteklemiyor)") + "\"; false; else",
                "echo \"config: $C  UDC: $U\"",
                "echo '' > $G/UDC 2>/dev/null; sleep 1",
                "rm -f $C/hid.gs1 $C/hid.pad $C/hid.mouse 2>/dev/null; rmdir $G/functions/hid.pad 2>/dev/null; rmdir $G/functions/hid.mouse 2>/dev/null; rmdir $G/functions/hid.gs1 2>/dev/null",
                "mkfn hid.gs1 1 1 8 '" + oct(KBD_DESC_PC) + "' && ln -s $G/functions/hid.gs1 $C/hid.gs1 || echo '" + L.t("ERROR: could not create HID function (CONFIG_USB_CONFIGFS_F_HID may be missing)", "HATA: hid fonksiyonu oluşturulamadı (CONFIG_USB_CONFIGFS_F_HID yok olabilir)") + "'",
                "mkfn hid.mouse 2 1 4 '" + oct(MOUSE_DESC) + "' && ln -s $G/functions/hid.mouse $C/hid.mouse || echo '" + L.t("WARNING: mouse function could not be created", "UYARI: fare fonksiyonu oluşturulamadı") + "'",
                "echo \"$U\" > $G/UDC || echo '" + L.t("ERROR: could not bind UDC", "HATA: UDC bağlanamadı") + "'",
                "sleep 1; mk 0; ls -l " + KBD,
                "rm -f " + MOUSE + "; D=$(cat $G/functions/hid.mouse/dev 2>/dev/null); [ -n \"$D\" ] && mknod " + MOUSE + " c ${D%%:*} ${D##*:} && chmod 666 " + MOUSE + " && ls -l " + MOUSE,
                "fi");
        }
        String vid = s.vid.trim(), pid = s.pid.trim();
        return COMMON + String.join("\n",
            "S=" + SAVED,
            "if [ ! -d $G ]; then echo \"" + L.t("ERROR: $G missing", "HATA: $G yok") + "\"; false; else",
            "echo \"config: $C  UDC: $U\"",
            // ilk seferde orijinal USB ayarlarını kaydet (geri dönmek için)
            "if [ ! -f $S ]; then { echo \"VID $(cat $G/idVendor)\"; echo \"PID $(cat $G/idProduct)\";" +
                " echo \"CLS $(cat $G/bDeviceClass)\"; echo \"SUB $(cat $G/bDeviceSubClass)\"; echo \"PRO $(cat $G/bDeviceProtocol)\";" +
                " for l in $C/*; do [ -L \"$l\" ] && echo \"LNK $(basename $l) $(readlink $l)\"; done; } > $S; fi",
            "echo '' > $G/UDC 2>/dev/null; sleep 1",
            (s.nIsolate
                ? "for l in $C/*; do [ -L \"$l\" ] && rm -f \"$l\"; done"
                : "for l in $C/hid.*; do [ -L \"$l\" ] && rm -f \"$l\"; done"),
            "for f in $G/functions/hid.*; do [ -d \"$f\" ] && rmdir \"$f\" 2>/dev/null; done",
            "echo " + vid + " > $G/idVendor; echo " + pid + " > $G/idProduct",
            "echo 0 > $G/bDeviceClass; echo 0 > $G/bDeviceSubClass; echo 0 > $G/bDeviceProtocol",
            // önce klavye (hidg0), sonra kumanda (hidg1); bağlarken kumanda önce (arayüz 0)
            "mkfn hid.gs1 1 1 8 '" + oct(KBD_DESC) + "' || echo '" + L.t("ERROR: keyboard function", "HATA: klavye fonksiyonu") + "'",
            "mkfn hid.pad 0 0 64 '" + oct(PAD_DESC) + "' || echo '" + L.t("ERROR: controller function", "HATA: kumanda fonksiyonu") + "'",
            "ln -s $G/functions/hid.pad $C/hid.pad; ln -s $G/functions/hid.gs1 $C/hid.gs1",
            "echo \"$U\" > $G/UDC || echo '" + L.t("ERROR: could not bind UDC", "HATA: UDC bağlanamadı") + "'",
            "sleep 1; mk 0; mk 1",
            "echo \"VID/PID: $(cat $G/idVendor)/$(cat $G/idProduct)\"; ls $C",
            "fi");
    }

    private static String teardownScript() {
        return COMMON + String.join("\n",
            "S=" + SAVED,
            "echo '' > $G/UDC 2>/dev/null; sleep 1",
            "for c in $G/configs/*; do for l in $c/hid.*; do [ -L \"$l\" ] && rm -f \"$l\"; done; done",
            "rmdir $G/functions/hid.pad 2>/dev/null; rmdir $G/functions/hid.mouse 2>/dev/null; rmdir $G/functions/hid.gs1 2>/dev/null; rm -f " + MOUSE,
            "if [ -f $S ]; then",
            "  while read k a b; do case $k in",
            "    VID) echo $a > $G/idVendor;; PID) echo $a > $G/idProduct;;",
            "    CLS) echo $a > $G/bDeviceClass;; SUB) echo $a > $G/bDeviceSubClass;; PRO) echo $a > $G/bDeviceProtocol;;",
            "    LNK) [ -e \"$C/$a\" ] || ln -s \"$b\" \"$C/$a\" 2>/dev/null;;",
            "  esac; done < $S",
            "  rm -f $S",
            "fi",
            "echo \"$U\" > $G/UDC",
            "echo '" + L.t("Back to normal USB mode.", "Normal USB moduna dönüldü.") + "'");
    }

    /** null = USB kablosu (root), değilse Bluetooth. */
    private volatile BtHid bt;

    static void route(android.content.Context c, boolean wireless) {
        INSTANCE.bt = wireless ? BtHid.get(c) : null;
    }

    public synchronized RootShell.Result checkRoot() throws IOException { return sh.run("id", 20000); }

    /** Gerekli cihaz dosyaları var mı? */
    public synchronized boolean isReady(boolean needPad) throws IOException {
        BtHid b = bt;
        if (b != null && !needPad) return b.connected();
        String c = "[ -c " + KBD + " ] && [ -L /config/usb_gadget/g1/configs/*/hid.gs1 ]";
        if (needPad) c += " && [ -c " + PAD + " ] && [ -L /config/usb_gadget/g1/configs/*/hid.pad ]";
        else c += " && ! [ -L /config/usb_gadget/g1/configs/*/hid.pad ]";
        return sh.run(c, 15000).ok();
    }

    /** Fare (yalnız PC modunda kurulur) hazır mı? */
    public synchronized boolean mouseReady() throws IOException {
        BtHid b = bt;
        if (b != null) return true;
        return sh.run("[ -c " + MOUSE + " ] && [ -L /config/usb_gadget/g1/configs/*/hid.mouse ]", 15000).ok();
    }

    public synchronized RootShell.Result setup(Settings s) throws IOException {
        BtHid b = bt;
        if (b != null) { b.connect(); return new RootShell.Result(0, "Bluetooth: " + b.hostName()); }
        closeFds();
        RootShell.Result id = checkRoot();
        if (!id.out.contains("uid=0")) throw new IOException(L.t("could not get root: ", "root alınamadı: ") + id.out);
        statePath = null;
        return sh.run(setupScript(s), 40000);
    }

    public synchronized RootShell.Result teardown() throws IOException {
        closeFds();
        statePath = null;
        return sh.run(teardownScript(), 40000);
    }

    private void openKbd() throws IOException {
        if (kbdOpen && sh.isAlive()) return;
        RootShell.Result r = sh.run("exec 3>" + KBD, 5000);
        if (!r.ok()) throw new IOException(KBD + L.t(" could not be opened: ", " açılamadı: ") + r.out);
        kbdOpen = true;
    }

    private void openPad() throws IOException {
        if (padOpen && sh.isAlive()) return;
        RootShell.Result r = sh.run("exec 4>" + PAD, 5000);
        if (!r.ok()) throw new IOException(PAD + L.t(" could not be opened (did you run 'Set up HID' in Nintendo mode?): ", " açılamadı (Nintendo modunda 'HID Kur' yaptın mı?): ") + r.out);
        padOpen = true;
    }

    private void openMouse() throws IOException {
        if (mouseOpen && sh.isAlive()) return;
        RootShell.Result r = sh.run("exec 5>" + MOUSE, 5000);
        if (!r.ok()) throw new IOException(L.t("mouse could not be opened (PC mode → Set up HID): ", "fare açılamadı (PC modu → HID Kur): ") + r.out);
        mouseOpen = true;
    }

    public synchronized void closeFds() {
        if (sh.isAlive()) {
            try { sh.run("exec 3>&- 4>&- 5>&-", 3000); } catch (IOException ignored) {}
        }
        kbdOpen = padOpen = mouseOpen = false;
    }

    private static final String KBD_RELEASE = oct(new int[8]);

    public synchronized void report(int mod, int key) throws IOException {
        BtHid b = bt;
        if (b != null) { b.keys(mod, key); return; }
        openKbd();
        write("printf '" + oct(new int[]{mod, 0, key, 0, 0, 0, 0, 0}) + "' >&3");
    }

    /** Aynı anda en fazla 6 tuş (6KRO boot raporu). */
    public synchronized void reportKeys(int mod, int[] keys) throws IOException {
        BtHid b = bt;
        if (b != null) { b.keys(mod, keys); return; }
        openKbd();
        int[] r = new int[8];
        r[0] = mod & 0xff;
        for (int i = 0; i < keys.length && i < 6; i++) r[2 + i] = keys[i] & 0xff;
        write("printf '" + oct(r) + "' >&3");
    }

    public synchronized void release() throws IOException {
        BtHid b = bt;
        if (b != null) { b.keys(0); return; }
        openKbd();
        write("printf '" + KBD_RELEASE + "' >&3");
    }

    public synchronized void tap(int mod, int key) throws IOException {
        BtHid b = bt;
        if (b != null) {
            if (mod != 0) { b.keys(mod); android.os.SystemClock.sleep(8); }
            b.keys(mod, key);
            android.os.SystemClock.sleep(12);
            b.keys(0);
            android.os.SystemClock.sleep(8);
            return;
        }
        openKbd();
        String cmd = "";
        if (mod != 0) cmd = "printf '" + oct(new int[]{mod, 0, 0, 0, 0, 0, 0, 0}) + "' >&3 && ";
        write(cmd + "printf '" + oct(new int[]{mod, 0, key, 0, 0, 0, 0, 0}) + "' >&3 && printf '" + KBD_RELEASE + "' >&3");
    }

    /** Fare raporu: düğmeler (bit0 sol, bit1 sağ, bit2 orta), dx, dy, tekerlek (-127..127). */
    public synchronized void mouse(int buttons, int dx, int dy, int wheel) throws IOException {
        BtHid b = bt;
        if (b != null) { b.mouse(buttons, clamp(dx), clamp(dy), clamp(wheel)); return; }
        openMouse();
        write("printf '" + oct(new int[]{buttons & 7, clamp(dx), clamp(dy), clamp(wheel)}) + "' >&5");
    }

    private static int clamp(int v) { return Math.max(-127, Math.min(127, v)) & 0xff; }

    /** Kumanda raporu: butonlar (u16 LE), hat, lx, ly, rx, ry, 0 */
    public synchronized void pad(int buttons, int hat) throws IOException {
        openPad();
        int[] r = {buttons & 0xff, (buttons >> 8) & 0xff, hat, 0x80, 0x80, 0x80, 0x80, 0};
        write("printf '" + oct(r) + "' >&4");
    }

    /** Hedef (PC/Switch) USB cihazını kabul etmediyse yazma: bazı çekirdekler bağlantı yokken hidg'ye yazınca çöküyor. */
    public static class NotConnected extends IOException {
        public NotConnected(String m) { super(m); }
    }

    private String statePath;

    private String statePath() throws IOException {
        if (statePath != null) return statePath;
        RootShell.Result r = sh.run("U=$(cat /config/usb_gadget/g1/UDC 2>/dev/null); [ -z \"$U\" ] && U=$(ls /sys/class/udc | head -n1); echo /sys/class/udc/$U/state", 5000);
        String p = r.out.trim();
        if (p.endsWith("/state") && !p.contains("//")) statePath = p;
        return p;
    }

    /** USB durumu: configured = hedef cihazı kabul etti. */
    public synchronized String usbState() throws IOException {
        BtHid b = bt;
        if (b != null) return b.connected() ? "configured" : "bluetooth";
        RootShell.Result r = sh.run("cat " + statePath() + " 2>/dev/null", 5000);
        return r.out.trim();
    }

    private void write(String cmd) throws IOException {
        RootShell.Result r;
        String sp = statePath();
        String guarded = "read st < " + sp + " 2>/dev/null; if [ \"$st\" = configured ]; then " + cmd + "; else echo \"NOTCONF $st\"; false; fi";
        try {
            r = sh.run(guarded, 5000);
        } catch (IOException e) {
            kbdOpen = padOpen = mouseOpen = false;
            throw e;
        }
        if (!r.ok()) {
            if (r.out.startsWith("NOTCONF")) {
                String st = r.out.substring(7).trim();
                throw new NotConnected(L.t("Not connected: the PC/console hasn't accepted the USB device (USB state: ",
                        "Bağlı değil: PC/konsol USB cihazını kabul etmedi (USB durumu: ")
                        + (st.isEmpty() ? "?" : st) + L.t("). Nothing was sent. Plug the cable into a running PC.",
                        "). Hiçbir şey gönderilmedi. Kabloyu açık bir PC'ye tak."));
            }
            kbdOpen = padOpen = mouseOpen = false;
            throw new IOException(L.t("write error: ", "yazma hatası: ") + (r.out.isEmpty() ? L.t("code ", "kod ") + r.code : r.out)
                    + L.t("\nIs the USB cable connected? If needed: Settings > Set up HID.", "\nUSB kablosu takılı mı? Gerekirse Ayarlar > HID Kur."));
        }
    }

    public synchronized void close() {
        closeFds();
        sh.close();
    }
}
