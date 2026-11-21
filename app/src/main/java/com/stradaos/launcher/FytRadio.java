package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * NordDrive radio: FM/AM tuner of FYT head units (e.g. Ainavi H6 with the ST TDA7708).
 *
 * Android can't reach the tuner chip: the head unit's MCU runs it, and the system app {@code com.syu.ms} passes
 * commands on. Binder protocol (no AIDL stubs), as used by the FYT launcher ({@code com.syu.ipc.FinalRadio}) and
 * documented by github.com/nikhil914/CarRadio (docs/fyt-radio-protocol.md):
 * <ul>
 *   <li>bind {@code com.syu.ms.toolkit} → IRemoteToolkit.getRemoteModule(id): 0 = main, 1 = radio</li>
 *   <li>module.cmd(code, ints, floats, strings) = transact 1 (oneway); register(callback, code, 1) = transact 3</li>
 *   <li>main cmd 0 [1] = audio source → radio, [0] = release. Main update 0 = current source (1 = radio)</li>
 *   <li>radio: 3/4 step, 5/6 seek, 7 select preset, 11 band (-3 FM, -2 AM), 13 set frequency [mode, value]
 *       (mode 3 = straight to the MCU in 10 kHz units; mode 1 = within band limits), 22 [2] auto search,
 *       16 RDS on/off, 17/18/19/20 stereo/LOC/TA/AF toggles (value 2 toggles)</li>
 *   <li>updates: 0 band, 1 frequency, 3 preset index, 4 preset list, 7/8 TA/TP, 13 radio text, 14/26 station
 *       name (PS), 16 band limits, 21 stereo, 22 search state, 23 LOC</li>
 * </ul>
 * One instance for the whole app: the radio page and the home screen player listen to the same state.
 */
final class FytRadio implements ServiceConnection {

    interface Listener { void onRadio(); }

    private static final String PKG = "com.syu.ms";
    private static final String D_TOOLKIT = "com.syu.ipc.IRemoteToolkit";
    private static final String D_MODULE = "com.syu.ipc.IRemoteModule";
    private static final String D_CALLBACK = "com.syu.ipc.IModuleCallback";

    static final int C_NEXT_CH = 0, C_PREV_CH = 1, C_STEP_UP = 3, C_STEP_DOWN = 4, C_SEEK_UP = 5, C_SEEK_DOWN = 6,
        C_SELECT_CH = 7, C_SAVE_CH = 8, C_BAND = 11, C_AREA = 12, C_FREQ = 13, C_RDS = 16, C_STEREO = 17, C_LOC = 18,
        C_TA = 19, C_AF = 20, C_SEARCH = 22;
    static final int U_BAND = 0, U_FREQ = 1, U_AREA = 2, U_CHANNEL = 3, U_CHANNEL_FREQ = 4, U_PTY = 5, U_AF = 6, U_TA = 7,
        U_TP = 8, U_TA_EN = 9, U_RDS_TEXT = 13, U_RDS_CH_TEXT = 14, U_RDS_EN = 15, U_BAND_INFO = 16, U_STEREO = 21,
        U_SEARCH = 22, U_LOC = 23, U_PS = 26, U_FORWARD = 28;
    private static final int[] UPDATES = {U_BAND, U_FREQ, U_AREA, U_CHANNEL, U_CHANNEL_FREQ, U_PTY, U_AF, U_TA, U_TP, U_TA_EN,
        U_RDS_TEXT, U_RDS_CH_TEXT, U_RDS_EN, U_BAND_INFO, U_STEREO, U_SEARCH, U_LOC, U_PS, U_FORWARD};
    private static final int MAIN_SOURCE = 0, SRC_RADIO = 1, SRC_NONE = 0;

    private static FytRadio inst;

    static synchronized FytRadio get(Context c) {
        if (inst == null) inst = new FytRadio(c.getApplicationContext());
        return inst;
    }

    /** Is there an FYT tuner to talk to? */
    static boolean available(Context c) { return Fyt.detect(c); }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<Listener>();
    private IBinder toolkit, modMain, modRadio;
    private boolean bound;

