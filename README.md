<p align="center"><img src="icon.png" width="160" alt="Switchboard icon"></p>

# ⌨️ Switchboard

**An Android app that turns your phone into a virtual USB keyboard — and, when needed, a Nintendo Switch controller — for any device you plug it into.**

Paste text on the phone and press ▶ PLAY. The target device thinks it is talking to a real USB keyboard, and the text is typed line by line, key by key, like a human would.

> 🎮 **Built with Nintendo Switch 2 in mind.** Nintendo mode is designed around the Switch on-screen keyboard: its 32-character limit, confirming with `+ +`, and reopening the keyboard with the controller. It also works with Switch 1, PCs and other USB hosts.

> ⚠️ **Root required.** The app reconfigures the phone's USB gadget (ConfigFS) as root.

---

## 🎯 Where can I use it?

| Target device | What it sees |
| --- | --- |
| **Nintendo Switch 2** ⭐ | USB keyboard + HORI-compatible wired controller |
| **Nintendo Switch 1** | USB keyboard + HORI-compatible wired controller |
| **PC** (Windows / Linux / macOS, BIOS/UEFI) | Standard USB keyboard + mouse |
| **Other devices** (TV boxes, consoles, tablets, Raspberry Pi…) | Standard USB keyboard (boot keyboard) |

No drivers needed: the phone shows up as a standard **USB HID boot keyboard** that every operating system understands.

---

## ✨ Features

### 1. Clean main screen
- Large text area with **▶ Play · ⏸ Pause · ■ Stop** on one screen.
- **🎮 Switch ⇄ 💻 PC toggle** right on the main screen (Switch by default): Switch mode types in pieces of up to 32 characters with the controller flow; PC mode is a plain USB keyboard with no length limit.
- One-tap switch between **Text**, **Ducky** and **Live** modes.
- Quick buttons: **Paste · Clear · File · → Ducky**.
- HID status chip — tap it to set up the gadget.
- Live view of the line and character being typed.
- **Resume where you left off:** if you stop, the app remembers the line; “↺ restart” resets it.
- Keeps the screen on while typing.
- All settings live behind the ⚙ gear icon, so the main screen stays simple.
- Light theme inspired by the Switch 2 home menu: white rounded cards and a round icon dock.
- **English by default, Turkish available** (Settings → Language / Dil).

### 2. Getting text in
- **Open .txt / .lua files directly** (File button, “Open with” or “Share → Switchboard”).
- Accepts **shared text** from other apps.
- Automatic check after loading: **line count, total characters, longest line**. Lines over 32 characters or hidden/unusual characters are flagged with ⚠ and the first offending line.
- Invisible characters (BOM, zero-width space), Windows line endings, smart quotes and long dashes are cleaned up automatically.
- **⏎ Clean:** re-joins lines that were split into 32-character pieces and drops empty lines.

### 3. Human-like typing
- Speed presets: **Normal human (default)**, Very slow, Slow, Fast typist, Switch (32 ms), Custom.
- 9 tunable values: min/max delay between keys, min/max key hold time, extra pause at word end, pause at line end, random break chance and duration.
- Every keystroke behaves like a real keyboard: modifier (Shift/AltGr) first, then the key, held for a random time, then released.
- Countdown before starting (5 s by default).

### 4. Keyboard layouts
- **560 layouts and variants** covering 130+ languages: US, UK, Turkish Q/F, German, French, Spanish, Italian, Portuguese, Nordic, Polish, Russian, Greek, Arabic, Hebrew, Japanese, Dvorak, Colemak and many more, in a searchable list.
- **Dead keys** are handled automatically: `ê` is typed as `^` then `e`.
- Pick the layout that is active **on the target device**: a USB keyboard sends key positions, and the target decides the letter.
- Nintendo mode always types Text/Ducky with the US layout.
- Optional transliteration of Turkish letters (ş→s, ı→i …).

### 5. Text mode options
- Press Enter after each line.
- Skip leading indentation.
- **Line length limit:** long lines are split at code-safe points, never inside a word or a "string".
- Choose the starting line.
- Optional key to press when finished: Enter, Numpad Enter, Ctrl+Enter or Tab + Enter.

### 6. Ducky Script
- `REM`, `STRING`, `STRINGLN`, `DELAY`, `DEFAULTDELAY`, `REPEAT` and key combos (`CTRL ALT DELETE`, `GUI r`, `ALTGR q` …).
- F1–F12, arrow keys, Tab, Esc, Backspace, Numpad Enter and more.
- Extra **`PAD`** command for controller buttons: `PAD A`, `PAD PLUS`, `PAD DOWN 200` (button + hold time in ms).
- **Convert text to Ducky** button.
- Errors are reported with line numbers.

