#!/usr/bin/env python3
"""Generates res/raw/layouts.txt from the system's XKB database (xkeyboard-config, via libxkbcommon).

One layout per line: id TAB iso639 TAB English name TAB key:base,shift,altgr,altgr+shift;...
Keys are USB HID usages, symbols are hex code points; "d" + hex = dead key (combining mark).
"""
import ctypes as C, sys, xml.etree.ElementTree as ET
from ctypes import c_void_p as P, c_char_p as S, c_uint32 as U, c_int as I

x = C.CDLL("libxkbcommon.so.0")
class Names(C.Structure):
    _fields_ = [(n, S) for n in ("rules", "model", "layout", "variant", "options")]
def fn(name, res, *args):
    f = getattr(x, name); f.restype = res; f.argtypes = args; return f
ctx = fn("xkb_context_new", P, I)(0)
fn("xkb_context_set_log_level", None, P, I)(ctx, 0)
keymap_new = fn("xkb_keymap_new_from_names", P, P, C.POINTER(Names), I)
keymap_unref = fn("xkb_keymap_unref", None, P)
state_new = fn("xkb_state_new", P, P)
state_unref = fn("xkb_state_unref", None, P)
update = fn("xkb_state_update_key", I, P, U, I)
get_sym = fn("xkb_state_key_get_one_sym", U, P, U)
utf32 = fn("xkb_keysym_to_utf32", U, U)
get_name = fn("xkb_keysym_get_name", I, U, S, C.c_size_t)

DEAD = dict(grave=0x300, acute=0x301, circumflex=0x302, tilde=0x303, perispomeni=0x342, macron=0x304, breve=0x306,
            abovedot=0x307, diaeresis=0x308, hook=0x309, abovering=0x30a, doubleacute=0x30b, caron=0x30c,
            doublegrave=0x30f, invertedbreve=0x311, horn=0x31b, belowdot=0x323, belowcomma=0x326,
            cedilla=0x327, ogonek=0x328, iota=0x345, psili=0x313, dasia=0x314)

KEYS = {0x35: 49, 0x2D: 20, 0x2E: 21, 0x2F: 34, 0x30: 35, 0x31: 51, 0x33: 47, 0x34: 48,
        0x36: 59, 0x37: 60, 0x38: 61, 0x64: 94, 0x87: 97, 0x89: 132}
KEYS.update({0x1E + i: 10 + i for i in range(10)})
for row, start in (("qwertyuiop", 24), ("asdfghjkl", 38), ("zxcvbnm", 52)):
    KEYS.update({ord(c) - 97 + 4: start + i for i, c in enumerate(row)})
SHIFT, RALT = 50, 108

def sym(s):
    cp = utf32(s)
    if 0x20 < cp < 0xFFFF and cp != 0x7F:
        return "%x" % cp
    b = C.create_string_buffer(64); get_name(s, b, 64)
    n = b.value.decode()
    if n.startswith("dead_") and n[5:] in DEAD:
        return "d%x" % DEAD[n[5:]]
    return ""

def dump(layout, variant):
    km = keymap_new(ctx, C.byref(Names(b"evdev", b"pc105", layout.encode(), variant.encode(), b"")), 0)
    if not km: return None
    levels = []
    for mods in ((), (SHIFT,), (RALT,), (RALT, SHIFT)):
        st = state_new(km)
        for m in mods: update(st, m, 1)
        levels.append({h: sym(get_sym(st, k)) for h, k in KEYS.items()})
        state_unref(st)
    keymap_unref(km)
    # No AltGr on this layout: right Alt gives the same symbols
    if levels[2] == levels[0]: levels[2] = levels[3] = {h: "" for h in KEYS}
    if layout == "jp" and levels[1][0x27] == "7e": levels[1][0x27] = ""  # "~" is Shift+^ on real JIS boards
    out = []
    for h in sorted(KEYS):
        v = [l[h] for l in levels]
        if any(v): out.append("%x:%s" % (h, ",".join(v).rstrip(",")))
    return ";".join(out)

root = ET.parse("/usr/share/X11/xkb/rules/evdev.xml").getroot()
rows, seen, skipped = [], set(), []
def add(id_, lang, name, data):
    key = (id_.split("(")[0], data)  # variants identical to their parent layout are dropped
    if not data or data.count(";") < 20 or key in seen: skipped.append(id_); return
    seen.add(key); rows.append("\t".join((id_, lang, name, data)))
def lang(ci, default=""):
    e = ci.find("languageList/iso639Id"); return e.text if e is not None else default
for lay in root.find("layoutList"):
    ci = lay.find("configItem"); n = ci.find("name").text
    if n in ("custom", "brai"): continue
    l = lang(ci)
    add(n, l, ci.find("description").text, dump(n, ""))
    for v in lay.findall("variantList/variant"):
        vc = v.find("configItem"); vn = vc.find("name").text
        add("%s(%s)" % (n, vn), lang(vc, l), vc.find("description").text, dump(n, vn))
open(sys.argv[1], "w", encoding="utf-8").write("\n".join(rows) + "\n")
print(len(rows), "layouts; skipped (duplicate/empty):", " ".join(skipped))
