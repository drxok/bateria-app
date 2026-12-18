package com.drxok.bateria;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lê o "dumpsys batterystats" (pelo Shizuku) e diz quem gastou a bateria. */
final class Usage {
    static class Item {
        String name, detail;
        double mah;
    }

    static class Result {
        List<Item> items = new ArrayList<>();
        double total = -1, screenOff = -1, screenOn = -1;
        long capacity = -1;
        String since = "";
        String signal = "";
        String error;
    }

    private Usage() {}

    static Result read(Context c) {
        Result r = new Result();
        String out = Sys.sh("dumpsys batterystats 2>&1");
        if (out == null || out.length() < 200) {
            r.error = "Não deu para ler as estatísticas (o Shizuku está permitido?)";
            return r;
        }
        String[] lines = out.split("\n");
        PackageManager pm = c.getPackageManager();
        boolean inPower = false, inSignal = false;
        Pattern val = Pattern.compile("^\\s*(.+?):\\s*([\\d.]+)(.*)$");
        Pattern sig = Pattern.compile("^\\s+(none|poor|moderate|good|great)\\s+.*\\(([\\d.]+)%\\)");
        StringBuilder sigTxt = new StringBuilder();
        for (String l : lines) {
            String t = l.trim();
            if (r.since.isEmpty() && t.startsWith("Time on battery:")) {
                r.since = t.replace("Time on battery:", "").replaceAll("\\(.*", "").trim();
            }
            if (t.startsWith("Screen off discharge:")) r.screenOff = firstNum(t);
            if (t.startsWith("Screen on discharge:")) r.screenOn = firstNum(t);
            if (t.startsWith("Phone signal levels:")) { inSignal = true; continue; }
            if (inSignal) {
                Matcher m = sig.matcher(l);
                if (m.find()) {
                    sigTxt.append(sigName(m.group(1))).append(' ').append(Math.round(Double.parseDouble(m.group(2)))).append("%  ");
                    continue;
                }
                inSignal = false;
            }
            if (t.startsWith("Estimated power use (mAh)")) { inPower = true; continue; }
            if (inPower) {
                if (t.isEmpty()) { if (!r.items.isEmpty()) inPower = false; continue; }
                if (t.startsWith("Capacity:")) {
                    r.capacity = (long) firstNum(t);
                    Matcher cd = Pattern.compile("Computed drain:\\s*([\\d.]+)").matcher(t);
                    if (cd.find()) r.total = Double.parseDouble(cd.group(1));
                    continue;
                }
                Matcher m = val.matcher(l);
                if (!m.find()) continue;
                Item it = new Item();
                it.name = label(pm, m.group(1).trim());
                it.mah = Double.parseDouble(m.group(2));
                it.detail = m.group(3).replaceAll("Including smearing.*", "").replaceAll("Excluded.*", "").trim();
                if (it.mah >= 0.5) r.items.add(it);
            }
        }
        r.signal = sigTxt.toString().trim();
        r.items.sort((a, b) -> Double.compare(b.mah, a.mah));
        if (r.total <= 0) { double s = 0; for (Item i : r.items) s += i.mah; r.total = s; }
        return r;
    }

    static boolean reset() {
        String o = Sys.sh("dumpsys batterystats --reset 2>&1");
        return o != null;
    }

    static double firstNum(String s) {
        Matcher m = Pattern.compile("([\\d.]+)").matcher(s);
        return m.find() ? Double.parseDouble(m.group(1)) : -1;
    }

    static String sigName(String s) {
        switch (s) {
            case "none": return "sem sinal";
            case "poor": return "fraco";
            case "moderate": return "médio";
            case "good": return "bom";
            default: return "ótimo";
        }
    }

    static String label(PackageManager pm, String raw) {
        switch (raw) {
            case "Screen": return "Tela";
            case "Cell standby": return "Sinal do celular (4G em espera)";
            case "Idle": return "Celular parado (base)";
            case "Wifi": return "Wi-Fi";
            case "Bluetooth": return "Bluetooth";
            case "Phone calls": return "Ligações";
            case "Flashlight": return "Lanterna";
            case "Camera": return "Câmera";
            case "Unaccounted": return "Não explicado";
            case "Over-counted": return "Contado a mais";
            case "Uid 0": return "Kernel / root";
            case "Uid 1000": return "Sistema Android";
            case "Uid 1001": return "Rádio do telefone";
            case "Uid 1010": return "Wi-Fi (sistema)";
            case "Uid 1013": return "Mídia";
            case "Uid 1041": return "Áudio";
            case "Uid 2000": return "Shell (Shizuku/ADB)";
        }
        Matcher m = Pattern.compile("^Uid u(\\d+)a(\\d+)$").matcher(raw);
        int uid = -1;
        if (m.find()) uid = Integer.parseInt(m.group(1)) * 100000 + 10000 + Integer.parseInt(m.group(2));
        else {
            Matcher m2 = Pattern.compile("^Uid (\\d+)$").matcher(raw);
            if (m2.find()) uid = Integer.parseInt(m2.group(1));
        }
        if (uid >= 0) {
            String[] pk = pm.getPackagesForUid(uid);
            if (pk != null && pk.length > 0) {
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(pk[0], 0);
                    return pm.getApplicationLabel(ai) + (pk.length > 1 ? " (+" + (pk.length - 1) + ")" : "");
                } catch (Exception e) {
                    return pk[0];
                }
            }
        }
        return raw;
    }
}