### 7. 🎮 Nintendo Switch mode (Switch 2 focused)
- The phone becomes a **keyboard + HORI-compatible wired controller** at the same time (VID `0x0f0d` / PID `0x0092`, configurable).
- Can temporarily disable other USB functions (ADB/MTP) so the console isn't confused.
- **32-character limit:** lines that don't fit the Switch on-screen keyboard are split automatically.
- **Automatic flow:** open the keyboard with `A` → type the line → confirm with `+ +` → wait → next line. No manual input needed.
- Adjustable **pause between lines** and **controller button hold time**.
- The confirm, open-keyboard and move-down steps are editable **templates**, each testable with one tap.
- **Teach mode:** tapping the controller buttons in settings sends them to the console *and* records them into a template.
- In manual mode, a **beep + vibration** tells you when it's your turn.
- Controller test buttons: A B X Y + − ↑ ↓ ← → L R ⌂.

### 8. ⌨️ Live keyboard and 🖱 touchpad
Use the phone as a real keyboard and mouse, for example in the BIOS or when your Bluetooth keyboard doesn't work.
- **Full physical layout:** Esc, F1–F12, Tab, Ctrl, Win, Alt, AltGr, Ins/Del, Home/End, PgUp/PgDn, PrtSc, arrows and a numpad.
- Keys stay pressed while you hold them (hold F2/Del at boot), with up to 6 keys at once.
- **Modifiers:** hold + another key, tap for the next key only, or long-press to lock.
- Key labels follow the selected layout and change with **Shift** (a → A) and **AltGr**.
- **Vibration** on key press (can be turned off in Settings).
- A text box that sends what you type on the phone's own keyboard instantly.
- **Touchpad (PC mode):** tap = left click, two-finger tap = right click, two-finger drag = scroll, double-tap and hold = drag.
- Uses the USB **boot keyboard / boot mouse** protocols. Nothing is written until the target has accepted the USB device.

### 9. Connection and testing
- **Set up HID:** creates the keyboard (and, in Nintendo mode, controller) gadget. ▶ PLAY does this automatically if needed.
- **Remove HID:** restores the phone's original USB configuration (ADB/MTP, VID/PID).
- **Single key test:** Enter, Numpad Enter, Ctrl+Enter, Shift+Enter, Tab, Esc, arrows, Backspace, F1.

---

## 📲 Installation

1. Download the latest `Switchboard.apk` from the [Releases](../../releases) page and install it.
2. Open the app and grant root access.
3. Connect the phone to the target device with a USB cable.
4. Press ▶ PLAY — the USB HID gadget is set up automatically (or Settings ⚙ → **Set up HID**). For a PC, flip the main-screen toggle to **💻 PC**.

**For Switch 2 / Switch 1:** keep the main-screen toggle on **🎮 Switch · 32** (default). On the console, go to where the text should be entered, leave the cursor on the button that opens the keyboard, and press ▶ PLAY.

The APK is signed with a debug key. The interface is in English by default; Turkish can be selected under Settings → Language / Dil.

## ✅ Requirements
- **Root** (su).
- Kernel support for ConfigFS USB gadget with the HID function (`CONFIG_USB_CONFIGFS_F_HID`) — present in most modern rooted kernels.
- Android 5.0+ (API 21).
- A USB cable that carries data between the phone and the target (OTG / C-to-C if needed).

## 🛠️ Building (no Gradle)
Requires the Android SDK (build-tools 36, platform 36) and a JDK:
```sh
./build.sh      # output: ../Switchboard.apk
```
`build.sh` runs `aapt2` → `javac` → `d8` → `zipalign` → `apksigner`, and creates `debug.keystore` if it doesn't exist.

## 🙏 Credits
USB HID gadget approach: [kelexine/hid-gadget-module](https://github.com/kelexine/hid-gadget-module).

Keyboard layout data is generated from [xkeyboard-config](https://www.freedesktop.org/wiki/Software/XKeyboardConfig/) with `tools/gen_layouts.py`. Some layouts may differ slightly from their Windows versions.

## ⚠️ Disclaimer
This app changes your USB gadget configuration as root. Use it only on your own devices and at your own risk. If anything goes wrong, **Remove HID** returns the phone to its normal USB mode.
