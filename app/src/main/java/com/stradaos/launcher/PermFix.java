package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;

import java.io.File;

/**
 * NordDrive: keeps "Music from any app" (notification access) and the Android Auto cover reader (accessibility)
 * switched on. Some head-unit firmwares switch them off after sleep, reboot or an app update, which stops the
 * player from seeing the song (and so the online album art).
 *
 * Android only lets an app change these settings itself if it holds WRITE_SECURE_SETTINGS, which is granted once
 * from a computer (adb shell pm grant ...) or with root. Without it, NordDrive just counts how often they were lost.
 */
final class PermFix {
    static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String NL = "enabled_notification_listeners";
    private static final String ACC = "enabled_accessibility_services";

    private PermFix() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("launcher", 0); }

    static boolean canFix(Context c) {
        try { return c.checkCallingOrSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable e) { return false; }
    }

    static String grantCommand(Context c) { return "adb shell pm grant " + c.getPackageName() + " " + PERM; }

    private static String listener(Context c) { return c.getPackageName() + "/" + MediaListener.class.getName(); }
    private static String accService(Context c) { return c.getPackageName() + "/" + NotifArt.class.getName(); }

    static boolean accessibilityOn(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), ACC);
        return s != null && s.contains(c.getPackageName() + "/");
    }

    /** Call often (start, resume, boot). Returns true if something was switched back on. */
    static boolean repair(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 18) return false;
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        boolean fixed = false;
        try {
            boolean na = Modern.notificationAccess(c);
            if (na) e.putBoolean("pf_na_seen", true);
            else if (p.getBoolean("pf_na_seen", false)) {
                if (!canFix(c)) { e.putInt("pf_na_lost", p.getInt("pf_na_lost", 0) + 1).putBoolean("pf_na_seen", false); }
                else if (append(c, NL, listener(c))) { fixed = true; Modern.rebindListener(c); }
            }
            boolean acc = accessibilityOn(c);
            if (acc) e.putBoolean("pf_acc_seen", true);
            else if (p.getBoolean("pf_acc_seen", false)) {
                if (!canFix(c)) { e.putInt("pf_acc_lost", p.getInt("pf_acc_lost", 0) + 1).putBoolean("pf_acc_seen", false); }
                else if (append(c, ACC, accService(c))) {
                    Settings.Secure.putInt(c.getContentResolver(), "accessibility_enabled", 1);
                    fixed = true;
                }
            }
            if (fixed) e.putInt("pf_fixed", p.getInt("pf_fixed", 0) + 1).putLong("pf_fixed_at", System.currentTimeMillis());
        } catch (Throwable ignored) { }
        e.apply();
        if (fixed) MediaWatcher.kick(c);
        return fixed;
    }

    /** Turns notification access on now (used by the "Fix now" button once the permission is granted). */
    static boolean enableNow(Context c) {
        if (!canFix(c)) return false;
        boolean ok = Modern.notificationAccess(c) || append(c, NL, listener(c));
        if (ok) { prefs(c).edit().putBoolean("pf_na_seen", true).apply(); Modern.rebindListener(c); MediaWatcher.kick(c); }
        return ok;
    }

    private static boolean append(Context c, String key, String comp) {
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), key);
            if (cur != null && cur.contains(comp)) return true;
            String v = cur == null || cur.length() == 0 ? comp : cur + ":" + comp;
            return Settings.Secure.putString(c.getContentResolver(), key, v);
        } catch (Throwable e) { return false; }
    }

    static boolean hasSu() {
        String[] dirs = {"/system/xbin/su", "/system/bin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su", "/vendor/bin/su"};
        for (String d : dirs) if (new File(d).exists()) return true;
        return false;
    }

    /** Asks root to grant the permission. Blocking: call from a background thread. */
    static boolean grantWithRoot(Context c) {
        try {
            Process pr = Runtime.getRuntime().exec(new String[]{"su", "-c", "pm grant " + c.getPackageName() + " " + PERM});
            pr.waitFor();
        } catch (Throwable ignored) { }
        return canFix(c);
    }

    static String status(Context c) {
        SharedPreferences p = prefs(c);
        StringBuilder b = new StringBuilder();
        b.append(I18n.t("Música de cualquier app (acceso a notificaciones)") + ": ").append(Modern.notificationAccess(c) ? I18n.t("ACTIVADO") : I18n.t("desactivado"));
        b.append("\n" + I18n.t("Carátula de Android Auto (accesibilidad)") + ": ").append(accessibilityOn(c) ? I18n.t("activada") : I18n.t("desactivada"));
        b.append("\n" + I18n.t("Reactivación automática") + ": ").append(canFix(c) ? I18n.t("permitida") : I18n.t("no permitida"));
        int fixed = p.getInt("pf_fixed", 0);
        if (fixed > 0) b.append("\n" + I18n.t("Reactivados por NordDrive") + ": ").append(fixed).append(" " + I18n.t("veces"));
        int lost = p.getInt("pf_na_lost", 0), lostA = p.getInt("pf_acc_lost", 0);
        if (lost > 0) b.append("\n" + I18n.t("Android apagó el acceso a notificaciones") + ": ").append(lost).append(" " + I18n.t("veces"));
        if (lostA > 0) b.append("\n" + I18n.t("Android apagó la accesibilidad") + ": ").append(lostA).append(" " + I18n.t("veces"));
        return b.toString();
    }
}
