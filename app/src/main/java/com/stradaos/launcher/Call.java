package com.stradaos.launcher;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import java.util.Locale;

/**
 * NordDrive: phone call in progress (iPhone over Bluetooth), shown on the player card with the name and a timer.
 *
 * Head units handle calls in their own Bluetooth phone app, so NordDrive watches two things and uses whichever works:
 *  1. Android's Bluetooth hands-free client broadcast (AG_CALL_CHANGED: state + number), when the unit uses the
 *     standard Android Bluetooth stack;
 *  2. the phone app's ongoing-call notification (needs "Music from any app"), which carries the name, the number
 *     and usually the call's start time.
 */
final class Call {
    static final int NONE = 0, RINGING = 1, DIALING = 2, ACTIVE = 3, HELD = 4;

    static volatile int state = NONE;
    static volatile String name, number;
    static volatile long startedAt;          // System.currentTimeMillis() when the call was answered, 0 = not yet
    static volatile String pkg;              // phone app that posted the notification
    static volatile PendingIntent open;      // tapping the card opens the call screen
    static volatile String source = "";      // "Bluetooth" or "notificación"
    static volatile String lastSeen = "";    // diagnostics: last call-like signal seen
    static volatile Runnable listener;

    private static String notifKey;          // notification that holds the current call

    private Call() { }

    static boolean active() { return state != NONE; }

    /** Seconds since the call was answered, or -1. */
    static long seconds() { return startedAt > 0 ? Math.max(0, (System.currentTimeMillis() - startedAt) / 1000) : -1; }

    static String label() {
        if (name != null && name.length() > 0) return name;
        if (number != null && number.length() > 0) return number;
        return I18n.t("Llamada");
    }

    static String status() {
        switch (state) {
            case RINGING: return I18n.t("Llamada entrante");
            case DIALING: return I18n.t("Llamando…");
            case HELD: return I18n.t("En espera");
            default: {
                long s = seconds();
                return s < 0 ? I18n.t("En llamada") : I18n.t("En llamada") + " · " + clock(s);
            }
        }
    }

    static String clock(long s) {
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private static void changed() {
        Runnable r = listener;
        if (r != null) try { r.run(); } catch (Throwable ignored) { }
    }

    private static void set(Context c, int st, String nm, String num, long started, String src) {
        boolean newCall = state == NONE && st != NONE;
        if (newCall) { name = null; number = null; startedAt = 0; open = null; pkg = null; }
        state = st;
        if (num != null && num.length() > 0) number = num;
        if (nm != null && nm.length() > 0 && !nm.equals(number)) name = nm;
        if (name == null && number != null && c != null) name = contactName(c, number);
        if (st == ACTIVE && startedAt == 0) startedAt = started > 0 ? started : System.currentTimeMillis();
        source = src;
        changed();
    }

    static void clear() {
        if (state == NONE) return;
        state = NONE; name = null; number = null; startedAt = 0; open = null; pkg = null; notifKey = null;
        changed();
    }

    // ---- 1. Android Bluetooth hands-free client ---------------------------------------------------------------

    static final String HFP_CALL = "android.bluetooth.headsetclient.profile.action.AG_CALL_CHANGED";
    static final String HFP_CONN = "android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED";

    static void fromHfp(Context c, Intent i) {
        try {
            if (HFP_CONN.equals(i.getAction())) {
                if (i.getIntExtra("android.bluetooth.profile.extra.STATE", -1) == 0) clear();   // phone disconnected
                return;
            }
            Parcelable p = i.getParcelableExtra("android.bluetooth.headsetclient.extra.CALL");
            if (p == null) return;
            int st = (Integer) p.getClass().getMethod("getState").invoke(p);
            String num = (String) p.getClass().getMethod("getNumber").invoke(p);
            lastSeen = "Bluetooth HFP: estado " + st + (num != null ? " · " + num : "");
            // BluetoothHeadsetClientCall: 0 ACTIVE, 1 HELD, 2 DIALING, 3 ALERTING, 4 INCOMING, 5 WAITING, 6 HELD_BY_RH, 7 TERMINATED
            int mine;
            switch (st) {
                case 0: mine = ACTIVE; break;
                case 1: case 6: mine = HELD; break;
                case 2: case 3: mine = DIALING; break;
                case 4: case 5: mine = RINGING; break;
                default: mine = NONE;
            }
            if (mine == NONE) { if (num == null || num.equals(number) || number == null) clear(); return; }
            long started = 0;
            if (mine == ACTIVE) {
                try {
                    long created = (Long) p.getClass().getMethod("getCreationElapsedMilli").invoke(p);
                    // only trust it for calls that were already running when NordDrive first heard of them
                    if (state == NONE && created > 0) started = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - created);
                } catch (Throwable ignored) { }
            }
            set(c, mine, null, num, started, "Bluetooth");
        } catch (Throwable ignored) { }
    }

