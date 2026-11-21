package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;

import java.util.List;
import java.util.Locale;

/**
 * NordDrive fallback radio control for units that are NOT FYT (e.g. the Qualcomm MSM8953 / com.spd.radio Ainavi).
 *
 * These stacks have no public tuner API, so direct tuning and favourites aren't possible from here. What a vendor
 * radio app often DOES expose is an Android media session, and through that NordDrive can show the current station,
 * turn the radio on by launching the app, and send play / pause / next / previous (seek). Everything else stays in
 * the factory radio app.
 */
final class StockRadio {
    private StockRadio() { }

    /** Known stock-radio packages, best first. */
    private static final String[] PKGS = {"com.spd.radio", "com.spd.spdradio", "com.microntek.radio", "com.ts.radio",
        "com.android.fmradio", "com.caf.fmradio", "com.mediatek.fmradio", "com.sprd.fmradio"};

    static String installedPackage(Context c) {
        for (String p : PKGS) if (isInstalled(c, p)) return p;
        // any system app that looks like a radio
        try {
            for (android.content.pm.PackageInfo pi : c.getPackageManager().getInstalledPackages(0)) {
                String n = pi.packageName.toLowerCase(Locale.ROOT);
                if ((n.contains("radio") || n.endsWith(".fm") || n.contains("fmradio")) && !n.equals("com.osku.norddrive")) return pi.packageName;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    static boolean available(Context c) { return installedPackage(c) != null; }

    private static boolean isInstalled(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Throwable e) { return false; }
    }

    static void openApp(Context c) {
        String pkg = installedPackage(c);
        if (pkg == null) return;
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) i = new Intent("android.intent.action.MAIN").addCategory("android.intent.category.APP_RADIO");
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) { }
    }

    /** The factory radio's active media session, if it has published one (needs notification access). */
    static MediaController controller(Context c) {
        try {
            MediaSessionManager msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> cs = msm.getActiveSessions(new ComponentName(c, MediaListener.class));
            MediaController best = null;
            for (MediaController m : cs) {
                String p = m.getPackageName().toLowerCase(Locale.ROOT);
                boolean radioish = p.contains("radio") || p.contains("fmradio") || p.endsWith(".fm") || p.contains(".spd");
                if (!radioish) continue;
                if (p.contains("spd") || p.contains("radio")) { if (p.contains("spd.radio")) return m; if (best == null) best = m; }
            }
            return best;
        } catch (Throwable e) { return null; }
    }

    static boolean hasSession(Context c) { return controller(c) != null; }

    static boolean playing(MediaController m) {
        try { PlaybackState s = m.getPlaybackState(); return s != null && s.getState() == PlaybackState.STATE_PLAYING; }
        catch (Throwable e) { return false; }
    }

    /** Station text from the session metadata (name and/or frequency, however the app reports it). */
    static String station(MediaController m) {
        try {
            MediaMetadata md = m.getMetadata();
            if (md == null) return "";
            String[] keys = {MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM};
            StringBuilder sb = new StringBuilder();
            for (String k : keys) {
                String v = md.getString(k);
                if (v != null && v.trim().length() > 0 && sb.indexOf(v) < 0) { if (sb.length() > 0) sb.append("  ·  "); sb.append(v.trim()); }
            }
            return sb.toString();
        } catch (Throwable e) { return ""; }
    }

    static void play(MediaController m) { try { m.getTransportControls().play(); } catch (Throwable ignored) { } }
    static void pause(MediaController m) { try { m.getTransportControls().pause(); } catch (Throwable ignored) { } }
    static void next(MediaController m) { try { m.getTransportControls().skipToNext(); } catch (Throwable ignored) { } }
    static void prev(MediaController m) { try { m.getTransportControls().skipToPrevious(); } catch (Throwable ignored) { } }
}
