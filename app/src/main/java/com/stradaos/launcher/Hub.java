package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * NordDrive extras, one engine for the whole app (home screen chip + {@link HubActivity}):
 * <ul>
 *   <li><b>Road</b>: Fintraffic Digitraffic open data — nearest road weather station (road surface / air temperature,
 *       road condition), the road-section forecast (normal / poor / extremely poor, ice, slush, snow…) and traffic
 *       announcements (accidents etc.) within 20 km.</li>
 *   <li><b>Home Assistant</b>: buttons that call services, and the car's position, speed, battery voltage and road
 *       temperature sent to HA as entities.</li>
 *   <li><b>Trips</b>: every drive recorded (route, km, time, speeds), marked work/private, GPX/CSV export, the parked
 *       spot, and a day summary for Workinfo.app's driving log. Arriving at / leaving work reminds you to clock
 *       in / out in Workinfo.</li>
 *   <li><b>Airsoft</b>: upcoming games from kuulaportti.fi (public event list), the next one near you.</li>
 * </ul>
 */
final class Hub {

    interface Listener { void onHub(); }

    private static Hub inst;
    static synchronized Hub get(Context c) { if (inst == null) inst = new Hub(c.getApplicationContext()); return inst; }

    final Context ctx;
    final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<Listener>();
    static final String UA = "NordDrive/1.3 (Android head unit launcher)";

    /** Battery voltage from the FYT MCU (0.1 V), set by Main; -1 = unknown. */
    static volatile int voltDeci = -1;
    /** Set by HubActivity, picked up by Main when it comes back: navigate there. */
    static volatile Nav.Place navRequest;
    /** One-shot reminder for Main to show (Workinfo clock in/out). */
    static volatile String pendingReminder;
    static volatile boolean pendingReminderIn;

    volatile double lat = Double.NaN, lon = Double.NaN;
    volatile float kmh;

    private Hub(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("hub", 0);
        restoreTrip();
        ui.postDelayed(tick, 20000);
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }
    private void post() {
        ui.post(new Runnable() { public void run() {
            for (Listener l : new ArrayList<Listener>(listeners)) try { l.onHub(); } catch (Throwable ignored) { }
        }});
    }

    // ───────────────────────── ticking ─────────────────────────

    private long roadAt, kpAt, haAt, wiAt, abaxAt;
    private double roadLat = Double.NaN, roadLon = Double.NaN;

    private final Runnable tick = new Runnable() { public void run() {
        ui.postDelayed(this, 30000);
        long now = SystemClock.elapsedRealtime();
        tripTick(now);
        boolean have = !Double.isNaN(lat);
        if (have && prefs.getBoolean("road_on", true)) {
            boolean moved = Double.isNaN(roadLat) || dist(lat, lon, roadLat, roadLon) > 5000;
            if (roadAt == 0 || now - roadAt > 10 * 60000L || (moved && now - roadAt > 90000)) { roadAt = now; roadLat = lat; roadLon = lon; refreshRoad(); }
        }
        if (prefs.getBoolean("kp_on", true) && (kpAt == 0 || now - kpAt > 2 * 3600000L)) { kpAt = now; refreshGames(); }
        if (haReady() && prefs.getBoolean("ha_publish", true) && now - haAt > 60000) { haAt = now; haPublish(); }
        if (wiReady() && (wiAt == 0 || now - wiAt > 30 * 60000L)) { wiAt = now; wiRefresh(); }
        if (abaxReady() && prefs.getBoolean("abax_on", true) && (abaxAt == 0 || now - abaxAt > 10 * 60000L)) { abaxAt = now; abaxSync(false); }
    }};

    void refreshNow() { roadAt = 0; kpAt = 0; wiAt = 0; abaxAt = 0; ui.removeCallbacks(tick); ui.post(tick); }

    void onLocation(Location l) {
        if (l == null) return;
        lat = l.getLatitude(); lon = l.getLongitude();
        kmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0;
        tripLocation(l);
    }

    // ───────────────────────── HTTP ─────────────────────────