    // ---- 2. The phone app's notification ----------------------------------------------------------------------

    private static final String[] CALL_PKGS = {"dialer", "incallui", "btphone", "bluetoothphone", "bt.phone", "phone", "bluetooth", "telecom", "contacts"};
    private static final String[] RING_WORDS = {"incoming", "entrante", "saapuva", "tuleva", "inkommande", "来电", "來電"};
    private static final String[] DIAL_WORDS = {"dialing", "dialling", "calling", "outgoing", "llamando", "saliente", "soitetaan", "soittaa", "lähtevä", "ringer upp", "拨号", "撥號", "呼叫"};
    private static final String[] CALL_WORDS = {"call", "llamada", "puhelu", "samtal", "通话", "通話", "ongoing", "en curso", "käynnissä"};

    static void fromNotification(Context c, StatusBarNotification sbn) {
        try {
            if (sbn == null || c.getPackageName().equals(sbn.getPackageName())) return;
            Notification n = sbn.getNotification();
            String p = sbn.getPackageName().toLowerCase(Locale.US);
            Bundle x = n.extras;
            String title = x != null ? str(x.getCharSequence(Notification.EXTRA_TITLE)) : null;
            String text = x != null ? str(x.getCharSequence(Notification.EXTRA_TEXT)) : null;
            boolean chrono = x != null && x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false);
            boolean catCall = android.os.Build.VERSION.SDK_INT >= 21 && Notification.CATEGORY_CALL.equals(n.category);
            boolean phoneApp = false;
            for (String k : CALL_PKGS) if (p.contains(k)) { phoneApp = true; break; }
            String all = ((title != null ? title : "") + " " + (text != null ? text : "")).toLowerCase(Locale.ROOT);
            boolean words = has(all, CALL_WORDS) || has(all, RING_WORDS) || has(all, DIAL_WORDS);
            boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
            if (!(catCall || (phoneApp && ongoing && (chrono || words)))) return;
            if (android.os.Build.VERSION.SDK_INT >= 21 && Notification.CATEGORY_TRANSPORT.equals(n.category)) return;
            lastSeen = "notificación: " + sbn.getPackageName() + " · " + (title != null ? title : "") + (text != null ? " · " + text : "");

            int st = has(all, RING_WORDS) ? RINGING : has(all, DIAL_WORDS) && !chrono ? DIALING : ACTIVE;
            // the name is the title, unless the title is just the call state ("Ongoing call") — then it's in the text
            String nm = title, num = null;
            if (nm == null || has(nm.toLowerCase(Locale.ROOT), CALL_WORDS) || has(nm.toLowerCase(Locale.ROOT), RING_WORDS) || has(nm.toLowerCase(Locale.ROOT), DIAL_WORDS)) nm = text;
            if (nm != null && looksLikeNumber(nm)) { num = nm.replaceAll("[^+0-9*#]", ""); nm = null; }
            if (nm != null && (has(nm.toLowerCase(Locale.ROOT), CALL_WORDS) || has(nm.toLowerCase(Locale.ROOT), RING_WORDS))) nm = null;
            long started = chrono && n.when > 0 && n.when <= System.currentTimeMillis() + 5000 ? n.when : 0;
            notifKey = key(sbn);
            set(c, st, nm, num, started, "notificación");
            pkg = sbn.getPackageName();
            open = n.contentIntent;
        } catch (Throwable ignored) { }
    }

    static void notificationRemoved(StatusBarNotification sbn) {
        if (sbn != null && notifKey != null && notifKey.equals(key(sbn)) && "notificación".equals(source)) clear();
    }

    private static String key(StatusBarNotification s) { return s.getPackageName() + "|" + s.getId() + "|" + s.getTag(); }

    private static boolean has(String s, String[] words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static boolean looksLikeNumber(String s) {
        String d = s.replaceAll("[\\s()\\-.]", "");
        return d.length() >= 3 && d.matches("\\+?[0-9*#]+");
    }

    private static String str(CharSequence cs) {
        if (cs == null) return null;
        String s = cs.toString().trim();
        return s.length() == 0 ? null : s;
    }

    // ---- Contact name (phonebook the phone shared with the stereo) ---------------------------------------------

    static boolean canReadContacts(Context c) {
        return c.checkCallingOrSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    static String contactName(Context c, String num) {
        if (num == null || num.length() < 3 || !canReadContacts(c)) return null;
        Cursor cur = null;
        try {
            Uri u = Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num));
            cur = c.getContentResolver().query(u, new String[]{android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            if (cur != null && cur.moveToFirst()) return cur.getString(0);
        } catch (Throwable ignored) {
        } finally { if (cur != null) cur.close(); }
        return null;
    }
}