    // ───── state (read on the main thread) ─────
    volatile boolean fm = true;
    /** Current frequency in kHz (FM 87500…108000, AM 522…1710), 0 = not reported yet. */
    volatile int khz;
    volatile String ps = "", rt = "";
    volatile boolean stereo, ta, tp, loc, af, taOn, rdsOn = true, searching;
    volatile int source = -1, area = -1, channel = -1, pty;
    /** Band limits in kHz from the MCU (0 = unknown: then Europe is assumed). */
    volatile int minKhz, maxKhz, stepKhz;
    /** The MCU's own station list (filled by auto search), kHz. */
    volatile int[] mcuPresets = new int[0];
    volatile String status = "not connected";
    /** sys.fyt.radio_type: 1 = MCU tuner (TDA7708 & co), 3/4 = FM chip run by the factory radio app. */
    final String radioType;
    private long lastTuneAt;
    private int tuneTarget;

    // ───── diagnostics: last 150 commands and updates ─────
    private final java.util.LinkedList<String> log = new java.util.LinkedList<String>();
    void log(String s) {
        String line = new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(new java.util.Date()) + "  " + s;
        synchronized (log) { log.add(line); while (log.size() > 150) log.removeFirst(); }
    }
    String diag() {
        StringBuilder sb = new StringBuilder();
        sb.append("NordDrive radio\n").append("sys.fyt.radio_type = ").append(radioType).append("\nro.fyt.platform = ").append(prop("ro.fyt.platform"))
          .append("\npersist.lsec.radio.ms_handler = ").append(prop("persist.lsec.radio.ms_handler"))
          .append("\nconnected = ").append(connected()).append(", source = ").append(source).append(", status = ").append(status)
          .append("\nfreq = ").append(khz).append(" kHz, fm = ").append(fm).append(", band ").append(bandMin()).append("–").append(bandMax()).append(" step ").append(bandStep())
          .append("\narea = ").append(area).append(", channel = ").append(channel).append(", MCU presets = ").append(java.util.Arrays.toString(mcuPresets))
          .append("\nlearned tune_fm = ").append(prefs.getInt("tune_fm", -1)).append(", tune_am = ").append(prefs.getInt("tune_am", -1))
          .append("\nwheel keys = ").append(wheel()).append("\n\n");
        synchronized (log) { for (String l : log) sb.append(l).append('\n'); }
        sb.append(scan());
        return sb.toString();
    }

    /** Reports what this unit actually is, so a non-FYT tuner can be supported: key system properties and the radio /
     * MCU apps installed. The factory radio app's package name identifies the platform (com.syu = FYT, com.microntek =
     * MTK/MTC, com.txznet / com.ts = Topway, com.autochips = AC8227, etc.). */
    String scan() {
        StringBuilder sb = new StringBuilder("\n── Platform scan ──\n");
        String[] props = {"ro.product.brand", "ro.product.manufacturer", "ro.product.model", "ro.product.device",
            "ro.product.board", "ro.board.platform", "ro.hardware", "ro.build.display.id", "ro.build.version.release",
            "ro.build.version.incremental", "ro.mediatek.platform", "ro.sf.lcd_density",
            "sys.mcu.version", "persist.sys.mcu.version", "persist.sys.ts.version", "ro.ts.platform",
            "ro.fyt.platform", "sys.fyt.radio_type", "persist.lsec.radio.ms_handler", "ro.hct.platform",
            "persist.sys.mtk.version", "ro.microntek.version", "ro.txz.version"};
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            // 1) active media sessions — on non-FYT units the radio app is driven through one of these
            sb.append("\nMedia sessions (need notification access):\n");
            try {
                android.media.session.MediaSessionManager msm = (android.media.session.MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
                java.util.List<android.media.session.MediaController> cs = msm.getActiveSessions(new ComponentName(ctx, MediaListener.class));
                if (cs.isEmpty()) sb.append("  (none active right now — start the factory radio, then re-open this)\n");
                for (android.media.session.MediaController m : cs) {
                    String extra = "";
                    try { android.media.MediaMetadata md = m.getMetadata(); if (md != null) { String t = md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE); if (t != null) extra = " · " + t; } } catch (Throwable ignored) { }
                    sb.append("  ").append(m.getPackageName()).append(extra).append('\n');
                }
            } catch (Throwable e) { sb.append("  (no access: enable Settings → Music → Music from any app)\n"); }
            // 2) MediaBrowserService apps — the standard controllable-radio interface
            sb.append("Media browser services:\n");
            try {
                java.util.List<android.content.pm.ResolveInfo> bs = pm.queryIntentServices(new android.content.Intent("android.media.browse.MediaBrowserService"), 0);
                if (bs.isEmpty()) sb.append("  (none)\n");
                for (android.content.pm.ResolveInfo ri : bs) if (ri.serviceInfo != null) sb.append("  ").append(ri.serviceInfo.packageName).append("/").append(ri.serviceInfo.name).append('\n');
            } catch (Throwable e) { sb.append("  err ").append(e).append('\n'); }
            // 3) what opens for common radio launch actions
            android.content.Intent[] probes = {
                new android.content.Intent("android.intent.action.MAIN").addCategory("android.intent.category.APP_RADIO"),
                new android.content.Intent("com.android.fmradio.action.FMRADIO_LAUNCH"),
                new android.content.Intent("android.hardware.radio.action.OPEN")};
            sb.append("Radio launch resolves:\n");
            for (android.content.Intent it : probes) {
                android.content.pm.ResolveInfo ri = pm.resolveActivity(it, 0);
                if (ri != null && ri.activityInfo != null) sb.append("  ").append(it.getAction()).append(" -> ").append(ri.activityInfo.packageName).append('\n');
            }
            // 4) radio / system / MCU apps by name
            sb.append("Radio / system / MCU apps:\n");
            String[] key = {"radio", ".fm", "fmradio", "mcu", "microntek", "txz", "autochips", "syu", "clw", "hct",
                "hsae", "topway", "canbus", "tuner", "carassist", "carservice", "factory", "hardkey", "mediacenter"};
            java.util.List<String> hits = new java.util.ArrayList<String>();
            for (android.content.pm.PackageInfo pi : pm.getInstalledPackages(0)) {
                String pkg = pi.packageName.toLowerCase(java.util.Locale.ROOT);
                boolean sys = pi.applicationInfo != null && (pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
                for (String k : key) if (pkg.contains(k)) { hits.add((sys ? "[sys] " : "[usr] ") + pi.packageName); break; }
            }
            java.util.Collections.sort(hits);
            for (String h : hits) sb.append(h).append('\n');
            if (hits.isEmpty()) sb.append("(none matched)\n");
            sb.append("\nProperties:\n");
            for (String p : props) { String v = prop(p); if (v != null && v.length() > 0) sb.append(p).append(" = ").append(v).append('\n'); }
        } catch (Throwable e) { sb.append("scan error: ").append(e).append('\n'); }
        return sb.toString();
    }