    static String http(String method, String url, String body, String auth, int timeoutMs) throws Exception {
        HttpURLConnection c = Net.open(url, timeoutMs);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Encoding", "gzip");
        if (url.contains("digitraffic.fi")) c.setRequestProperty("Digitraffic-User", "NordDrive/HeadUnit");
        if (auth != null) c.setRequestProperty("Authorization", auth.startsWith("raw:") ? auth.substring(4) : "Bearer " + auth);
        c.setRequestMethod(method);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream o = c.getOutputStream();
            o.write(body.getBytes("UTF-8"));
            o.close();
        }
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null && "gzip".equalsIgnoreCase(c.getContentEncoding())) in = new java.util.zip.GZIPInputStream(in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
            }
            if (code >= 300) throw new Exception("HTTP " + code);
            return new String(out.toByteArray(), "UTF-8");
        } finally { c.disconnect(); }
    }

    static double dist(double la1, double lo1, double la2, double lo2) {
        float[] r = new float[1];
        Location.distanceBetween(la1, lo1, la2, lo2, r);
        return r[0];
    }

    private static void bg(final Runnable r) { new Thread(r, "NordDrive-hub").start(); }

    // ───────────────────────── Road (Fintraffic Digitraffic) ─────────────────────────

    static final class Warning { String title, kind, place; double km; String until; }

    volatile String roadStation = "", roadCond = "", roadSection = "", roadForecast = "", roadStatus = "—";
    volatile double roadTemp = Double.NaN, airTemp = Double.NaN;
    /** 0 = fine, 1 = be careful (poor / near freezing), 2 = slippery (extremely poor / ice). */
    volatile int roadLevel;
    volatile List<Warning> warnings = new ArrayList<Warning>();
    private static final String DT = "https://tie.digitraffic.fi";

    private void refreshRoad() {
        final double la = lat, lo = lon;
        bg(new Runnable() { public void run() {
            try {
                station(la, lo);
                forecast(la, lo);
                roadStatus = I18n.t("Actualizado") + " " + hm(System.currentTimeMillis());
            } catch (Throwable e) { roadStatus = I18n.t("Sin datos") + ": " + e.getMessage(); }
            try { announcements(la, lo); } catch (Throwable ignored) { }
            level();
            post();
        }});
    }

    private void station(double la, double lo) throws Exception {
        File f = new File(ctx.getFilesDir(), "dt_stations.json");
        String js;
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 24 * 3600000L) js = read(f);
        else { js = http("GET", DT + "/api/weather/v1/stations", null, null, 20000); write(f, js); }
        JSONArray fs = new JSONObject(js).getJSONArray("features");
        int best = -1; double bd = 1e12; String bn = "";
        for (int i = 0; i < fs.length(); i++) {
            JSONObject ft = fs.getJSONObject(i);
            JSONObject pr = ft.optJSONObject("properties");
            if (pr != null && !"GATHERING".equals(pr.optString("collectionStatus", "GATHERING"))) continue;
            JSONArray co = ft.getJSONObject("geometry").getJSONArray("coordinates");
            double d = dist(la, lo, co.getDouble(1), co.getDouble(0));
            if (d < bd) { bd = d; best = ft.getInt("id"); bn = pr != null ? pr.optString("name") : ""; }
        }
        if (best < 0 || bd > 40000) { roadStation = ""; roadTemp = airTemp = Double.NaN; roadCond = ""; return; }
        JSONArray sv = new JSONObject(http("GET", DT + "/api/weather/v1/stations/" + best + "/data", null, null, 15000)).getJSONArray("sensorValues");
        double rt = Double.NaN, at = Double.NaN;
        String cond = "";
        for (int i = 0; i < sv.length(); i++) {
            JSONObject s = sv.getJSONObject(i);
            String n = s.optString("name");
            if ("TIE_1".equals(n)) rt = s.optDouble("value", Double.NaN);
            else if ("ILMA".equals(n)) at = s.optDouble("value", Double.NaN);
            else if (cond.length() == 0 && ("KELI_1".equals(n) || "VAROITUS_1".equals(n))) {
                String d = s.optString(isFi() ? "sensorValueDescriptionFi" : "sensorValueDescriptionEn", "");
                if (d.length() > 0) cond = d;
            }
        }
        roadTemp = rt; airTemp = at; roadCond = cond;
        roadStation = pretty(bn) + " · " + Math.round(bd / 1000) + " km";
    }

    /** "vt1_Espoo_Nupuri" → "Vt1 Espoo Nupuri". */
    private static String pretty(String s) {
        s = s.replace('_', ' ').trim();
        return s.length() > 0 ? Character.toUpperCase(s.charAt(0)) + s.substring(1) : s;
    }

    private void forecast(double la, double lo) throws Exception {
        String bb = String.format(Locale.US, "xMin=%.4f&yMin=%.4f&xMax=%.4f&yMax=%.4f", lo - 0.25, la - 0.15, lo + 0.25, la + 0.15);
        JSONArray secs = new JSONObject(http("GET", DT + "/api/weather/v1/forecast-sections-simple?" + bb, null, null, 20000)).getJSONArray("features");
        String bestId = null, bestDesc = ""; double bd = 1e12;
        for (int i = 0; i < secs.length(); i++) {
            JSONObject ft = secs.getJSONObject(i);
            double d = minDist(ft.getJSONObject("geometry").getJSONArray("coordinates"), la, lo);
            if (d < bd) { bd = d; bestId = ft.optString("id"); bestDesc = ft.getJSONObject("properties").optString("description"); }
        }
        if (bestId == null || bd > 3000) { roadSection = ""; roadForecast = ""; return; }
        JSONObject fo = new JSONObject(http("GET", DT + "/api/weather/v1/forecast-sections-simple/" + URLEncoder.encode(bestId, "UTF-8") + "/forecasts", null, null, 15000));
        JSONArray secArr = fo.optJSONArray("forecastSections");
        JSONArray list = secArr != null && secArr.length() > 0 ? secArr.getJSONObject(0).getJSONArray("forecasts") : fo.optJSONArray("forecasts");
        if (list == null) return;
        StringBuilder sb = new StringBuilder();
        String worst = "NORMAL_CONDITION";
        for (int i = 0; i < list.length() && i < 4; i++) {
            JSONObject f = list.getJSONObject(i);
            String oc = f.optString("overallRoadCondition", "");
            JSONObject rs = f.optJSONObject("forecastConditionReason");
            String rc = rs != null ? rs.optString("roadCondition", "") : "";
            if (rank(oc) > rank(worst)) worst = oc;
            if (sb.length() > 0) sb.append("   ");
            sb.append(f.optString("forecastName", "?")).append(": ").append(condName(oc));
            if (rc.length() > 0 && !"DRY".equals(rc)) sb.append(" (").append(rcName(rc)).append(')');
            if (i == 0 && Double.isNaN(roadTemp) && f.has("roadTemperature")) roadTemp = f.optDouble("roadTemperature");
            if (i == 0 && rc.length() > 0 && roadCond.length() == 0) roadCond = rcName(rc);
        }
        roadSection = bestDesc;
        roadForecast = sb.toString();
        worstCondition = worst;
    }

    private volatile String worstCondition = "NORMAL_CONDITION";

    private static int rank(String oc) { return "EXTREMELY_POOR_CONDITION".equals(oc) ? 2 : "POOR_CONDITION".equals(oc) ? 1 : 0; }

    static String condName(String oc) {
        return I18n.t("EXTREMELY_POOR_CONDITION".equals(oc) ? "Muy mala" : "POOR_CONDITION".equals(oc) ? "Mala" : "Normal");
    }

    static String rcName(String rc) {
        String[][] m = {{"DRY", "Seca"}, {"MOIST", "Húmeda"}, {"WET", "Mojada"}, {"SLUSH", "Aguanieve"}, {"FROST", "Escarcha"},
            {"PARTLY_ICY", "Hielo en partes"}, {"ICE", "Hielo"}, {"SNOW", "Nieve"}, {"WET_SNOW", "Nieve mojada"}};
        for (String[] x : m) if (x[0].equals(rc)) return I18n.t(x[1]);
        return rc.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private void level() {
        int lv = rank(worstCondition);
        String c = (roadCond + " " + roadForecast).toLowerCase(Locale.ROOT);
        if (c.contains("ice") || c.contains("icy") || c.contains("jää") || c.contains("hielo") || c.contains("liukas") || c.contains("slippery")) lv = Math.max(lv, 2);
        if (!Double.isNaN(roadTemp) && roadTemp <= 0.5 && roadTemp > -15) lv = Math.max(lv, 1);
        roadLevel = lv;
    }

    private static double minDist(JSONArray co, double la, double lo) throws Exception {
        // Point [lon,lat], LineString [[lon,lat],…], MultiLineString [[[lon,lat],…],…]
        if (co.length() == 0) return 1e12;
        if (!(co.get(0) instanceof JSONArray)) return dist(la, lo, co.getDouble(1), co.getDouble(0));
        double b = 1e12;
        for (int i = 0; i < co.length(); i++) b = Math.min(b, minDist(co.getJSONArray(i), la, lo));
        return b;
    }

    private void announcements(double la, double lo) throws Exception {
        String js;
        try { js = http("GET", DT + "/api/traffic-message/v2/traffic-announcements?includeAreaGeometry=false", null, null, 30000); }
        catch (Throwable e) { js = http("GET", DT + "/api/traffic-message/v2/traffic-announcements", null, null, 40000); }
        JSONArray fs = new JSONObject(js).getJSONArray("features");
        List<Warning> out = new ArrayList<Warning>();
        double maxKm = prefs.getInt("road_radius", 20);
        for (int i = 0; i < fs.length(); i++) {
            JSONObject ft = fs.getJSONObject(i);
            JSONObject g = ft.optJSONObject("geometry");
            if (g == null) continue;
            double d = minDist(g.getJSONArray("coordinates"), la, lo) / 1000;
            if (d > maxKm) continue;
            JSONObject pr = ft.getJSONObject("properties");
            JSONArray an = pr.optJSONArray("announcements");
            if (an == null || an.length() == 0) continue;
            JSONObject a = an.getJSONObject(0);
            Warning w = new Warning();
            w.title = a.optString("title", "");
            JSONArray feats = a.optJSONArray("features");
            w.kind = feats != null && feats.length() > 0 ? feats.getJSONObject(0).optString("name", "") : pr.optString("trafficAnnouncementType", "");
            JSONObject loc = a.optJSONObject("location");
            w.place = loc != null ? loc.optString("description", "") : "";
            JSONObject td = a.optJSONObject("timeAndDuration");
            w.until = td != null ? td.optString("endTime", "") : "";
            w.km = d;
            out.add(w);
        }
        Collections.sort(out, new java.util.Comparator<Warning>() { public int compare(Warning a, Warning b) { return Double.compare(a.km, b.km); } });
        if (out.size() > 8) out = new ArrayList<Warning>(out.subList(0, 8));
        warnings = out;
    }

    /** Short text for the home screen chip, or null when there's nothing worth showing. */
    String chip() {
        String rt = Double.isNaN(roadTemp) ? "" : I18n.t("Carretera") + " " + fmt1(roadTemp) + "°";
        if (roadLevel >= 2) return "⚠ " + I18n.t("Resbaladizo") + (rt.length() > 0 ? " · " + rt : "");
        if (!warnings.isEmpty() && warnings.get(0).km < 5) return "⚠ " + shortKind(warnings.get(0)) + " · " + Math.round(warnings.get(0).km) + " km";
        if (roadLevel == 1) return "❄ " + rt;
        if (!wiShifts.isEmpty() && wiShifts.get(0).from.length() > 0) {
            String f = wiShifts.get(0).from;
            try {
                java.util.Calendar c = java.util.Calendar.getInstance();
                int mins = Integer.parseInt(f.substring(0, 2)) * 60 + Integer.parseInt(f.substring(3, 5));
                int nowM = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
                if (mins - nowM <= 120 && mins - nowM > -30) return "💼 " + wiShifts.get(0).line();
            } catch (Throwable ignored) { }
        }
        Game g = nextGame();
        if (g != null && g.start - System.currentTimeMillis() < 18 * 3600000L && g.start > System.currentTimeMillis() - 3600000L)
            return "🎯 " + hm(g.start) + " " + g.location;
        return rt.length() > 0 ? rt : null;
    }

    private static String shortKind(Warning w) { return w.kind != null && w.kind.length() > 0 ? w.kind : I18n.t("Aviso de tráfico"); }

    static String fmt1(double v) { return String.format(Locale.US, "%+.1f", v).replace("+0.0", "0.0").replace("-0.0", "0.0"); }

    private static boolean isFi() { return "fi".equals(Locale.getDefault().getLanguage()); }

    // ───────────────────────── Home Assistant ─────────────────────────

    volatile String haStatus = "—";

    boolean haReady() { return haUrl().length() > 0 && prefs.getString("ha_token", "").length() > 0; }
    String haUrl() { String u = prefs.getString("ha_url", "").trim(); while (u.endsWith("/")) u = u.substring(0, u.length() - 1); return u; }

    static final class HaButton { String name, service, entity; }

    List<HaButton> haButtons() {
        List<HaButton> l = new ArrayList<HaButton>();
        try {
            JSONArray a = new JSONArray(prefs.getString("ha_buttons", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                HaButton b = new HaButton();
                b.name = o.optString("name"); b.service = o.optString("service"); b.entity = o.optString("entity");
                l.add(b);
            }
        } catch (Throwable ignored) { }
        return l;
    }

    void saveHaButtons(List<HaButton> l) {
        JSONArray a = new JSONArray();
        try {
            for (HaButton b : l) a.put(new JSONObject().put("name", b.name).put("service", b.service).put("entity", b.entity));
        } catch (Throwable ignored) { }
        prefs.edit().putString("ha_buttons", a.toString()).apply();
    }

    interface Result { void done(boolean ok, String msg); }

    /** service "switch.toggle", entity "switch.block_heater". */
    void haCall(final String service, final String entity, final Result r) {
        final String url = haUrl(), tok = prefs.getString("ha_token", "");
        bg(new Runnable() { public void run() {
            boolean ok; String msg;
            try {
                int dot = service.indexOf('.');
                if (dot <= 0) throw new Exception("service must be domain.service");
                JSONObject body = new JSONObject();
                if (entity != null && entity.length() > 0) body.put("entity_id", entity);
                http("POST", url + "/api/services/" + service.substring(0, dot) + "/" + service.substring(dot + 1), body.toString(), tok, 10000);
                ok = true; msg = "OK";
            } catch (Throwable e) { ok = false; msg = String.valueOf(e.getMessage()); }
            haStatus = (ok ? I18n.t("Conectado") : I18n.t("Error")) + " · " + hm(System.currentTimeMillis()) + (ok ? "" : " · " + msg);
            final boolean fo = ok; final String fm = msg;
            ui.post(new Runnable() { public void run() { if (r != null) r.done(fo, fm); }});
            post();
        }});
    }

    void haTest(final Result r) {
        final String url = haUrl(), tok = prefs.getString("ha_token", "");
        bg(new Runnable() { public void run() {
            boolean ok; String msg;
            try { msg = new JSONObject(http("GET", url + "/api/", null, tok, 8000)).optString("message", "OK"); ok = true; }
            catch (Throwable e) { ok = false; msg = String.valueOf(e.getMessage()); }
            haStatus = (ok ? I18n.t("Conectado") : I18n.t("Error")) + " · " + msg;
            final boolean fo = ok; final String fm = msg;
            ui.post(new Runnable() { public void run() { if (r != null) r.done(fo, fm); }});
            post();
        }});
    }

    /** Car data to HA (REST states API): device_tracker.norddrive + a few sensors. */
    private void haPublish() {
        final String url = haUrl(), tok = prefs.getString("ha_token", "");
        final double la = lat, lo = lon; final float sp = kmh; final int v = voltDeci; final double rt = roadTemp;
        bg(new Runnable() { public void run() {
            try {
                if (!Double.isNaN(la)) {
                    JSONObject a = new JSONObject().put("latitude", la).put("longitude", lo).put("gps_accuracy", 15)
                        .put("source_type", "gps").put("friendly_name", "NordDrive");
                    http("POST", url + "/api/states/device_tracker.norddrive", new JSONObject().put("state", sp > 5 ? "driving" : "parked").put("attributes", a).toString(), tok, 8000);
                    sensor(url, tok, "sensor.norddrive_speed", String.valueOf(Math.round(sp)), "km/h", "speed", "NordDrive speed");
                }
                if (v > 0) sensor(url, tok, "sensor.norddrive_battery", String.format(Locale.US, "%.1f", v / 10.0), "V", "voltage", "NordDrive battery");
                if (!Double.isNaN(rt)) sensor(url, tok, "sensor.norddrive_road_temperature", String.format(Locale.US, "%.1f", rt), "°C", "temperature", "Road temperature");
                sensor(url, tok, "sensor.norddrive_trip_km", String.format(Locale.US, "%.1f", tripActive ? tripDist / 1000 : 0), "km", "distance", "NordDrive trip");
                haStatus = I18n.t("Datos enviados") + " · " + hm(System.currentTimeMillis());
            } catch (Throwable e) { haStatus = I18n.t("Error") + ": " + e.getMessage(); }
            post();
        }});
    }

    private static void sensor(String url, String tok, String id, String state, String unit, String dc, String name) throws Exception {
        JSONObject a = new JSONObject().put("unit_of_measurement", unit).put("device_class", dc).put("friendly_name", name);
        http("POST", url + "/api/states/" + id, new JSONObject().put("state", state).put("attributes", a).toString(), tok, 8000);
    }

    // ───────────────────────── Trips, parking, Workinfo ─────────────────────────

    static final class Trip {
        long start, end; double dist; float maxKmh; double sLat, sLon, eLat, eLon; boolean work; String sName = "", eName = "";
        double hours() { return Math.max(0, (end - start) / 3600000.0); }
    }

    boolean tripActive;
    double tripDist;
    private long tripStart, lastMoving;
    private float tripMax;
    private double tSLat, tSLon, lastLat = Double.NaN, lastLon, stillLat = Double.NaN, stillLon;
    private File tripPoints;

    private File tripDir() { File d = new File(ctx.getFilesDir(), "trips"); if (!d.exists()) d.mkdirs(); return d; }

    private void tripLocation(Location l) {
        if (!prefs.getBoolean("trips_on", true)) return;
        if (l.hasAccuracy() && l.getAccuracy() > 60) return;
        long now = System.currentTimeMillis();
        double la = l.getLatitude(), lo = l.getLongitude();
        if (!tripActive) {
            if (kmh < 3) { stillLat = la; stillLon = lo; }
            if (kmh > 12) startTrip(now, Double.isNaN(stillLat) ? la : stillLat, Double.isNaN(stillLat) ? lo : stillLon);
            return;
        }
        if (kmh > 3) lastMoving = now;
        if (kmh > tripMax) tripMax = kmh;
        if (!Double.isNaN(lastLat)) {
            double d = dist(lastLat, lastLon, la, lo);
            if (d < 15) return;              // keep points ~15 m apart
            if (d < 2000) tripDist += d;     // ignore GPS jumps
        }
        lastLat = la; lastLon = lo;
        try {
            FileWriter w = new FileWriter(tripPoints, true);
            w.write(now + "," + String.format(Locale.US, "%.6f,%.6f,%.0f", la, lo, kmh) + "\n");
            w.close();
        } catch (Throwable ignored) { }
        saveActive();
    }

    private void startTrip(long now, double la, double lo) {
        tripActive = true; tripStart = now; lastMoving = now; tripDist = 0; tripMax = kmh;
        tSLat = la; tSLon = lo; lastLat = Double.NaN;
        tripPoints = new File(tripDir(), tripStart + ".csv");
        saveActive();
        // leaving work → clock out reminder
        if (nearWork(la, lo) && prefs.getBoolean("wi_remind", true)) remind(false);
        post();
    }

    private void tripTick(long nowEl) {
        if (tripActive && System.currentTimeMillis() - lastMoving > prefs.getInt("trip_stop_min", 4) * 60000L) endTrip();
    }

    private void endTrip() {
        if (!tripActive) return;
        tripActive = false;
        Trip t = new Trip();
        t.start = tripStart; t.end = lastMoving; t.dist = tripDist; t.maxKmh = tripMax;
        t.sLat = tSLat; t.sLon = tSLon;
        t.eLat = Double.isNaN(lastLat) ? tSLat : lastLat; t.eLon = Double.isNaN(lastLat) ? tSLon : lastLon;
        prefs.edit().remove("act_start").apply();
        if (t.dist < 300) { if (tripPoints != null) tripPoints.delete(); post(); return; }   // just moving the car
        t.work = nearWork(t.sLat, t.sLon) || nearWork(t.eLat, t.eLon);
        t.sName = placeName(t.sLat, t.sLon);
        t.eName = placeName(t.eLat, t.eLon);
        saveTrip(t);
        // parked here
        prefs.edit().putString("park_lat", String.valueOf(t.eLat)).putString("park_lon", String.valueOf(t.eLon)).putLong("park_at", t.end).apply();
        String ns = nearestSite(t.eLat, t.eLon);
        if (ns != null && prefs.getBoolean("wl_auto_site", true)) setSite(ns, false);
        if (nearWork(t.eLat, t.eLon) && prefs.getBoolean("wi_remind", true)) remind(true);
        final Trip ft = t;
        bg(new Runnable() { public void run() { geocode(ft); } });
        post();
    }

    private void saveActive() {
        prefs.edit().putLong("act_start", tripStart).putLong("act_moving", lastMoving).putFloat("act_dist", (float) tripDist)
            .putFloat("act_max", tripMax).putString("act_s", tSLat + "," + tSLon)
            .putString("act_last", Double.isNaN(lastLat) ? "" : lastLat + "," + lastLon).apply();
    }

    /** After a restart (the unit lost power with the ignition): continue or close the trip that was running. */
    private void restoreTrip() {
        long st = prefs.getLong("act_start", 0);
        if (st == 0) return;
        try {
            tripStart = st; lastMoving = prefs.getLong("act_moving", st); tripDist = prefs.getFloat("act_dist", 0); tripMax = prefs.getFloat("act_max", 0);
            String[] s = prefs.getString("act_s", "").split(",");
            tSLat = Double.parseDouble(s[0]); tSLon = Double.parseDouble(s[1]);
            String last = prefs.getString("act_last", "");
            if (last.length() > 0) { String[] p = last.split(","); lastLat = Double.parseDouble(p[0]); lastLon = Double.parseDouble(p[1]); }
            tripPoints = new File(tripDir(), tripStart + ".csv");
            tripActive = true;
            if (System.currentTimeMillis() - lastMoving > 5 * 60000L) endTrip();
        } catch (Throwable e) { prefs.edit().remove("act_start").apply(); tripActive = false; }
    }

    private void saveTrip(Trip t) {
        try {
            JSONObject o = new JSONObject().put("start", t.start).put("end", t.end).put("dist", t.dist).put("max", t.maxKmh)
                .put("sLat", t.sLat).put("sLon", t.sLon).put("eLat", t.eLat).put("eLon", t.eLon).put("work", t.work)
                .put("sName", t.sName).put("eName", t.eName);
            write(new File(tripDir(), t.start + ".json"), o.toString());
        } catch (Throwable ignored) { }
    }

    List<Trip> trips() {
        List<Trip> l = new ArrayList<Trip>();
        File[] fs = tripDir().listFiles();
        if (fs == null) return l;
        for (File f : fs) {
            if (!f.getName().endsWith(".json")) continue;
            try {
                JSONObject o = new JSONObject(read(f));
                Trip t = new Trip();
                t.start = o.getLong("start"); t.end = o.getLong("end"); t.dist = o.getDouble("dist"); t.maxKmh = (float) o.optDouble("max", 0);
                t.sLat = o.getDouble("sLat"); t.sLon = o.getDouble("sLon"); t.eLat = o.getDouble("eLat"); t.eLon = o.getDouble("eLon");
                t.work = o.optBoolean("work"); t.sName = o.optString("sName"); t.eName = o.optString("eName");
                l.add(t);
            } catch (Throwable ignored) { }
        }
        Collections.sort(l, new java.util.Comparator<Trip>() { public int compare(Trip a, Trip b) { return Long.compare(b.start, a.start); } });
        return l;
    }

    void setWork(Trip t, boolean w) { t.work = w; saveTrip(t); post(); }

    void deleteTrip(Trip t) {
        new File(tripDir(), t.start + ".json").delete();
        new File(tripDir(), t.start + ".csv").delete();
        post();
    }

    /** Saved place name (Home/Work) or the coordinates; replaced by a street address when online (see geocode). */
    private String placeName(double la, double lo) {
        Nav.Place h = Nav.savedPlace(ctx, "nav_home"), w = Nav.savedPlace(ctx, "nav_work");
        if (h != null && dist(la, lo, h.lat, h.lon) < 300) return I18n.t("Casa");
        if (w != null && dist(la, lo, w.lat, w.lon) < 300) return I18n.t("Trabajo");
        return String.format(Locale.US, "%.4f, %.4f", la, lo);
    }

    /** Street + town from OpenStreetMap Nominatim (one request per trip end). */
    private void geocode(Trip t) {
        boolean ch = false;
        try {
            if (t.sName.matches("[-0-9., ]+")) { String n = reverse(t.sLat, t.sLon); if (n != null) { t.sName = n; ch = true; } }
            Thread.sleep(1200);   // Nominatim: max 1 request / s
            if (t.eName.matches("[-0-9., ]+")) { String n = reverse(t.eLat, t.eLon); if (n != null) { t.eName = n; ch = true; } }
        } catch (Throwable ignored) { }
        if (ch) { saveTrip(t); post(); }
    }

    private static String reverse(double la, double lo) {
        try {
            JSONObject o = new JSONObject(http("GET", String.format(Locale.US,
                "https://nominatim.openstreetmap.org/reverse?format=json&zoom=17&addressdetails=1&lat=%.6f&lon=%.6f", la, lo), null, null, 8000));
            JSONObject a = o.optJSONObject("address");
            if (a == null) return null;
            String road = a.optString("road", ""), town = a.optString("town", a.optString("city", a.optString("village", a.optString("municipality", ""))));
            String hn = a.optString("house_number", "");
            String r = (road + (hn.length() > 0 ? " " + hn : "")).trim();
            return (r.length() > 0 ? r + (town.length() > 0 ? ", " + town : "") : town).trim();
        } catch (Throwable e) { return null; }
    }

    boolean nearWork(double la, double lo) {
        Nav.Place w = Nav.savedPlace(ctx, "nav_work");
        if (w != null && dist(la, lo, w.lat, w.lon) < prefs.getInt("work_radius", 300)) return true;
        for (WiSite x : wiSites) if (!Double.isNaN(x.lat) && dist(la, lo, x.lat, x.lon) < prefs.getInt("work_radius", 300)) return true;
        if (nearestSite(la, lo) != null) return true;
        try {
            JSONArray a = new JSONArray(prefs.getString("work_sites", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (dist(la, lo, o.getDouble("lat"), o.getDouble("lon")) < prefs.getInt("work_radius", 300)) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** Adds the current spot as an extra work site (job sites besides the saved Work place). */
    boolean addWorkSite(String name) {
        if (Double.isNaN(lat)) return false;
        try {
            JSONArray a = new JSONArray(prefs.getString("work_sites", "[]"));
            a.put(new JSONObject().put("name", name).put("lat", lat).put("lon", lon));
            prefs.edit().putString("work_sites", a.toString()).apply();
            return true;
        } catch (Throwable e) { return false; }
    }

    List<String[]> workSites() {
        List<String[]> l = new ArrayList<String[]>();
        try {
            JSONArray a = new JSONArray(prefs.getString("work_sites", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); l.add(new String[]{o.optString("name"), o.optString("lat"), o.optString("lon")}); }
        } catch (Throwable ignored) { }
        return l;
    }

    void removeWorkSite(int idx) {
        try {
            JSONArray a = new JSONArray(prefs.getString("work_sites", "[]")), b = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (i != idx) b.put(a.get(i));
            prefs.edit().putString("work_sites", b.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private void remind(boolean in) {
        if (!in && wiReady() && wiHoursToday > 0 && prefs.getBoolean("wi_skip_logged", true)) return;   // already logged in Workinfo
        pendingReminderIn = in;
        String m = in
            ? I18n.t("Llegaste al trabajo: recuerda empezar tu jornada en Workinfo.")
            : I18n.t("Saliendo del trabajo: recuerda terminar tu jornada en Workinfo.");
        if (in && !wiShifts.isEmpty()) m += "\n\n" + I18n.t("Turno de hoy:") + " " + wiShifts.get(0).line();
        pendingReminder = m;
        if (wiReady()) { wiAt = 0; }   // refresh logged hours soon
        post();
    }

    /** Text for Workinfo's driving log: the day's work trips with times, from → to and km. */
    String workDay(long dayStart) {
        SimpleDateFormat d = new SimpleDateFormat("d.M.yyyy", Locale.US);
        StringBuilder sb = new StringBuilder();
        double km = 0;
        List<Trip> l = trips();
        Collections.reverse(l);
        for (Trip t : l) {
            if (!t.work || t.start < dayStart || t.start >= dayStart + 86400000L) continue;
            km += t.dist / 1000;
            sb.append(hm(t.start)).append('–').append(hm(t.end)).append("  ").append(t.sName).append(" → ").append(t.eName)
              .append("  ").append(String.format(Locale.US, "%.1f km", t.dist / 1000)).append('\n');
        }
        if (sb.length() == 0) return null;
        return I18n.t("Viajes de trabajo") + " " + d.format(new Date(dayStart)) + "\n" + sb
            + I18n.t("Total") + String.format(Locale.US, ": %.1f km", km);
    }

    static long dayStart(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0); c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    File exportDir() {
        File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NordDrive");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** One trip as GPX (opens in Google Earth, Strava, GPX viewers, and your airsoft video tools). */
    File exportGpx(Trip t) throws Exception {
        File src = new File(tripDir(), t.start + ".csv");
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"NordDrive\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>")
            .append(esc(t.sName + " → " + t.eName)).append("</name><trkseg>\n");
        if (src.exists()) for (String line : read(src).split("\n")) {
            String[] p = line.split(",");
            if (p.length < 3) continue;
            sb.append("<trkpt lat=\"").append(p[1]).append("\" lon=\"").append(p[2]).append("\"><time>")
              .append(iso.format(new Date(Long.parseLong(p[0])))).append("</time></trkpt>\n");
        }
        sb.append("</trkseg></trk>\n</gpx>\n");
        File out = new File(exportDir(), "trip-" + new SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(new Date(t.start)) + ".gpx");
        write(out, sb.toString());
        return out;
    }

    File exportCsv() throws Exception {
        StringBuilder sb = new StringBuilder("date;start;end;from;to;km;minutes;max_kmh;type\n");
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        List<Trip> l = trips();
        Collections.reverse(l);
        for (Trip t : l) sb.append(d.format(new Date(t.start))).append(';').append(hm(t.start)).append(';').append(hm(t.end)).append(';')
            .append(t.sName.replace(';', ',')).append(';').append(t.eName.replace(';', ',')).append(';')
            .append(String.format(Locale.US, "%.1f;%d;%.0f", t.dist / 1000, Math.round(t.hours() * 60), t.maxKmh)).append(';')
            .append(t.work ? "work" : "private").append('\n');
        File out = new File(exportDir(), "trips.csv");
        write(out, sb.toString());
        return out;
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    double[] parking() {
        try {
            String a = prefs.getString("park_lat", null), b = prefs.getString("park_lon", null);
            if (a == null || b == null) return null;
            return new double[]{Double.parseDouble(a), Double.parseDouble(b), prefs.getLong("park_at", 0)};
        } catch (Throwable e) { return null; }
    }

    void parkHere() {
        if (Double.isNaN(lat)) return;
        prefs.edit().putString("park_lat", String.valueOf(lat)).putString("park_lon", String.valueOf(lon)).putLong("park_at", System.currentTimeMillis()).apply();
        post();
    }

    // ───────────────────────── Airsoft (kuulaportti.fi) ─────────────────────────

    static final class Game { int id; String name, location, address, team; long start, end; double lat, lon; int players, limit; }

    volatile List<Game> games = new ArrayList<Game>();
    volatile String kpStatus = "—";

    private void refreshGames() {
        bg(new Runnable() { public void run() {
            try {
                JSONArray a = new JSONObject(http("GET", "https://kuulaportti.fi/ajax.php?request=events&type=&subtype=upcoming&id=&browse=1", null, null, 15000)).getJSONArray("data");
                List<Game> l = new ArrayList<Game>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Game g = new Game();
                    g.id = o.optInt("id"); g.name = o.optString("name"); g.location = o.optString("location_name"); g.address = o.optString("address");
                    g.team = o.optString("team_name"); g.start = o.optLong("event_start") * 1000; g.end = o.optLong("event_end") * 1000;
                    g.lat = o.optDouble("lat", Double.NaN); g.lon = o.optDouble("lng", Double.NaN);
                    JSONObject pl = o.optJSONObject("players");
                    if (pl != null) {
                        java.util.Iterator<String> it = pl.keys();
                        while (it.hasNext()) { JSONObject f = pl.optJSONObject(it.next()); if (f != null) { g.players += f.optInt("count"); g.limit += f.optInt("limit"); } }
                    }
                    l.add(g);
                }
                Collections.sort(l, new java.util.Comparator<Game>() { public int compare(Game x, Game y) { return Long.compare(x.start, y.start); } });
                games = l;
                kpStatus = I18n.t("Actualizado") + " " + hm(System.currentTimeMillis());
            } catch (Throwable e) { kpStatus = I18n.t("Sin datos") + ": " + e.getMessage(); }
            post();
        }});
    }

    /** Games that match the filter words (team/field/name) or are within the radius of home (or here). */
    List<Game> myGames() {
        List<Game> out = new ArrayList<Game>();
        String f = prefs.getString("kp_filter", "").toLowerCase(Locale.ROOT).trim();
        String[] words = f.length() > 0 ? f.split("\\s*,\\s*") : new String[0];
        int radius = prefs.getInt("kp_radius", 150);
        Nav.Place home = Nav.savedPlace(ctx, "nav_home");
        double cla = home != null ? home.lat : lat, clo = home != null ? home.lon : lon;
        long now = System.currentTimeMillis();
        for (Game g : games) {
            if (g.end > 0 && g.end < now) continue;
            boolean ok = false;
            String hay = (g.name + " " + g.location + " " + g.team + " " + g.address).toLowerCase(Locale.ROOT);
            for (String w : words) if (w.length() > 1 && hay.contains(w)) ok = true;
            if (!ok && words.length == 0) ok = Double.isNaN(cla) || Double.isNaN(g.lat) || dist(cla, clo, g.lat, g.lon) / 1000 <= radius;
            if (ok) out.add(g);
        }
        return out;
    }

    Game nextGame() { List<Game> l = myGames(); return l.isEmpty() ? null : l.get(0); }

    // ───────────────────────── Workinfo.app / Pomolle API (read-only) ─────────────────────────
    // Company API (https://app.pomolle.fi/api/companies/v1, key from workinfo.app → Settings → API keys, sent as the
    // Authorization header). It can read shifts, work orders, work reports and kilometre reports but has no call to
    // create them, so NordDrive only READS: it never sends PUT/POST to Workinfo.

    static final class WiShift {
        String site = "", address = "", what = "", from = "", to = ""; double lat = Double.NaN, lon = Double.NaN; boolean order;
        String line() { return (from.length() > 0 ? from + (to.length() > 0 ? "–" + to : "") + "  " : "") + site + (what.length() > 0 ? " · " + what : ""); }
    }
    static final class WiSite { String name, address; double lat = Double.NaN, lon = Double.NaN; }

    volatile List<WiShift> wiShifts = new ArrayList<WiShift>();
    volatile List<WiSite> wiSites = new ArrayList<WiSite>();
    volatile double wiHoursToday = -1;
    /** date (yyyy-MM-dd) → km in Workinfo for the last 7 days. */
    volatile java.util.Map<String, Double> wiKm = new java.util.HashMap<String, Double>();
    volatile String wiStatus = "—";

    String wiBase() { String b = prefs.getString("wi_base", "https://app.pomolle.fi/api/companies/v1").trim(); while (b.endsWith("/")) b = b.substring(0, b.length() - 1); return b; }
    boolean wiReady() { return prefs.getString("wi_key", "").length() > 0 && prefs.getInt("wi_user", 0) > 0; }

    private String wiGet(String path) throws Exception {
        return http("GET", wiBase() + path, null, "raw:" + prefs.getString("wi_key", ""), 15000);
    }

    /** Responses are arrays, sometimes wrapped in an object: take the first array. */
    private static JSONArray arr(String js) throws Exception {
        js = js.trim();
        if (js.startsWith("[")) return new JSONArray(js);
        JSONObject o = new JSONObject(js);
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) { Object v = o.get(it.next()); if (v instanceof JSONArray) return (JSONArray) v; }
        return new JSONArray();
    }

    interface Users { void got(List<String[]> users, String error); }

    /** Names and ids only (the users endpoint also returns bank details: those are never kept). */
    void wiUsers(final Users cb) {
        bg(new Runnable() { public void run() {
            final List<String[]> l = new ArrayList<String[]>();
            String err = null;
            try {
                JSONArray a = arr(wiGet("/users"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject u = a.getJSONObject(i);
                    l.add(new String[]{String.valueOf(u.optInt("id")), (u.optString("firstname") + " " + u.optString("lastname")).trim()});
                }
            } catch (Throwable e) { err = String.valueOf(e.getMessage()); }
            final String fe = err;
            ui.post(new Runnable() { public void run() { cb.got(l, fe); } });
        }});
    }

    void wiRefresh() {
        bg(new Runnable() { public void run() {
            int me = prefs.getInt("wi_user", 0);
            SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            long now = System.currentTimeMillis();
            String today = d.format(new Date(now)), tomorrow = d.format(new Date(now + 86400000L)), weekAgo = d.format(new Date(now - 7 * 86400000L));
            try {
                List<WiShift> sh = new ArrayList<WiShift>();
                // shifts today
                JSONArray a = arr(wiGet("/work_shifts?start_time=" + today + "&end_time=" + tomorrow + "&user_ids[]=" + me));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    JSONObject u = o.optJSONObject("user");
                    if (u != null && u.optInt("id") != me) continue;
                    String st = o.optString("start_time", "");
                    if (st.length() >= 10 && !st.startsWith(today)) continue;
                    WiShift w = new WiShift();
                    w.from = clock(st); w.to = clock(o.optString("end_time", "")); w.what = o.optString("details", "");
                    JSONObject site = o.optJSONObject("site");
                    if (site != null) { w.site = site.optString("name"); w.address = site.optString("address"); }
                    sh.add(w);
                }
                // work orders today addressed to me
                try {
                    JSONArray wo = arr(wiGet("/work_orders?start_time=" + today + "&end_time=" + today));
                    for (int i = 0; i < wo.length(); i++) {
                        JSONObject o = wo.getJSONObject(i);
                        JSONArray uw = o.optJSONArray("user_work_orders");
                        boolean mine = uw == null || uw.length() == 0;
                        if (uw != null) for (int k = 0; k < uw.length(); k++) { JSONObject u = uw.getJSONObject(k).optJSONObject("user"); if (u != null && u.optInt("id") == me) mine = true; }
                        if (!mine) continue;
                        WiShift w = new WiShift();
                        w.order = true;
                        w.what = o.optString("subject", "") + ("urgent".equals(o.optString("priority")) ? " ⚠" : "");
                        JSONObject site = o.optJSONObject("site");
                        if (site != null) { w.site = site.optString("name"); w.address = site.optString("address"); }
                        sh.add(w);
                    }
                } catch (Throwable ignored) { }
                for (WiShift w : sh) { double[] g = geo(w.address); if (g != null) { w.lat = g[0]; w.lon = g[1]; } }
                Collections.sort(sh, new java.util.Comparator<WiShift>() { public int compare(WiShift x, WiShift y) { return x.from.compareTo(y.from); } });
                wiShifts = sh;
                // sites used this week become work sites (for the arrive/leave reminders)
                List<WiSite> sites = new ArrayList<WiSite>();
                for (WiShift w : sh) if (!Double.isNaN(w.lat)) { WiSite x = new WiSite(); x.name = w.site; x.address = w.address; x.lat = w.lat; x.lon = w.lon; sites.add(x); }
                // hours logged today + kilometres this week
                double hours = 0;
                try {
                    JSONArray wr = arr(wiGet("/work_reports?start_time=" + today + "&end_time=" + today));
                    for (int i = 0; i < wr.length(); i++) {
                        JSONObject o = wr.getJSONObject(i);
                        JSONObject u = o.optJSONObject("user");
                        if (u != null && u.optInt("id") == me && o.optString("date", today).startsWith(today)) hours += o.optDouble("hours", 0);
                        JSONObject site = o.optJSONObject("site");
                        if (u != null && u.optInt("id") == me && site != null && site.optString("address").length() > 0) {
                            double[] g = geo(site.optString("address"));
                            if (g != null) { WiSite x = new WiSite(); x.name = site.optString("name"); x.address = site.optString("address"); x.lat = g[0]; x.lon = g[1]; sites.add(x); }
                        }
                    }
                } catch (Throwable ignored) { }
                wiHoursToday = hours;
                java.util.Map<String, Double> km = new java.util.HashMap<String, Double>();
                try {
                    JSONArray ka = arr(wiGet("/kilometer_allowances?start_time=" + weekAgo + "&end_time=" + today));
                    for (int i = 0; i < ka.length(); i++) {
                        JSONObject o = ka.getJSONObject(i);
                        JSONObject u = o.optJSONObject("user");
                        if (u == null || u.optInt("id") != me) continue;
                        String day = o.optString("date", o.optString("starting_time", ""));
                        if (day.length() < 10) continue;
                        day = day.substring(0, 10);
                        Double prev = km.get(day);
                        km.put(day, (prev != null ? prev : 0) + o.optDouble("ride", 0));
                    }
                } catch (Throwable ignored) { }
                wiKm = km;
                wiSites = sites;
                try {
                    JSONArray sa = arr(wiGet("/sites"));
                    JSONArray keep = new JSONArray();
                    for (int i = 0; i < sa.length(); i++) {
                        JSONObject o = sa.getJSONObject(i);
                        String n = o.optString("name", "");
                        if (n.length() > 0) keep.put(new JSONObject().put("name", n).put("address", o.optString("address", "")));
                    }
                    if (keep.length() > 0) prefs.edit().putString("wl_wi_sites", keep.toString()).apply();
                    // look up a few addresses per refresh (OpenStreetMap allows 1 request/s); cached for good
                    int budget = 25;
                    for (int i = 0; i < keep.length() && budget > 0; i++) {
                        String ad = keep.getJSONObject(i).optString("address", "");
                        if (ad.length() >= 4 && prefs.getString("geo:" + ad.trim().toLowerCase(Locale.ROOT), null) == null) { geo(ad); budget--; }
                    }
                } catch (Throwable ignored) { }
                try {
                    JSONArray ta = arr(wiGet("/tasks"));
                    JSONArray names = new JSONArray();
                    for (int i = 0; i < ta.length(); i++) { String n = ta.getJSONObject(i).optString("name", ""); if (n.length() > 0) names.put(n); }
                    if (names.length() > 0) prefs.edit().putString("wl_wi_tasks", names.toString()).apply();
                } catch (Throwable ignored) { }
                wiStatus = I18n.t("Actualizado") + " " + hm(System.currentTimeMillis());
            } catch (Throwable e) { wiStatus = I18n.t("Error") + ": " + e.getMessage(); }
            post();
        }});
    }

    /** "2023-03-01T07:00:00.000+02:00" → "07:00" (in local time when there's an offset). */
    private static String clock(String iso) {
        if (iso == null || iso.length() < 16) return "";
        try {
            String x = iso.replace("Z", "+00:00");
            if (x.length() > 19 && (x.charAt(x.length() - 6) == '+' || x.charAt(x.length() - 6) == '-')) {
                x = x.substring(0, x.length() - 3) + x.substring(x.length() - 2);   // +02:00 → +0200
                String pat = x.contains(".") ? "yyyy-MM-dd'T'HH:mm:ss.SSSZ" : "yyyy-MM-dd'T'HH:mm:ssZ";
                return hm(new SimpleDateFormat(pat, Locale.US).parse(x).getTime());
            }
        } catch (Throwable ignored) { }
        return iso.substring(11, 16);
    }

    /** Address → coordinates (OpenStreetMap Nominatim), remembered so each address is looked up once. */
    private double[] geo(String address) {
        if (address == null || address.trim().length() < 4) return null;
        String key = "geo:" + address.trim().toLowerCase(Locale.ROOT);
        String c = prefs.getString(key, null);
        if (c != null) { if (c.length() == 0) return null; String[] p = c.split(","); return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])}; }
        try {
            Thread.sleep(1100);
            JSONArray a = new JSONArray(http("GET", "https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=fi&q=" + URLEncoder.encode(address, "UTF-8"), null, null, 8000));
            if (a.length() == 0) { prefs.edit().putString(key, "").apply(); return null; }
            double la = a.getJSONObject(0).getDouble("lat"), lo = a.getJSONObject(0).getDouble("lon");
            prefs.edit().putString(key, la + "," + lo).apply();
            return new double[]{la, lo};
        } catch (Throwable e) { return null; }
    }

    /** NordDrive work km per day for the last 7 days, next to Workinfo's km. */
    List<String[]> kmCompare() {
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.US), show = new SimpleDateFormat("EEE d.M.", Locale.getDefault());
        java.util.Map<String, Double> mine = new java.util.HashMap<String, Double>();
        for (Trip t : trips()) if (t.work) { String k = d.format(new Date(t.start)); Double p = mine.get(k); mine.put(k, (p != null ? p : 0) + t.dist / 1000); }
        List<String[]> out = new ArrayList<String[]>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 7; i++) {
            String k = d.format(new Date(now - i * 86400000L));
            Double a = mine.get(k), b = wiKm.get(k);
            if (a == null && b == null) continue;
            out.add(new String[]{show.format(new Date(now - i * 86400000L)), a != null ? String.format(Locale.US, "%.1f", a) : "—", b != null ? String.format(Locale.US, "%.1f", b) : "—",
                a != null && a > 1 && (b == null || b < a * 0.8) ? "!" : ""});
        }
        return out;
    }

    // ───────────────────────── Work panel: own task timer ─────────────────────────
    // The Workinfo API can't switch tasks, so NordDrive times them itself; the day's log goes to Workinfo by hand
    // (text / QR). Entries per day in prefs "wl_yyyy-MM-dd": [{task, site, start, end}].

    String curTask() { return prefs.getString("wl_cur", ""); }
    long curTaskStart() { return prefs.getLong("wl_cur_start", 0); }

    /** Workinfo's tasks (when the API is connected), else your own list. */
    List<String> taskNames() {
        List<String> l = new ArrayList<String>();
        try {
            JSONArray a = new JSONArray(prefs.getString(wiReady() ? "wl_wi_tasks" : "wl_tasks", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(a.getString(i));
            if (l.isEmpty() && wiReady()) { a = new JSONArray(prefs.getString("wl_tasks", "[]")); for (int i = 0; i < a.length(); i++) l.add(a.getString(i)); }
        } catch (Throwable ignored) { }
        if (l.isEmpty()) { l.add(I18n.t("Trabajo")); l.add(I18n.t("Viaje")); l.add(I18n.t("Pausa")); }
        return l;
    }

    void addOwnTask(String n) {
        try { JSONArray a = new JSONArray(prefs.getString("wl_tasks", "[]")); a.put(n); prefs.edit().putString("wl_tasks", a.toString()).apply(); } catch (Throwable ignored) { }
        post();
    }

    void removeOwnTask(String n) {
        try {
            JSONArray a = new JSONArray(prefs.getString("wl_tasks", "[]")), b = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!n.equals(a.getString(i))) b.put(a.getString(i));
            prefs.edit().putString("wl_tasks", b.toString()).apply();
        } catch (Throwable ignored) { }
        post();
    }

    private String siteNow() { return curSite(); }

    // ───── workplace (site) ─────

    String curSite() { return prefs.getString("wl_site", ""); }

    /** All workplaces: Workinfo's sites (API) or your own work places, each {name, address, lat, lon}. */
    List<WiSite> allSites() {
        List<WiSite> l = new ArrayList<WiSite>();
        try {
            if (wiReady()) {
                JSONArray a = new JSONArray(prefs.getString("wl_wi_sites", "[]"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    WiSite x = new WiSite(); x.name = o.optString("name"); x.address = o.optString("address", "");
                    String c = x.address.length() >= 4 ? prefs.getString("geo:" + x.address.trim().toLowerCase(Locale.ROOT), "") : "";
                    if (c != null && c.contains(",")) { String[] p = c.split(","); x.lat = Double.parseDouble(p[0]); x.lon = Double.parseDouble(p[1]); }
                    l.add(x);
                }
            }
            JSONArray a = new JSONArray(prefs.getString("work_sites", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                WiSite x = new WiSite(); x.name = o.optString("name"); x.address = ""; x.lat = o.optDouble("lat"); x.lon = o.optDouble("lon");
                l.add(x);
            }
            Nav.Place w = Nav.savedPlace(ctx, "nav_work");
            if (w != null) { WiSite x = new WiSite(); x.name = w.name != null && w.name.length() > 0 ? w.name : I18n.t("Trabajo"); x.address = w.sub != null ? w.sub : ""; x.lat = w.lat; x.lon = w.lon; l.add(x); }
        } catch (Throwable ignored) { }
        return l;
    }

    /** Workplaces sorted: nearest first (when we know where we are), then by name. */
    List<WiSite> sitesByDistance() {
        List<WiSite> l = allSites();
        final double la = lat, lo = lon;
        Collections.sort(l, new java.util.Comparator<WiSite>() { public int compare(WiSite a, WiSite b) {
            boolean ka = !Double.isNaN(a.lat) && !Double.isNaN(la), kb = !Double.isNaN(b.lat) && !Double.isNaN(la);
            if (ka && kb) return Double.compare(dist(la, lo, a.lat, a.lon), dist(la, lo, b.lat, b.lon));
            if (ka != kb) return ka ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        }});
        return l;
    }

    /** Name of the workplace within the work radius of (la, lo), or null. */
    String nearestSite(double la, double lo) {
        if (Double.isNaN(la)) return null;
        String best = null; double bd = prefs.getInt("work_radius", 300);
        for (WiSite x : allSites()) if (!Double.isNaN(x.lat)) { double d = dist(la, lo, x.lat, x.lon); if (d < bd) { bd = d; best = x.name; } }
        return best;
    }

    /** Change workplace. A running task is split: the time so far stays on the old site, it continues on the new one. */
    void setSite(String name, boolean manual) {
        if (name.equals(curSite())) return;
        String task = curTask();
        if (task.length() > 0) {
            stopTask();
            prefs.edit().putString("wl_site", name).apply();
            prefs.edit().putString("wl_cur", task).putLong("wl_cur_start", System.currentTimeMillis()).putString("wl_cur_site", name).apply();
        } else prefs.edit().putString("wl_site", name).apply();
        post();
    }

    /** Switch to task (stops the running one first). Same task again = stop. */
    void startTask(String name) {
        String cur = curTask();
        stopTask();
        if (name.equals(cur)) return;
        prefs.edit().putString("wl_cur", name).putLong("wl_cur_start", System.currentTimeMillis()).putString("wl_cur_site", siteNow()).apply();
        post();
    }

    void stopTask() {
        String cur = curTask();
        long st = curTaskStart();
        if (cur.length() == 0 || st == 0) return;
        long end = System.currentTimeMillis();
        if (end - st >= 60000) {
            String key = "wl_" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(st));
            try {
                JSONArray a = new JSONArray(prefs.getString(key, "[]"));
                a.put(new JSONObject().put("task", cur).put("site", prefs.getString("wl_cur_site", "")).put("start", st).put("end", end));
                prefs.edit().putString(key, a.toString()).apply();
            } catch (Throwable ignored) { }
        }
        prefs.edit().remove("wl_cur").remove("wl_cur_start").remove("wl_cur_site").apply();
        post();
    }

    /** Log entries of a day (running task included up to now): {task, site, startMs, endMs}. */
    List<Object[]> taskLog(long dayStart) {
        List<Object[]> l = new ArrayList<Object[]>();
        try {
            JSONArray a = new JSONArray(prefs.getString("wl_" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(dayStart)), "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                l.add(new Object[]{o.optString("task"), o.optString("site"), o.optLong("start"), o.optLong("end")});
            }
        } catch (Throwable ignored) { }
        long st = curTaskStart();
        if (curTask().length() > 0 && st >= dayStart && st < dayStart + 86400000L)
            l.add(new Object[]{curTask(), prefs.getString("wl_cur_site", ""), st, System.currentTimeMillis()});
        return l;
    }

    void deleteLogEntry(long dayStart, int idx) {
        String key = "wl_" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(dayStart));
        try {
            JSONArray a = new JSONArray(prefs.getString(key, "[]")), b = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (i != idx) b.put(a.get(i));
            prefs.edit().putString(key, b.toString()).apply();
        } catch (Throwable ignored) { }
        post();
    }

    /** Text to type into Workinfo: entries with times, and hours per task. */
    String taskSummary(long dayStart) {
        List<Object[]> l = taskLog(dayStart);
        if (l.isEmpty()) return null;
        StringBuilder sb = new StringBuilder(I18n.t("Tareas") + " " + new SimpleDateFormat("d.M.yyyy", Locale.US).format(new Date(dayStart)) + "\n");
        java.util.LinkedHashMap<String, Double> per = new java.util.LinkedHashMap<String, Double>();
        double tot = 0;
        for (Object[] e : l) {
            double h = ((Long) e[3] - (Long) e[2]) / 3600000.0;
            tot += h;
            String k = (((String) e[1]).length() > 0 ? e[1] + " — " : "") + e[0];
            Double p = per.get(k);
            per.put(k, (p != null ? p : 0) + h);
            sb.append(hm((Long) e[2])).append('–').append(hm((Long) e[3])).append("  ").append(e[0])
              .append(((String) e[1]).length() > 0 ? " @ " + e[1] : "").append(String.format(Locale.US, "  %.2f h", h)).append('\n');
        }
        sb.append('\n');
        for (java.util.Map.Entry<String, Double> x : per.entrySet()) sb.append(x.getKey()).append(String.format(Locale.US, ": %.2f h", x.getValue())).append('\n');
        sb.append(I18n.t("Total")).append(String.format(Locale.US, ": %.2f h", tot));
        return sb.toString();
    }

    /** Show the work panel: a task is running, a Workinfo shift is on now, or parked at a work site. */
    boolean atWork() {
        if (!prefs.getBoolean("wp_on", true)) return false;
        if (curTask().length() > 0) return true;
        if (!wiShifts.isEmpty()) {
            WiShift w = wiShifts.get(0);
            try {
                java.util.Calendar c = java.util.Calendar.getInstance();
                int nowM = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
                int f = Integer.parseInt(w.from.substring(0, 2)) * 60 + Integer.parseInt(w.from.substring(3, 5));
                int t = w.to.length() >= 5 ? Integer.parseInt(w.to.substring(0, 2)) * 60 + Integer.parseInt(w.to.substring(3, 5)) : f + 480;
                if (nowM >= f - 15 && nowM <= t + 15) return true;
            } catch (Throwable ignored) { }
        }
        return !tripActive && !Double.isNaN(lat) && kmh < 5 && nearWork(lat, lon);
    }

    // ───────────────────────── ABAX / Ecofleet (official mileage log) ─────────────────────────
    // ecofleet.com is now ABAX. Its Open API V4 (https://api.abax.cloud, OAuth2 client-credentials via
    // identity.abax.cloud) can read trips and SET each trip's commercial class (BusinessTrip / PrivateTrip) and
    // work-trip flag. NordDrive classifies automatically: a trip whose start or end is at a known work site, or whose
    // time overlaps your work (a Workinfo shift or a NordDrive work-task period), is BusinessTrip; everything else,
    // including when nothing confirms work, is PrivateTrip. Only trips still "Unknown" in ABAX are touched, so manual
    // choices and the ABAX app are never overridden.

    static final class AbaxTrip {
        String id = "", cls = "", addr = "";
        long start, end; double sLat = Double.NaN, sLon = Double.NaN, eLat = Double.NaN, eLon = Double.NaN;
        int meters; boolean business; String raw = "";
    }

    volatile List<AbaxTrip> abaxTrips = new ArrayList<AbaxTrip>();
    volatile String abaxStatus = "—", abaxLastRaw = "";
    private String abaxToken; private long abaxTokenExp;

    String abaxBase() { return prefs.getBoolean("abax_sandbox", false) ? "https://api-test.abax.cloud" : "https://api.abax.cloud"; }
    boolean abaxReady() { return prefs.getString("abax_id", "").length() > 0 && prefs.getString("abax_secret", "").length() > 0; }

    private synchronized String abaxAuth() throws Exception {
        if (abaxToken != null && System.currentTimeMillis() < abaxTokenExp - 60000) return abaxToken;
        String body = "grant_type=client_credentials"
            + "&client_id=" + URLEncoder.encode(prefs.getString("abax_id", ""), "UTF-8")
            + "&client_secret=" + URLEncoder.encode(prefs.getString("abax_secret", ""), "UTF-8")
            + "&scope=" + URLEncoder.encode("openid abax_profile open_api open_platform.trips", "UTF-8");
        HttpURLConnection c = Net.open("https://identity.abax.cloud/connect/token", 15000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        OutputStream o = c.getOutputStream(); o.write(body.getBytes("UTF-8")); o.close();
        int code = c.getResponseCode();
        String r = readStream(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        if (code >= 300) throw new Exception("login HTTP " + code + (code == 400 || code == 401 ? " (check client id/secret and that the key allows open_platform.trips)" : ""));
        JSONObject j = new JSONObject(r);
        abaxToken = j.getString("access_token");
        abaxTokenExp = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000;
        return abaxToken;
    }

    private static String readStream(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384]; int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    /** HttpURLConnection refuses PATCH on Android: force it, through the OkHttp delegate if needed. */
    private static void setMethod(HttpURLConnection c, String m) {
        try { c.setRequestMethod(m); return; } catch (Throwable ignored) { }
        try {
            Object t = c;
            try { java.lang.reflect.Field d = c.getClass().getDeclaredField("delegate"); d.setAccessible(true); Object dv = d.get(c); if (dv instanceof HttpURLConnection) t = dv; } catch (Throwable ignored) { }
            Class<?> k = t.getClass();
            while (k != null) {
                try { java.lang.reflect.Field f = k.getDeclaredField("method"); f.setAccessible(true); f.set(t, m); return; }
                catch (NoSuchFieldException e) { k = k.getSuperclass(); }
            }
        } catch (Throwable ignored) { }
    }

    private void abaxPatch(String path) throws Exception {
        String tok = abaxAuth();
        HttpURLConnection c = Net.open(abaxBase() + path, 15000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Authorization", "Bearer " + tok);
        c.setRequestProperty("Content-Length", "0");
        setMethod(c, "PATCH");
        int code = c.getResponseCode();
        String r = readStream(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        if (code >= 300) throw new Exception("set HTTP " + code + " " + r);
    }

    interface Result2 { void done(boolean ok, String msg); }

    void abaxTest(final Result2 cb) {
        bg(new Runnable() { public void run() {
            boolean ok; String msg;
            try { abaxToken = null; abaxAuth(); ok = true; msg = "OK"; }
            catch (Throwable e) { ok = false; msg = String.valueOf(e.getMessage()); }
            abaxStatus = (ok ? I18n.t("Conectado") : I18n.t("Error") + ": " + msg);
            final boolean fo = ok; final String fm = msg;
            ui.post(new Runnable() { public void run() { cb.done(fo, fm); } });
            post();
        }});
    }

    private static double num(JSONObject o, String... keys) {
        for (String k : keys) if (o.has(k) && !o.isNull(k)) return o.optDouble(k, Double.NaN);
        return Double.NaN;
    }

    private static long tripTime(JSONObject point, JSONObject trip, String... tripKeys) {
        // the timestamp may sit on the point or on the trip; try the usual names
        String[] keys = {"date", "timestamp", "datetime", "time", "date_time", "occurred_at"};
        for (JSONObject o : new JSONObject[]{point, trip}) {
            if (o == null) continue;
            for (String k : keys) { String v = o.optString(k, ""); long t = parseIso(v); if (t > 0) return t; }
        }
        for (String k : tripKeys) { String v = trip.optString(k, ""); long t = parseIso(v); if (t > 0) return t; }
        return 0;
    }

    private static long parseIso(String v) {
        if (v == null || v.length() < 16) return 0;
        try {
            String x = v.replace("Z", "+00:00");
            if (x.length() > 19 && (x.charAt(x.length() - 6) == '+' || x.charAt(x.length() - 6) == '-')) x = x.substring(0, x.length() - 3) + x.substring(x.length() - 2);
            String pat = x.contains(".") ? "yyyy-MM-dd'T'HH:mm:ss.SSSZ" : "yyyy-MM-dd'T'HH:mm:ssZ";
            return new SimpleDateFormat(pat, Locale.US).parse(x).getTime();
        } catch (Throwable e) { return 0; }
    }

    /** Were you working during this window? A work-task period, or a Workinfo shift today. */
    private boolean workingDuring(long a, long b) {
        if (a <= 0) return false;
        // NordDrive task-log entries that day (and the day before, for a trip around midnight)
        for (long ds : new long[]{dayStart(a), dayStart(a) - 86400000L}) {
            try {
                JSONArray arr = new JSONArray(prefs.getString("wl_" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(ds)), "[]"));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if (o.optLong("start") < b && o.optLong("end") > a) return true;
                }
            } catch (Throwable ignored) { }
        }
        if (curTaskStart() > 0 && curTaskStart() < b) return true;
        return false;
    }

    private boolean atWorkSite(double la, double lo) { return !Double.isNaN(la) && nearestSite(la, lo) != null; }

    void abaxSync(final boolean manual) {
        if (!abaxReady()) return;
        bg(new Runnable() { public void run() {
            try {
                String tok = abaxAuth();
                SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US); iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                long now = System.currentTimeMillis();
                int days = Math.max(1, Math.min(60, prefs.getInt("abax_days", 5)));
                String q = "/v4/trips?page_size=200&date_from=" + iso.format(new Date(now - days * 86400000L)) + "&date_to=" + iso.format(new Date(now + 3600000L));
                if (prefs.getString("abax_vehicle", "").length() > 0) q += "&vehicle_id=" + prefs.getString("abax_vehicle", "");
                String js = http("GET", abaxBase() + q, null, "raw:Bearer " + tok, 20000);
                JSONArray a = arr(js);
                List<AbaxTrip> list = new ArrayList<AbaxTrip>();
                java.util.HashSet<String> done = new java.util.HashSet<String>(java.util.Arrays.asList(prefs.getString("abax_done", "").split(",")));
                boolean auto = prefs.getBoolean("abax_auto", true);
                int set = 0;
                for (int i = 0; i < a.length() && i < 200; i++) {
                    JSONObject o = a.getJSONObject(i);
                    AbaxTrip t = new AbaxTrip();
                    t.id = o.optString("id", "");
                    if (i == 0) { abaxLastRaw = o.toString(); }
                    t.cls = o.optString("commercial_class", "Unknown");
                    t.meters = o.optInt("distance", 0);
                    JSONObject st = o.optJSONObject("start"), fi = o.optJSONObject("finish");
                    JSONObject sl = st != null ? st.optJSONObject("location") : null, fl = fi != null ? fi.optJSONObject("location") : null;
                    if (sl != null) { t.sLat = num(sl, "latitude", "lat"); t.sLon = num(sl, "longitude", "lon", "lng"); }
                    if (fl != null) { t.eLat = num(fl, "latitude", "lat"); t.eLon = num(fl, "longitude", "lon", "lng"); }
                    if (st != null) t.addr = st.optString("address", "");
                    t.start = tripTime(st, o, "start_date", "started_at", "from", "start_time");
                    t.end = tripTime(fi, o, "end_date", "ended_at", "to", "end_time");
                    if (t.end <= 0 && t.start > 0) t.end = t.start + Math.max(60000, o.optLong("duration", 0) * 1000);
                    t.business = atWorkSite(t.sLat, t.sLon) || atWorkSite(t.eLat, t.eLon) || workingDuring(t.start, t.end);
                    list.add(t);
                    if (auto && "Unknown".equals(t.cls) && t.id.length() > 0 && !done.contains(t.id)) {
                        try {
                            abaxPatch("/v4/trips/" + t.id + "/commercial-class/" + (t.business ? "BusinessTrip" : "PrivateTrip"));
                            abaxPatch("/v4/trips/" + t.id + "/work-trip/" + (t.business ? "true" : "false"));
                            t.cls = t.business ? "BusinessTrip" : "PrivateTrip";
                            done.add(t.id); set++;
                        } catch (Throwable e) { abaxStatus = I18n.t("Error") + ": " + e.getMessage(); }
                    }
                }
                // keep the processed-id list bounded
                StringBuilder sb = new StringBuilder();
                int keep = 0;
                for (String d : done) { if (d.length() == 0) continue; if (keep++ > 500) break; if (sb.length() > 0) sb.append(','); sb.append(d); }
                prefs.edit().putString("abax_done", sb.toString()).apply();
                abaxTrips = list;
                abaxStatus = I18n.t("Actualizado") + " " + hm(System.currentTimeMillis()) + (set > 0 ? " · " + set + " " + I18n.t("marcados") : "");
            } catch (Throwable e) { abaxStatus = I18n.t("Error") + ": " + e.getMessage(); }
            post();
        }});
    }

    /** Manual flip from the trip list. */
    void abaxSetClass(final AbaxTrip t, final boolean business, final Result2 cb) {
        bg(new Runnable() { public void run() {
            boolean ok; String msg;
            try {
                abaxPatch("/v4/trips/" + t.id + "/commercial-class/" + (business ? "BusinessTrip" : "PrivateTrip"));
                abaxPatch("/v4/trips/" + t.id + "/work-trip/" + (business ? "true" : "false"));
                t.cls = business ? "BusinessTrip" : "PrivateTrip"; t.business = business;
                java.util.HashSet<String> done = new java.util.HashSet<String>(java.util.Arrays.asList(prefs.getString("abax_done", "").split(",")));
                done.add(t.id);
                StringBuilder sb = new StringBuilder(); for (String d : done) if (d.length() > 0) { if (sb.length() > 0) sb.append(','); sb.append(d); }
                prefs.edit().putString("abax_done", sb.toString()).apply();
                ok = true; msg = "OK";
            } catch (Throwable e) { ok = false; msg = String.valueOf(e.getMessage()); }
            final boolean fo = ok; final String fm = msg;
            ui.post(new Runnable() { public void run() { cb.done(fo, fm); } });
            post();
        }});
    }

    static String abaxClassName(String cls) {
        if ("BusinessTrip".equals(cls)) return I18n.t("Trabajo");
        if ("PrivateTrip".equals(cls)) return I18n.t("Privado");
        if ("Commute".equals(cls)) return I18n.t("Trabajo-matka");
        return I18n.t("Sin marcar");
    }

    // ───────────────────────── small helpers ─────────────────────────

    static String hm(long t) { return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t)); }

    static String read(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    static void write(File f, String s) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(s.getBytes("UTF-8"));
        o.close();
    }
}
