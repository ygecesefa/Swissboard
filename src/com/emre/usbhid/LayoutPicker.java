package com.emre.usbhid;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Aranabilir klavye düzeni listesi. */
final class LayoutPicker {
    private LayoutPicker() {}

    interface Picked { void on(KeyMap.Info i); }

    static void show(Activity a, String current, Picked cb) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), 0);
        EditText q = new EditText(a);
        q.setSingleLine(true);
        q.setHint(L.t("Search: German, French, dvorak, de…", "Ara: Almanca, French, dvorak, de…"));
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        box.addView(q);
        ListView list = new ListView(a);
        box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final List<KeyMap.Info> shown = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        ArrayAdapter<String> ad = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1, texts);
        list.setAdapter(ad);
        Runnable fill = () -> {
            String f = fold(q.getText().toString().trim());
            shown.clear();
            texts.clear();
            for (KeyMap.Info i : KeyMap.list()) {
                String t = i.label() + "  [" + i.shortName() + "]";
                if (!f.isEmpty() && !fold(t).contains(f)) continue;
                shown.add(i);
                texts.add((i.id.equals(current) ? "✓ " : "") + t);
            }
            ad.notifyDataSetChanged();
            list.setSelection(0);
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int n) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { fill.run(); }
        });
        fill.run();
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(L.t("Keyboard layout of the target device", "Hedef cihazın klavye düzeni"))
                .setView(box).setNegativeButton(L.t("Cancel", "Vazgeç"), null).create();
        list.setOnItemClickListener((p, v, pos, id) -> { d.dismiss(); cb.on(shown.get(pos)); });
        d.show();
    }

    /** Aramada büyük/küçük harf ve aksan farkını yok say (İ/ı dahil). */
    private static String fold(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('ı', 'i').toLowerCase(Locale.ROOT);
    }
}