    // ───── steering wheel: FYT turns wheel ▲/▼ into "next/previous MCU preset"; with favourites, use those ─────
    private long lastOwnCmd;
    boolean wheel() { return prefs.getBoolean("wheel_favs", true); }
    void setWheel(boolean on) { prefs.edit().putBoolean("wheel_favs", on).apply(); }
    private boolean hasFavs() { for (int i = 0; i < FAV_N; i++) { int k = favKhz(i); if (k > 0 && (k >= 64000) == fm) return true; } return false; }
    private void onWheel(boolean up, String how) {
        log("wheel " + (up ? "NEXT" : "PREV") + " (" + how + ")");
        if (!wheel() || !playing() || !hasFavs()) return;
        nextFav(up);
    }

    private FytRadio(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("radio", 0);
        radioType = prop("sys.fyt.radio_type");
        khz = prefs.getInt("last_khz", 0);
        fm = khz == 0 || khz >= 64000;
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); connect(); }
    void removeListener(Listener l) { listeners.remove(l); }

    boolean connected() { return modRadio != null; }
    boolean playing() { return source == SRC_RADIO; }
    boolean socFm() { return "3".equals(radioType) || "4".equals(radioType); }

    // ───────────────────────── connection ─────────────────────────

    void connect() {
        if (bound) return;
        boolean ok = false;
        try {
            Intent i = new Intent("com.syu.ms.toolkit");
            i.setPackage(PKG);
            ok = ctx.bindService(i, this, Context.BIND_AUTO_CREATE);
        } catch (Throwable ignored) { }
        if (!ok) {
            try {
                Intent e = new Intent();
                e.setComponent(new ComponentName(PKG, "app.ToolkitService"));
                ok = ctx.bindService(e, this, Context.BIND_AUTO_CREATE);
            } catch (Throwable ignored) { }
        }
        bound = ok;
        status = ok ? "connecting" : "com.syu.ms not found (not an FYT unit?)";
        post();
    }

    private final IBinder.DeathRecipient death = new IBinder.DeathRecipient() {
        public void binderDied() {
            synchronized (FytRadio.this) { toolkit = modMain = modRadio = null; }
            status = "com.syu.ms restarted";
            bound = false;
            post();
            ui.postDelayed(new Runnable() { public void run() { connect(); } }, 3000);
        }
    };

    public void onServiceConnected(ComponentName name, IBinder service) {
        try { service.linkToDeath(death, 0); } catch (Throwable ignored) { }
        IBinder mm = module(service, 0), mr = module(service, 1);
        synchronized (this) { toolkit = service; modMain = mm; modRadio = mr; }
        if (mm != null) register(mm, cbMain, MAIN_SOURCE);
        if (mr != null) for (int u : UPDATES) register(mr, cbRadio, u);
        status = mr != null ? "connected" : "radio module missing";
        post();
    }

    public void onServiceDisconnected(ComponentName name) {
        synchronized (this) { toolkit = modMain = modRadio = null; }
        status = "disconnected";
        post();
    }

    private void post() {
        ui.post(new Runnable() { public void run() {
            for (Listener l : new ArrayList<Listener>(listeners)) try { l.onRadio(); } catch (Throwable ignored) { }
        }});
    }

    // ───────────────────────── commands ─────────────────────────

    /** Gives the sound to the radio (the MCU switches its audio input). */
    void on() {
        cmd(modMain, MAIN_SOURCE, SRC_RADIO);
        // the MCU sometimes needs a second ask (the factory app asks every second until it's confirmed)
        ui.postDelayed(new Runnable() { public void run() { if (source != SRC_RADIO) cmd(modMain, MAIN_SOURCE, SRC_RADIO); } }, 1200);
        ui.postDelayed(new Runnable() { public void run() { if (source != SRC_RADIO) cmd(modMain, MAIN_SOURCE, SRC_RADIO); } }, 2600);
        prefs.edit().putBoolean("was_on", true).apply();
    }

    void off() {
        cmd(modMain, MAIN_SOURCE, SRC_NONE);
        prefs.edit().putBoolean("was_on", false).apply();
    }

    void seek(boolean up) { ensureOn(); cmd(modRadio, up ? C_SEEK_UP : C_SEEK_DOWN, 0); }
    void step(boolean up) { ensureOn(); cmd(modRadio, up ? C_STEP_UP : C_STEP_DOWN, 0); }
    void search() { ensureOn(); cmd(modRadio, C_SEARCH, 2); }
    void band(boolean toFm) { ensureOn(); cmd(modRadio, C_BAND, toFm ? -3 : -2); }
    void selectMcuPreset(int i) { ensureOn(); cmd(modRadio, C_SELECT_CH, i); }
    void toggle(int code) { cmd(modRadio, code, 2); }
    void rds(boolean on) { cmd(modRadio, C_RDS, on ? 1 : 0); }

    /** Tunes to kHz. Tries the learned method first; checks the MCU's answer and learns what works on this unit. */
    void tune(final int target) {
        if (target <= 0) return;
        ensureOn();
        boolean toFm = target >= 64000;
        if (toFm != fm && khz > 0) { band(toFm); ui.postDelayed(new Runnable() { public void run() { tune2(target); } }, 900); return; }
        tune2(target);
    }

    private void tune2(final int target) {
        final boolean isFm = target >= 64000;
        final int[][] variants = isFm
            ? new int[][]{{3, target / 10}, {1, target / 10}}       // FM: 10 kHz units (98.1 MHz → 9810)
            : new int[][]{{1, target}, {3, target}};                // AM: kHz
        final String key = isFm ? "tune_fm" : "tune_am";
        int learned = prefs.getInt(key, -1);
        final int first = learned >= 0 && learned < variants.length ? learned : (socFm() ? 1 : 0);
        tuneTarget = target;
        lastTuneAt = SystemClock.elapsedRealtime();
        cmd(modRadio, C_FREQ, variants[first]);
        // no answer in 2.5 s: try the other way once and remember the one that worked
        ui.postDelayed(new Runnable() { public void run() {
            if (tuneTarget != target) return;
            if (Math.abs(khz - target) < 5) { prefs.edit().putInt(key, first).apply(); return; }
            final int other = 1 - first;
            cmd(modRadio, C_FREQ, variants[other]);
            ui.postDelayed(new Runnable() { public void run() {
                if (tuneTarget == target && Math.abs(khz - target) < 5) prefs.edit().putInt(key, other).apply();
            }}, 2500);
        }}, 2500);
    }

    private void ensureOn() { if (source != SRC_RADIO) on(); }

    // ───────────────────────── updates ─────────────────────────

    /** FM arrives in 10 kHz units (9810), sometimes kHz or Hz; AM in kHz. */
    static int decode(int v) {
        if (v >= 6400 && v <= 10800) return v * 10;
        if (v >= 64000 && v <= 108000) return v;
        if (v >= 64000000 && v <= 108000000) return v / 1000;
        if (v >= 140 && v <= 1800) return v;
        return -1;
    }

    private void onRadio(int code, int[] ints, String[] strs) {
        int v = ints != null && ints.length > 0 ? ints[0] : Integer.MIN_VALUE;
        if (code != U_RDS_TEXT && code != U_PS && code != U_RDS_CH_TEXT)
            log("update " + code + " " + java.util.Arrays.toString(ints) + (strs != null && strs.length > 0 ? " " + java.util.Arrays.toString(strs) : ""));
        boolean own = SystemClock.elapsedRealtime() - lastOwnCmd < 3000;
        if (code == U_FORWARD && v != Integer.MIN_VALUE) {
            // SoC-FM units: com.syu.ms forwards keys to the factory radio app; [0]/[1] = next/previous preset (wheel)
            if (v == C_NEXT_CH || v == C_PREV_CH) onWheel(v == C_NEXT_CH, "forwarded");
            return;
        }
        if (code == U_CHANNEL && v != Integer.MIN_VALUE && channel >= 0 && v != channel && !own) {
            // MCU tuner: the wheel moved to another MCU preset without a command from us
            boolean up = v > channel || (channel > 0 && v == 0 && channel > 3);
            channel = v;
            onWheel(up, "MCU preset " + v);
            post();
            return;
        }
        String s = strs != null && strs.length > 0 && strs[0] != null ? strs[0].trim() : null;
        switch (code) {
            case U_FREQ: {
                int k = decode(v);
                if (k <= 0) return;
                if (k != khz) { ps = ""; rt = ""; pty = 0; }
                khz = k;
                fm = k >= 64000;
                prefs.edit().putInt("last_khz", k).apply();
                break;
            }
            case U_BAND: if (v != Integer.MIN_VALUE) fm = v >= 65536; break;
            case U_PS: case U_RDS_CH_TEXT: if (s != null && s.length() > 0) ps = s; break;
            case U_RDS_TEXT: if (s != null) rt = s; break;
            case U_STEREO: if (v != Integer.MIN_VALUE) stereo = v != 0; break;
            case U_TA: if (v != Integer.MIN_VALUE) ta = v != 0; break;
            case U_TP: if (v != Integer.MIN_VALUE) tp = v != 0; break;
            case U_TA_EN: if (v != Integer.MIN_VALUE) taOn = v != 0; break;
            case U_AF: if (v != Integer.MIN_VALUE) af = v != 0; break;
            case U_LOC: if (v != Integer.MIN_VALUE) loc = v != 0; break;
            case U_RDS_EN: if (v != Integer.MIN_VALUE) rdsOn = v != 0; break;
            case U_SEARCH: if (v != Integer.MIN_VALUE) searching = v != 0; break;
            case U_PTY: if (v != Integer.MIN_VALUE) pty = v & 0x1F; break;
            case U_AREA: if (v != Integer.MIN_VALUE) area = v; break;
            case U_CHANNEL: if (v != Integer.MIN_VALUE) channel = v; break;
            case U_CHANNEL_FREQ: {
                if (ints == null) return;
                List<Integer> l = new ArrayList<Integer>();
                for (int x : ints) { int k = decode(x); if (k > 0) l.add(k); }
                int[] a = new int[l.size()];
                for (int i = 0; i < a.length; i++) a[i] = l.get(i);
                mcuPresets = a;
                break;
            }
            case U_BAND_INFO: {
                if (ints == null || ints.length < 3 || ints[0] <= 0 || ints[1] <= ints[0] || ints[2] <= 0) return;
                boolean f = ints[0] >= 6000;
                minKhz = f ? ints[0] * 10 : ints[0];
                maxKhz = f ? ints[1] * 10 : ints[1];
                stepKhz = f ? ints[2] * 10 : ints[2];
                break;
            }
            default: return;
        }
        post();
    }

    int bandMin() { return minKhz > 0 && (minKhz >= 64000) == fm ? minKhz : fm ? 87500 : 522; }
    int bandMax() { return maxKhz > 0 && (maxKhz >= 64000) == fm ? maxKhz : fm ? 108000 : 1620; }
    int bandStep() { return stepKhz > 0 && (minKhz >= 64000) == fm ? stepKhz : fm ? 50 : 9; }

    static String fmt(int khz) {
        if (khz <= 0) return "—";
        if (khz >= 64000) {
            int r = (khz + 25) / 50 * 50;   // 0.05 MHz steps
            String t = String.valueOf(r / 1000) + "." + (r % 1000) / 100 + ((r % 100) >= 50 ? "5" : "");
            return t;
        }
        return String.valueOf(khz);
    }

    static String unit(int khz) { return khz >= 64000 ? "MHz" : "kHz"; }

    // ───────────────────────── binder transactions ─────────────────────────

    private static IBinder module(IBinder tk, int id) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(D_TOOLKIT);
            d.writeInt(id);
            tk.transact(1, d, r, 0);
            r.readException();
            return r.readStrongBinder();
        } catch (Throwable e) {
            return null;
        } finally { d.recycle(); r.recycle(); }
    }

    private void cmd(IBinder m, int code, int... ints) {
        lastOwnCmd = SystemClock.elapsedRealtime();
        log((m == modMain ? "main" : "radio") + " cmd " + code + " " + java.util.Arrays.toString(ints));
        if (m == null) { connect(); status = "tuner not connected yet"; post(); return; }
        Parcel d = Parcel.obtain();
        try {
            d.writeInterfaceToken(D_MODULE);
            d.writeInt(code);
            d.writeIntArray(ints);
            d.writeFloatArray(null);
            d.writeStringArray(null);
            m.transact(1, d, null, IBinder.FLAG_ONEWAY);
        } catch (Throwable e) {
            status = "command failed: " + e.getClass().getSimpleName();
        } finally { d.recycle(); }
    }

    private static void register(IBinder m, IBinder cb, int code) {
        Parcel d = Parcel.obtain();
        try {
            d.writeInterfaceToken(D_MODULE);
            d.writeStrongBinder(cb);
            d.writeInt(code);
            d.writeInt(1);   // also send the current value
            m.transact(3, d, null, IBinder.FLAG_ONEWAY);
        } catch (Throwable ignored) {
        } finally { d.recycle(); }
    }

    private final Callback cbRadio = new Callback(1), cbMain = new Callback(0);

    private final class Callback extends Binder {
        final int module;
        Callback(int m) { module = m; attachInterface(null, D_CALLBACK); }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(D_CALLBACK);
                return true;
            }
            if (code == 1) {
                try {
                    data.enforceInterface(D_CALLBACK);
                    int c = data.readInt();
                    int[] ints = data.createIntArray();
                    data.createFloatArray();
                    String[] strs = data.createStringArray();
                    if (module == 1) onRadio(c, ints, strs);
                    else if (c == MAIN_SOURCE && ints != null && ints.length > 0) { source = ints[0]; post(); }
                } catch (Throwable ignored) { }
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    }

    private static String prop(String k) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return String.valueOf(sp.getMethod("get", String.class, String.class).invoke(null, k, ""));
        } catch (Throwable e) { return ""; }
    }

    // ───────────────────────── favourites (NordDrive's own, with names) ─────────────────────────

    static final int FAV_N = 12;

    int favKhz(int i) { return prefs.getInt("fav_k" + i, 0); }
    String favName(int i) { return prefs.getString("fav_n" + i, ""); }
    void saveFav(int i) {
        prefs.edit().putInt("fav_k" + i, khz).putString("fav_n" + i, ps != null ? ps : "").apply();
        post();
    }
    void clearFav(int i) { prefs.edit().remove("fav_k" + i).remove("fav_n" + i).apply(); post(); }
    /** Keeps a favourite's name fresh when RDS sends the station name later. */
    void learnName() {
        if (ps == null || ps.length() == 0) return;
        for (int i = 0; i < FAV_N; i++) if (Math.abs(favKhz(i) - khz) < 5 && !ps.equals(favName(i)))
            prefs.edit().putString("fav_n" + i, ps).apply();
    }

    /** Next/previous favourite from the current station (wraps); seeks when there are no favourites. */
    void nextFav(boolean up) {
        List<Integer> l = new ArrayList<Integer>();
        for (int i = 0; i < FAV_N; i++) { int k = favKhz(i); if (k > 0 && (k >= 64000) == fm) l.add(k); }
        if (l.isEmpty()) { seek(up); return; }
        java.util.Collections.sort(l);
        int pick = up ? l.get(0) : l.get(l.size() - 1);
        if (up) { for (int k : l) if (k > khz + 5) { pick = k; break; } }
        else { for (int i = l.size() - 1; i >= 0; i--) if (l.get(i) < khz - 5) { pick = l.get(i); break; } }
        tune(pick);
    }

    boolean wasOn() { return prefs.getBoolean("was_on", false); }
}
