package com.drxok.bateria;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import rikka.shizuku.Shizuku;

/** Lê os arquivos da bateria: direto quando dá, senão pelo Shizuku (acesso de shell). */
final class Sys {
    static final String DIR = "/sys/class/power_supply/battery/";
    static final String[] FILES = {
            "capacity", "status", "health", "technology", "temp", "voltage_now", "current_now",
            "charge_full", "charge_full_design", "charge_counter", "cycle_count",
            "charge_type", "batt_full_capacity", "time_to_full_now", "voltage_max", "constant_charge_current_max"
    };

    private Sys() {}

    static boolean shizukuReady() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean shizukuRunning() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    /** Roda um comando como shell via Shizuku. */
    static String sh(String cmd) {
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Process p = (Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) sb.append(l).append('\n');
            }
            p.waitFor();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    static String readDirect(String path) {
        File f = new File(path);
        if (!f.canRead()) return null;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l = r.readLine();
            return l == null ? null : l.trim();
        } catch (Exception e) {
            return null;
        }
    }

    /** Lê todos os arquivos. Valor null = não existe ou não liberado. */
    static Map<String, String> readAll(boolean useShizuku) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean missing = false;
        for (String f : FILES) {
            String v = readDirect(DIR + f);
            out.put(f, v);
            if (v == null) missing = true;
        }
        if (missing && useShizuku && shizukuReady()) {
            StringBuilder cmd = new StringBuilder();
            for (String f : FILES) cmd.append("echo \"").append(f).append("=$(cat ").append(DIR).append(f).append(" 2>/dev/null)\";");
            String r = sh(cmd.toString());
            if (r != null) {
                for (String line : r.split("\n")) {
                    int i = line.indexOf('=');
                    if (i <= 0) continue;
                    String k = line.substring(0, i), v = line.substring(i + 1).trim();
                    if (!v.isEmpty() && out.get(k) == null) out.put(k, v);
                }
            }
        }
        // procura em outras pastas (bms, mmi_battery etc.) o que faltou
        if (useShizuku && shizukuReady() && (out.get("charge_full_design") == null || out.get("cycle_count") == null)) {
            String r = sh("grep -H . /sys/class/power_supply/*/charge_full_design /sys/class/power_supply/*/cycle_count "
                    + "/sys/class/power_supply/*/charge_full 2>/dev/null");
            if (r != null) {
                for (String line : r.split("\n")) {
                    int i = line.lastIndexOf(':');
                    if (i <= 0) continue;
                    String path = line.substring(0, i), v = line.substring(i + 1).trim();
                    String key = path.substring(path.lastIndexOf('/') + 1);
                    String src = path.replace("/sys/class/power_supply/", "").replace("/" + key, "");
                    if (src.equals("battery")) continue;
                    if (Sys.num(v) <= 0) continue;
                    if (out.get(key) == null) out.put(key, v);
                    out.put(src + "/" + key, v);
                }
            }
        }
        return out;
    }

    static long num(String s) {
        if (s == null) return Long.MIN_VALUE;
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return Long.MIN_VALUE; }
    }
}
