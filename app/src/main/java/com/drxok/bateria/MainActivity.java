package com.drxok.bateria;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    LinearLayout content;
    SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    Map<String, String> last;
    TextView liveCur, liveVolt, liveTemp, liveState;
    boolean visible;

    final Shizuku.OnRequestPermissionResultListener permListener = (code, res) -> ui.post(this::reload);
    final Shizuku.OnBinderReceivedListener binderListener = () -> ui.post(this::reload);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("bateria", MODE_PRIVATE);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        content = Ui.vbox(this);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 32));
        sv.addView(content);
        setContentView(sv);
        try {
            Shizuku.addRequestPermissionResultListener(permListener);
            Shizuku.addBinderReceivedListenerSticky(binderListener);
        } catch (Throwable ignored) { }
        reload();
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(permListener);
            Shizuku.removeBinderReceivedListener(binderListener);
        } catch (Throwable ignored) { }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        ui.postDelayed(tick, 2000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        ui.removeCallbacks(tick);
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            updateLive();
            ui.postDelayed(this, 2000);
        }
    };

    // ------------------------------------------------------------------ dados

    void reload() {
        new Thread(() -> {
            Map<String, String> m = Sys.readAll(true);
            ui.post(() -> {
                last = m;
                saveHistory(m);
                render();
            });
        }).start();
    }

    Intent battIntent() {
        return registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    /** Saúde em % (ou -1). */
    /** Capacidade de fábrica em mAh: do kernel ou a informada (padrão do Moto Edge 2020: 4500). */
    long designMah(Map<String, String> m) {
        long d = mAh(m.get("charge_full_design"));
        if (d > 0) return d;
        return prefs.getLong("design", 4500);
    }

    boolean designFromKernel(Map<String, String> m) {
        return mAh(m.get("charge_full_design")) > 0;
    }

    double health(Map<String, String> m) {
        long full = mAh(m.get("charge_full")), design = designMah(m);
        if (full > 0 && design > 0) return 100.0 * full / design;
        return -1;
    }

    void designDialog() {
        android.widget.EditText in = new android.widget.EditText(this);
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        in.setText(String.valueOf(prefs.getLong("design", 4500)));
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Capacidade de fábrica (mAh)")
                .setMessage("O Moto Edge (2020) sai de fábrica com 4500 mAh. Mude só se a bateria for outra.")
                .setView(in)
                .setPositiveButton("Salvar", (d, w) -> {
                    long v = Sys.num(in.getText().toString());
                    if (v > 500 && v < 20000) {
                        prefs.edit().putLong("design", v).putString("hist", "[]").apply();
                        reload();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    static long mAh(String uAh) {
        long v = Sys.num(uAh);
        if (v == Long.MIN_VALUE) return -1;
        return v > 100000 ? v / 1000 : v;   // alguns kernels já mandam em mAh
    }

    void saveHistory(Map<String, String> m) {
        double h = health(m);
        if (h <= 0) return;
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        try {
            JSONArray a = new JSONArray(prefs.getString("hist", "[]"));
            JSONObject lastE = a.length() > 0 ? a.getJSONObject(a.length() - 1) : null;
            JSONObject e = new JSONObject();
            e.put("d", day);
            e.put("h", Math.round(h * 10) / 10.0);
            e.put("c", Sys.num(m.get("cycle_count")));
            if (lastE != null && day.equals(lastE.optString("d"))) a.put(a.length() - 1, e);
            else a.put(e);
            while (a.length() > 365) a.remove(0);
            prefs.edit().putString("hist", a.toString()).apply();
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ tela

    void render() {
        content.removeAllViews();
        Map<String, String> m = last;

        // cabeçalho
        LinearLayout top = Ui.hbox(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tt = Ui.vbox(this);
        tt.addView(Ui.text(this, "Moto Edge (2020)", 13, Ui.ONV, 450));
        tt.addView(Ui.text(this, "Bateria", 34, Ui.ON, 800));
        top.addView(tt, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        FrameLayout rf = Ui.iconButton(this, R.drawable.ic_refresh, Ui.S2, Ui.ON, 52, 18, "Atualizar");
        rf.setOnClickListener(v -> reload());
        top.addView(rf);
        content.addView(top);
        content.addView(Ui.space(this, 18));

        // ---- Shizuku
        if (!Sys.shizukuReady()) content.addView(shizukuCard());

        // ---- saúde (hero)
        double h = health(m);
        int hc = h < 0 ? Ui.S2 : h >= 85 ? Ui.PRI_C : h >= 70 ? Ui.SEC_C : Ui.ERR_C;
        int hfg = h < 0 ? Ui.ON : h >= 85 ? Ui.ON_PRI_C : h >= 70 ? Ui.ON_SEC_C : Ui.ON_ERR_C;
        LinearLayout hero = Ui.card(this, hc, 32, 22);
        LinearLayout hr = Ui.hbox(this);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        hr.addView(Ui.badge(this, hfg, R.drawable.ic_battery, hc, 84));
        LinearLayout hv = Ui.vbox(this);
        hv.setPadding(Ui.dp(this, 18), 0, 0, 0);
        hv.addView(Ui.text(this, "Saúde da bateria", 14, hfg, 500));
        hv.addView(Ui.text(this, h < 0 ? "—" : String.format(Locale.US, "%.0f%%", Math.min(h, 100)), 46, hfg, 850));
        hv.addView(Ui.text(this, h < 0 ? "O celular não liberou a capacidade" : verdict(h), 14, hfg, 500));
        if (h > 0 && !designFromKernel(m)) {
            TextView hint = Ui.text(this, "Comparando com 4500 mAh de fábrica (toque no ✎ para mudar)", 12, Ui.alpha(hfg, .75f), 400);
            hint.setText("Comparando com " + designMah(m) + " mAh de fábrica");
            hv.addView(hint);
        }
        hr.addView(hv, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        hero.addView(hr);
        LinearLayout chips = Ui.hbox(this);
        chips.setPadding(0, Ui.dp(this, 16), 0, 0);
        long full = mAh(m.get("charge_full")), design = designMah(m);
        long cyc = Sys.num(m.get("cycle_count"));
        if (full > 0) addChip(chips, full + " mAh hoje", hfg);
        if (design > 0) {
            boolean k = designFromKernel(m);
            TextView dc = Ui.chip(this, design + " de fábrica" + (k ? "" : " ✎"), Ui.alpha(hfg, 0.16f), hfg);
            if (!k) dc.setOnClickListener(v -> designDialog());
            chips.addView(dc);
            chips.addView(new View(this), new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
        }
        if (cyc >= 0) addChip(chips, cyc + " ciclos", hfg);
        if (chips.getChildCount() > 0) {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(chips);
            hero.addView(hs);
        }
        content.addView(hero);

        // ---- ao vivo
        content.addView(Ui.space(this, 22));
        content.addView(Ui.groupLabel(this, "Agora"));
        LinearLayout grid = Ui.hbox(this);
        liveCur = tile(grid, "Corrente", true);
        liveVolt = tile(grid, "Voltagem", false);
        content.addView(grid);
        LinearLayout grid2 = Ui.hbox(this);
        grid2.setPadding(0, Ui.dp(this, 10), 0, 0);
        liveTemp = tile(grid2, "Temperatura", true);
        liveState = tile(grid2, "Estado", false);
        content.addView(grid2);
        updateLive();

        // ---- histórico
        content.addView(Ui.space(this, 22));
        content.addView(Ui.groupLabel(this, "Histórico da saúde"));
        content.addView(historyCard());

        // ---- arquivos liberados
        content.addView(Ui.space(this, 22));
        content.addView(Ui.groupLabel(this, "O que o seu celular libera"));
        LinearLayout raw = Ui.card(this, Ui.S1, 28, 16);
        for (Map.Entry<String, String> e : m.entrySet()) {
            LinearLayout row = Ui.hbox(this);
            row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
            TextView k = Ui.text(this, e.getKey(), 13, Ui.ONV, 450);
            row.addView(k, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            boolean ok = e.getValue() != null;
            row.addView(Ui.text(this, ok ? e.getValue() : "não liberado", 13, ok ? Ui.ON : Ui.OUTLINE, ok ? 650 : 400));
            raw.addView(row);
        }
        TextView note = Ui.text(this, "Valores crus do kernel (µAh, µV, µA, décimos de °C).", 12, Ui.OUTLINE, 400);
        note.setPadding(0, Ui.dp(this, 10), 0, 0);
        raw.addView(note);
        content.addView(raw);
    }

    String verdict(double h) {
        if (h >= 100) return "Como nova (a medição do kernel passa de 100%)";
        if (h >= 95) return "Como nova";
        if (h >= 85) return "Boa, desgaste normal";
        if (h >= 75) return "Desgaste visível";
        if (h >= 65) return "Bem gasta, pensar em trocar";
        return "Hora de trocar a bateria";
    }

    void addChip(LinearLayout row, String s, int fg) {
        TextView c = Ui.chip(this, s, Ui.alpha(fg, 0.16f), fg);
        row.addView(c);
        View g = new View(this);
        row.addView(g, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
    }

    TextView tile(LinearLayout row, String label, boolean first) {
        LinearLayout c = Ui.card(this, Ui.S1, 24, 16);
        c.addView(Ui.text(this, label, 13, Ui.ONV, 450));
        TextView v = Ui.text(this, "—", 24, Ui.ON, 750);
        v.setPadding(0, Ui.dp(this, 4), 0, 0);
        c.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.WRAP, 1f);
        if (!first) lp.leftMargin = Ui.dp(this, 10);
        row.addView(c, lp);
        return v;
    }

    void updateLive() {
        if (liveCur == null) return;
        Intent i = battIntent();
        BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        long cur = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        if (cur == Long.MIN_VALUE || cur == 0) cur = Sys.num(Sys.readDirect(Sys.DIR + "current_now"));
        int status = i == null ? -1 : i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        if (cur != Long.MIN_VALUE) {
            long ma = Math.abs(cur) > 20000 ? cur / 1000 : cur;   // µA → mA
            ma = Math.abs(ma);
            liveCur.setText((charging ? "+" : "−") + ma + " mA");
            liveCur.setTextColor(charging ? Ui.GOOD : Ui.ON);
        }
        if (i != null) {
            int mv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            if (mv > 0) liveVolt.setText(String.format(Locale.US, "%.2f V", mv > 100 ? mv / 1000.0 : mv));
            int t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (t != Integer.MIN_VALUE) {
                double c = t / 10.0;
                liveTemp.setText(String.format(Locale.US, "%.1f °C", c));
                liveTemp.setTextColor(c >= 42 ? Ui.ERR : c >= 37 ? Ui.TER : Ui.ON);
            }
            int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int plug = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            String st = status == BatteryManager.BATTERY_STATUS_FULL ? "Cheia"
                    : charging ? (plug == BatteryManager.BATTERY_PLUGGED_USB ? "USB" : plug == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "Sem fio" : "Carregando")
                    : "Descarregando";
            liveState.setText((lvl >= 0 ? (lvl * 100 / sc) + "% · " : "") + st);
        }
    }

    View shizukuCard() {
        boolean running = Sys.shizukuRunning();
        LinearLayout c = Ui.card(this, Ui.TER_C, 28, 18);
        c.addView(Ui.text(this, running ? "Permitir o Shizuku" : "Shizuku desligado", 18, Ui.ON_TER_C, 750));
        TextView d = Ui.text(this, running
                ? "Sem ele, o Android 11 esconde a capacidade e os ciclos da bateria."
                : "Abra o Shizuku e inicie o serviço. Sem ele, alguns dados ficam escondidos.", 14, Ui.ON_TER_C, 450);
        d.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 14));
        c.addView(d);
        TextView b = Ui.button(this, running ? "Permitir" : "Tentar de novo", Ui.ON_HERO, 24, 0);
        b.setOnClickListener(v -> {
            try {
                if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(7);
                else reload();
            } catch (Throwable t) {
                reload();
            }
        });
        c.addView(b, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 48)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = Ui.dp(this, 14);
        c.setLayoutParams(lp);
        return c;
    }

    View historyCard() {
        LinearLayout c = Ui.card(this, Ui.S1, 28, 16);
        try {
            JSONArray a = new JSONArray(prefs.getString("hist", "[]"));
            if (a.length() == 0) {
                c.addView(Ui.text(this, "O app guarda a saúde uma vez por dia quando você abre. Volte em alguns dias.", 14, Ui.ONV, 450));
                return c;
            }
            JSONObject first = a.getJSONObject(0), lastE = a.getJSONObject(a.length() - 1);
            double diff = lastE.getDouble("h") - first.getDouble("h");
            c.addView(Ui.text(this, a.length() == 1 ? "Primeira medição: " + first.optString("d")
                    : String.format(Locale.US, "%+.1f pontos desde %s", diff, first.optString("d")), 15, Ui.ON, 650));
            int from = Math.max(0, a.length() - 8);
            for (int k = a.length() - 1; k >= from; k--) {
                JSONObject e = a.getJSONObject(k);
                LinearLayout row = Ui.hbox(this);
                row.setPadding(0, Ui.dp(this, 8), 0, 0);
                row.addView(Ui.text(this, e.optString("d"), 13, Ui.ONV, 450), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
                long cy = e.optLong("c", -1);
                if (cy >= 0) {
                    TextView cyT = Ui.text(this, cy + " ciclos   ", 13, Ui.OUTLINE, 400);
                    row.addView(cyT);
                }
                row.addView(Ui.text(this, String.format(Locale.US, "%.1f%%", e.getDouble("h")), 13, Ui.ON, 700));
                c.addView(row);
            }
        } catch (Exception e) {
            c.addView(Ui.text(this, "Sem histórico", 14, Ui.ONV, 450));
        }
        return c;
    }
}
