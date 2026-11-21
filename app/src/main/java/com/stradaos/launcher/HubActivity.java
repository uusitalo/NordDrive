package com.stradaos.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** NordDrive tools page: Road · Home Assistant · Trips · Workinfo · Parking · Airsoft. Engine: {@link Hub}. */
public class HubActivity extends Activity implements Hub.Listener {

    // Order: Airsoft first (Osku's main thing), then work-related, then the rest.
    static final int T_AIRSOFT = 0, T_WORKINFO = 1, T_TRIPS = 2, T_PARKING = 3, T_ROAD = 4, T_HA = 5, T_ABAX = 6;
    static final String[] TABS = {"Airsoft", "Workinfo", "Viajes", "Estacionamiento", "Carretera", "Home Assistant", "Ecofleet (ABAX)"};
    static final String[] ICONS = {"my_location", "fact_check", "speed", "location_on", "ac_unit", "lightbulb", "car_repair"};

    private Hub hub;
    private float u = 1f;
    private int tab;
    private LinearLayout tabCol, body;
    private ScrollView scroll;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.init(this, getSharedPreferences("launcher", 0));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        hub = Hub.get(this);
        tab = getIntent().getIntExtra("tab", hub.prefs.getInt("hub_tab", 0));
        build();
    }

    @Override protected void onResume() { super.onResume(); hub.addListener(this); show(); }
    @Override protected void onPause() { hub.removeListener(this); super.onPause(); }
    @Override public void onConfigurationChanged(android.content.res.Configuration c) { super.onConfigurationChanged(c); build(); }
    @Override public void onHub() { if (tab != 1) show(); }   // don't rebuild while typing in forms

    private int px(float v) { return Math.round(v * u); }

    private TextView tv(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp * u);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return v;
    }

    private GradientDrawable round(int c, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(r * u); return g; }

    private void build() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        u = Math.min(Math.max(m.widthPixels, m.heightPixels) / 1024f, Math.min(m.widthPixels, m.heightPixels) / 600f);
        LinearLayout root = new LinearLayout(this);
        root.setBackgroundColor(Main.BG);
        root.setPadding(px(14), px(12), px(14), px(12));
        tabCol = new LinearLayout(this);
        tabCol.setOrientation(LinearLayout.VERTICAL);
        root.addView(tabCol, new LinearLayout.LayoutParams(px(230), -1));
        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(px(18), 0, px(6), px(20));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1f));
        setContentView(root);
        show();
    }

    private android.graphics.Bitmap icon(String n) {
        try { return android.graphics.BitmapFactory.decodeStream(getAssets().open("ic/" + n + ".png")); } catch (Throwable e) { return null; }
    }

    private void tabs() {
        tabCol.removeAllViews();
        LinearLayout back = new LinearLayout(this);
        back.setGravity(Gravity.CENTER_VERTICAL);
        ImageView bi = new ImageView(this);
        bi.setImageBitmap(icon("arrow_back"));
        bi.setColorFilter(Main.TEXT);
        back.addView(bi, new LinearLayout.LayoutParams(px(28), px(28)));
        TextView bt = tv("NordDrive", 22, Main.TEXT, true);
        bt.setPadding(px(10), 0, 0, 0);
        back.addView(bt);
        back.setPadding(px(6), 0, 0, px(14));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        tabCol.addView(back, new LinearLayout.LayoutParams(-1, px(56)));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(12), 0, px(8), 0);
            r.setBackground(round(i == tab ? Main.RED : Main.CARD, 14));
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(icon(ICONS[i]));
            iv.setColorFilter(Main.TEXT);
            r.addView(iv, new LinearLayout.LayoutParams(px(24), px(24)));
            TextView t = tv(I18n.t(TABS[i]), 17, Main.TEXT, true);
            t.setPadding(px(12), 0, 0, 0);
            r.addView(t);
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { tab = idx; hub.prefs.edit().putInt("hub_tab", idx).apply(); show(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(58));
            lp.bottomMargin = px(8);
            tabCol.addView(r, lp);
        }
    }

    private void show() {
        if (body == null) return;
        tabs();
        body.removeAllViews();
        switch (tab) {
            case T_WORKINFO: workinfo(); break;
            case T_TRIPS: trips(); break;
            case T_PARKING: parking(); break;
            case T_ROAD: road(); break;
            case T_HA: ha(); break;
            case T_ABAX: abax(); break;
            default: airsoft(); break;
        }
    }

    // ───── building blocks ─────

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(18), px(14), px(18), px(14));
        c.setBackground(round(Main.CARD, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(12);
        body.addView(c, lp);
        return c;
    }

    private void title(String t) {
        TextView v = tv(I18n.t(t), 26, Main.TEXT, true);
        v.setPadding(px(4), px(4), 0, px(12));
        body.addView(v);
    }

    private TextView line(LinearLayout c, String t, float sp, int color, boolean bold) {
        TextView v = tv(t, sp, color, bold);
        v.setPadding(0, px(2), 0, px(2));
        c.addView(v);
        return v;
    }

    private TextView button(LinearLayout row, String t, int color, View.OnClickListener l) {
        TextView b = tv(I18n.t(t), 16, Main.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(px(18), 0, px(18), 0);
        b.setBackground(round(color, 20));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(46));
        lp.rightMargin = px(10);
        lp.topMargin = px(8);
        row.addView(b, lp);
        return b;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r);
        return r;
    }

    private void toast(String m) { android.widget.Toast.makeText(this, I18n.t(m), android.widget.Toast.LENGTH_LONG).show(); }

    interface Text { void got(String s); }

    private void ask(String title, String hint, String value, boolean password, final Text cb) {
        final EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setSingleLine(true);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.t(title)).setView(e)
            .setPositiveButton("OK", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { cb.got(e.getText().toString().trim()); } })
            .setNegativeButton(I18n.t("Cancelar"), null).show();
    }

    private void qr(String title, String text) {
        Bitmap b = Main.qrBitmap(text, px(380));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(b);
        iv.setPadding(px(16), px(16), px(16), px(16));
        iv.setBackgroundColor(0xFFFFFFFF);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.t(title)).setView(iv).setPositiveButton("OK", null).show();
    }

    private void navTo(String name, double la, double lo) {
        Nav.Place p = new Nav.Place();
        p.name = name; p.lat = la; p.lon = lo;
        Hub.navRequest = p;
        startActivity(new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        finish();
    }

    // ───── Road ─────

    private void road() {
        title("Carretera");
        LinearLayout c = card();
        int lv = hub.roadLevel;
        int col = lv >= 2 ? 0xFFE5484D : lv == 1 ? 0xFFF5A524 : 0xFF3DDC84;
        line(c, lv >= 2 ? I18n.t("Resbaladizo: maneja con cuidado") : lv == 1 ? I18n.t("Cerca de cero: puede haber hielo") : I18n.t("Condiciones normales"), 22, col, true);
        String temps = (Double.isNaN(hub.roadTemp) ? "" : I18n.t("Carretera") + " " + Hub.fmt1(hub.roadTemp) + "°   ")
            + (Double.isNaN(hub.airTemp) ? "" : I18n.t("Aire") + " " + Hub.fmt1(hub.airTemp) + "°");
        if (temps.length() > 0) line(c, temps, 34, Main.TEXT, false);
        if (hub.roadCond.length() > 0) line(c, hub.roadCond, 17, Main.TEXT, false);
        if (hub.roadStation.length() > 0) line(c, I18n.t("Estación:") + " " + hub.roadStation, 14, Main.MUTED, false);
        if (hub.roadSection.length() > 0) {
            LinearLayout f = card();
            line(f, I18n.t("Pronóstico del tramo") + " · " + hub.roadSection, 15, Main.MUTED, true);
            line(f, hub.roadForecast, 17, Main.TEXT, false);
        }
        LinearLayout w = card();
        line(w, I18n.t("Avisos de tráfico cerca") + " (" + hub.prefs.getInt("road_radius", 20) + " km)", 15, Main.MUTED, true);
        if (hub.warnings.isEmpty()) line(w, I18n.t("Ninguno"), 17, Main.TEXT, false);
        for (Hub.Warning x : hub.warnings) {
            line(w, "⚠ " + x.kind + " · " + Math.round(x.km) + " km", 17, Main.TEXT, true);
            line(w, x.title + (x.place.length() > 0 ? " — " + x.place : ""), 14, Main.MUTED, false);
        }
        LinearLayout r = row(body);
        button(r, "Actualizar", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.refreshNow(); toast("Buscando…"); } });
        final boolean on = hub.prefs.getBoolean("road_on", true);
        button(r, on ? "Desactivar" : "Activar", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("road_on", !on).apply(); show(); } });
        line(body, hub.roadStatus + " · " + I18n.t("Datos: Fintraffic / digitraffic.fi, CC 4.0 BY"), 12, Main.MUTED, false);
    }

    // ───── Home Assistant ─────

    private void ha() {
        title("Home Assistant");
        LinearLayout c = card();
        line(c, I18n.t("Dirección:") + " " + (hub.haUrl().length() > 0 ? hub.haUrl() : "—"), 16, Main.TEXT, false);
        line(c, I18n.t("Token:") + " " + (hub.prefs.getString("ha_token", "").length() > 0 ? "••••••" : "—"), 16, Main.TEXT, false);
        line(c, hub.haStatus, 13, Main.MUTED, false);
        LinearLayout r = row(c);
        button(r, "Dirección", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Dirección de Home Assistant", "https://ha.example.fi", hub.haUrl(), false, new Text() { public void got(String s) { hub.prefs.edit().putString("ha_url", s).apply(); show(); } });
        }});
        button(r, "Token", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Token de acceso de larga duración", "Perfil → Seguridad → Tokens", "", true, new Text() { public void got(String s) { if (s.length() > 0) hub.prefs.edit().putString("ha_token", s).apply(); show(); } });
        }});
        button(r, "Probar", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            hub.haTest(new Hub.Result() { public void done(boolean ok, String msg) { toast(ok ? "Conectado" : msg); show(); } });
        }});
        final boolean pub = hub.prefs.getBoolean("ha_publish", true);
        button(r, pub ? "Enviar datos: sí" : "Enviar datos: no", pub ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            hub.prefs.edit().putBoolean("ha_publish", !pub).apply(); show();
        }});
        line(c, I18n.t("Se envían device_tracker.norddrive y sensor.norddrive_battery / _speed / _road_temperature / _trip_km cada minuto."), 12, Main.MUTED, false);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        body.addView(grid);
        final List<Hub.HaButton> bs = hub.haButtons();
        LinearLayout gr = null;
        for (int i = 0; i < bs.size(); i++) {
            if (i % 3 == 0) { gr = new LinearLayout(this); grid.addView(gr); }
            final Hub.HaButton b = bs.get(i);
            final int idx = i;
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            t.setBackground(round(Main.BTN, 18));
            TextView n = tv(b.name, 20, Main.TEXT, true);
            n.setGravity(Gravity.CENTER);
            t.addView(n);
            TextView s = tv(b.service + (b.entity.length() > 0 ? "\n" + b.entity : ""), 12, Main.MUTED, false);
            s.setGravity(Gravity.CENTER);
            t.addView(s);
            t.setOnClickListener(new View.OnClickListener() { public void onClick(final View v) {
                v.setAlpha(0.5f);
                hub.haCall(b.service, b.entity, new Hub.Result() { public void done(boolean ok, String msg) {
                    v.setAlpha(1f);
                    toast(ok ? b.name + " ✓" : I18n.t("Error") + ": " + msg);
                }});
            }});
            t.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                new AlertDialog.Builder(HubActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(b.name)
                    .setItems(new String[]{I18n.t("Borrar")}, new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                        bs.remove(idx); hub.saveHaButtons(bs); show();
                    }}).show();
                return true;
            }});
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(110), 1f);
            lp.rightMargin = px(10); lp.bottomMargin = px(10);
            gr.addView(t, lp);
        }
        if (gr != null) for (int k = bs.size() % 3; k > 0 && k < 3; k++) gr.addView(new View(this), new LinearLayout.LayoutParams(0, px(110), 1f));
        LinearLayout r2 = row(body);
        button(r2, "+ Botón", Main.RED, new View.OnClickListener() { public void onClick(View v) {
            ask("Nombre del botón", "Calefactor", "", false, new Text() { public void got(final String name) {
                if (name.length() == 0) return;
                ask("Servicio", "switch.toggle / script.turn_on / cover.toggle", "switch.toggle", false, new Text() { public void got(final String svc) {
                    ask("Entidad (opcional)", "switch.lohkolammitin", "", false, new Text() { public void got(String ent) {
                        Hub.HaButton b = new Hub.HaButton(); b.name = name; b.service = svc; b.entity = ent;
                        bs.add(b); hub.saveHaButtons(bs); show();
                    }});
                }});
            }});
        }});
        line(body, I18n.t("Mantén presionado un botón para borrarlo. Home Assistant tiene que ser accesible por internet (por ejemplo Nabu Casa o tu propio HTTPS)."), 12, Main.MUTED, false);
    }

    // ───── Trips ─────

    private final SimpleDateFormat day = new SimpleDateFormat("EEE d.M.", Locale.getDefault());

    private void trips() {
        title("Viajes");
        if (hub.tripActive) {
            LinearLayout c = card();
            line(c, I18n.t("Viaje en curso") + String.format(Locale.US, " · %.1f km", hub.tripDist / 1000), 20, Main.RED, true);
        }
        LinearLayout r = row(body);
        button(r, "Exportar CSV", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            try { toast(I18n.t("Guardado:") + " " + hub.exportCsv().getAbsolutePath()); } catch (Throwable e) { toast(I18n.t("Error") + ": " + e.getMessage()); }
        }});
        final boolean on = hub.prefs.getBoolean("trips_on", true);
        button(r, on ? "Registro: sí" : "Registro: no", on ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("trips_on", !on).apply(); show(); } });
        List<Hub.Trip> l = hub.trips();
        if (l.isEmpty()) { line(body, I18n.t("Todavía no hay viajes. Se guardan solos cuando manejas."), 16, Main.MUTED, false); return; }
        long lastDay = -1;
        int shown = 0;
        for (final Hub.Trip t : l) {
            if (shown++ > 60) break;
            long d = Hub.dayStart(t.start);
            if (d != lastDay) {
                lastDay = d;
                TextView h = tv(day.format(new Date(t.start)), 15, Main.MUTED, true);
                h.setPadding(px(4), px(12), 0, px(6));
                body.addView(h);
            }
            LinearLayout c = card();
            line(c, Hub.hm(t.start) + "–" + Hub.hm(t.end) + "   " + String.format(Locale.US, "%.1f km · %d min · max %.0f km/h", t.dist / 1000, Math.round(t.hours() * 60), t.maxKmh), 17, Main.TEXT, true);
            line(c, t.sName + "  →  " + t.eName, 15, Main.MUTED, false);
            LinearLayout br = row(c);
            button(br, t.work ? "Trabajo" : "Privado", t.work ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.setWork(t, !t.work); show(); } });
            button(br, "GPX", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                try { toast(I18n.t("Guardado:") + " " + hub.exportGpx(t).getAbsolutePath()); } catch (Throwable e) { toast(I18n.t("Error") + ": " + e.getMessage()); }
            }});
            button(br, "Borrar", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                new AlertDialog.Builder(HubActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(I18n.t("¿Borrar este viaje?"))
                    .setPositiveButton(I18n.t("Borrar"), new DialogInterface.OnClickListener() { public void onClick(DialogInterface dd, int w) { hub.deleteTrip(t); show(); } })
                    .setNegativeButton(I18n.t("Cancelar"), null).show();
            }});
        }
    }

    // ───── Workinfo ─────

    private void workinfo() {
        title("Workinfo");
        wiApi();
        taskLogCard();
        LinearLayout c = card();
        line(c, I18n.t("NordDrive marca como «Trabajo» los viajes que empiezan o terminan en el trabajo, y te recuerda marcar la entrada y la salida en Workinfo.app."), 15, Main.MUTED, false);
        final boolean rem = hub.prefs.getBoolean("wi_remind", true);
        LinearLayout r = row(c);
        button(r, rem ? "Recordatorios: sí" : "Recordatorios: no", rem ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("wi_remind", !rem).apply(); show(); } });
        button(r, "Probar recordatorio", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            Hub.pendingReminderIn = true; Hub.pendingReminder = I18n.t("Llegaste al trabajo: recuerda empezar tu jornada en Workinfo."); finish();
        }});

        LinearLayout s = card();
        line(s, I18n.t("Lugares de trabajo"), 18, Main.TEXT, true);
        Nav.Place w = Nav.savedPlace(this, "nav_work");
        line(s, "• " + I18n.t("Trabajo") + ": " + (w != null ? (w.name != null ? w.name : String.format(Locale.US, "%.4f, %.4f", w.lat, w.lon)) : I18n.t("sin guardar (Navegación → Trabajo)")), 15, Main.TEXT, false);
        List<String[]> sites = hub.workSites();
        for (int i = 0; i < sites.size(); i++) {
            final int idx = i;
            TextView t = line(s, "• " + sites.get(i)[0] + "   ✕", 15, Main.TEXT, false);
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { hub.removeWorkSite(idx); show(); } });
        }
        LinearLayout r2 = row(s);
        button(r2, "+ Añadir este lugar", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Nombre del lugar", "Työmaa", "", false, new Text() { public void got(String n) {
                if (!hub.addWorkSite(n.length() > 0 ? n : I18n.t("Lugar de trabajo"))) toast("Esperando el GPS…");
                show();
            }});
        }});

        LinearLayout q = card();
        line(q, I18n.t("Código QR de entrada de Workinfo"), 18, Main.TEXT, true);
        line(q, I18n.t("Si tu empresa usa códigos QR para marcar la entrada, guarda aquí el texto del código y NordDrive lo muestra al llegar para escanearlo con el celular."), 14, Main.MUTED, false);
        final String code = hub.prefs.getString("wi_qr", "");
        LinearLayout r3 = row(q);
        button(r3, code.length() > 0 ? "Cambiar código" : "Guardar código", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Texto del código QR", "https://…", code, false, new Text() { public void got(String s2) { hub.prefs.edit().putString("wi_qr", s2).apply(); show(); } });
        }});
        if (code.length() > 0) button(r3, "Mostrar", Main.RED, new View.OnClickListener() { public void onClick(View v) { qr("Workinfo", code); } });
        final ResolveInfo app = workinfoApp();
        if (app != null) button(r3, "Abrir Workinfo", Main.BTN, new View.OnClickListener() { public void onClick(View v) { openWorkinfo(); } });

        LinearLayout d = card();
        line(d, I18n.t("Diario de manejo para Workinfo"), 18, Main.TEXT, true);
        long today = Hub.dayStart(System.currentTimeMillis());
        LinearLayout r4 = row(d);
        for (int k = 0; k < 3; k++) {
            final long ds = today - k * 86400000L;
            final String txt = hub.workDay(ds);
            button(r4, k == 0 ? "Hoy" : k == 1 ? "Ayer" : day.format(new Date(ds)), txt != null ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                if (txt == null) { toast("No hay viajes de trabajo ese día"); return; }
                new AlertDialog.Builder(HubActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Workinfo").setMessage(txt)
                    .setPositiveButton(I18n.t("QR al celular"), new DialogInterface.OnClickListener() { public void onClick(DialogInterface dd, int w2) { qr(I18n.t("Escanéalo y pégalo en Workinfo"), txt); } })
                    .setNegativeButton("OK", null).show();
            }});
        }
        line(d, I18n.t("Escanea el QR con la cámara del iPhone, copia el texto y pégalo en el diario de manejo / kilómetros de Workinfo. La sincronización directa necesita la API de Workinfo (se pide a Silmu Software)."), 12, Main.MUTED, false);
    }

    private void wiApi() {
        LinearLayout c = card();
        boolean hasKey = hub.prefs.getString("wi_key", "").length() > 0;
        String who = hub.prefs.getString("wi_user_name", "");
        line(c, I18n.t("Conexión con la API de Workinfo"), 18, Main.TEXT, true);
        line(c, I18n.t("Clave:") + " " + (hasKey ? "••••••" : "—") + "    " + I18n.t("Persona:") + " " + (who.length() > 0 ? who : "—"), 15, Main.TEXT, false);
        line(c, hub.wiStatus, 13, Main.MUTED, false);
        LinearLayout r = row(c);
        button(r, "Clave API", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Clave API de Workinfo (Ajustes → Claves API)", "", "", true, new Text() { public void got(String k) {
                if (k.length() == 0) return;
                hub.prefs.edit().putString("wi_key", k).apply();
                chooseUser();
            }});
        }});
        if (hasKey) button(r, "Elegir persona", Main.BTN, new View.OnClickListener() { public void onClick(View v) { chooseUser(); } });
        if (hub.wiReady()) button(r, "Actualizar", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.refreshNow(); toast("Buscando…"); } });
        if (hasKey) button(r, "Quitar", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            hub.prefs.edit().remove("wi_key").remove("wi_user").remove("wi_user_name").apply(); show();
        }});
        line(c, I18n.t("Solo lectura: NordDrive lee tus turnos, órdenes de trabajo, horas y kilómetros, nunca cambia nada en Workinfo. La API de Workinfo no permite marcar la entrada ni guardar kilómetros desde otra app."), 12, Main.MUTED, false);
        if (!hub.wiReady()) return;

        LinearLayout t = card();
        line(t, I18n.t("Hoy"), 18, Main.TEXT, true);
        if (hub.wiShifts.isEmpty()) line(t, I18n.t("Sin turnos ni órdenes de trabajo hoy."), 15, Main.MUTED, false);
        for (final Hub.WiShift w : hub.wiShifts) {
            line(t, (w.order ? "📋 " : "💼 ") + w.line(), 17, Main.TEXT, true);
            if (w.address.length() > 0) line(t, w.address, 14, Main.MUTED, false);
            if (!Double.isNaN(w.lat)) { LinearLayout br = row(t); button(br, "Navegar", Main.RED, new View.OnClickListener() { public void onClick(View v) { navTo(w.site, w.lat, w.lon); } }); }
        }
        line(t, I18n.t("Horas registradas hoy:") + " " + (hub.wiHoursToday < 0 ? "—" : String.format(Locale.US, "%.2f h", hub.wiHoursToday)), 15,
            hub.wiHoursToday > 0 ? 0xFF3DDC84 : Main.MUTED, true);

        java.util.List<String[]> km = hub.kmCompare();
        if (!km.isEmpty()) {
            LinearLayout k = card();
            line(k, I18n.t("Kilómetros de trabajo: NordDrive / Workinfo"), 18, Main.TEXT, true);
            for (String[] x : km) line(k, x[0] + "    " + x[1] + " km  /  " + x[2] + " km" + ("!".equals(x[3]) ? "    ⚠ " + I18n.t("falta en Workinfo") : ""), 16,
                "!".equals(x[3]) ? 0xFFF5A524 : Main.TEXT, "!".equals(x[3]));
        }
    }

    private void taskLogCard() {
        LinearLayout c = card();
        line(c, I18n.t("Registro de tareas (panel de trabajo)"), 18, Main.TEXT, true);
        final long today = Hub.dayStart(System.currentTimeMillis());
        java.util.List<Object[]> l = hub.taskLog(today);
        if (l.isEmpty()) line(c, I18n.t("Hoy no hay tareas. Toca una tarea en el panel de trabajo del inicio para empezar a medirla."), 14, Main.MUTED, false);
        for (int i = 0; i < l.size(); i++) {
            final int idx = i;
            Object[] e = l.get(i);
            boolean running = i == l.size() - 1 && hub.curTask().length() > 0;
            TextView t = line(c, Hub.hm((Long) e[2]) + "–" + (running ? "…" : Hub.hm((Long) e[3])) + "   " + e[0] + (((String) e[1]).length() > 0 ? " @ " + e[1] : "")
                + String.format(Locale.US, "   %.2f h", ((Long) e[3] - (Long) e[2]) / 3600000.0) + (running ? "" : "   ✕"), 15, running ? Main.RED : Main.TEXT, running);
            if (!running) t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                new AlertDialog.Builder(HubActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(I18n.t("¿Borrar esta entrada?"))
                    .setPositiveButton(I18n.t("Borrar"), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { hub.deleteLogEntry(today, idx); show(); } })
                    .setNegativeButton(I18n.t("Cancelar"), null).show();
            }});
        }
        LinearLayout r = row(c);
        for (int k = 0; k < 2; k++) {
            final long ds = today - k * 86400000L;
            final String txt = hub.taskSummary(ds);
            button(r, k == 0 ? "Resumen de hoy" : "Resumen de ayer", txt != null ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                if (txt == null) { toast("No hay tareas ese día"); return; }
                new AlertDialog.Builder(HubActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Workinfo").setMessage(txt)
                    .setPositiveButton(I18n.t("QR al celular"), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { qr(I18n.t("Escanéalo y pégalo en Workinfo"), txt); } })
                    .setNegativeButton("OK", null).show();
            }});
        }
        LinearLayout tl = card();
        line(tl, hub.wiReady() ? I18n.t("Tareas: lista de Workinfo") : I18n.t("Tus tareas"), 16, Main.TEXT, true);
        for (final String n : hub.taskNames()) {
            TextView t = line(tl, "• " + n + (hub.wiReady() ? "" : "   ✕"), 15, Main.TEXT, false);
            if (!hub.wiReady()) t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { hub.removeOwnTask(n); show(); } });
        }
        if (!hub.wiReady()) {
            LinearLayout r2 = row(tl);
            button(r2, "+ Tarea", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                ask("Nombre de la tarea", "Asennus", "", false, new Text() { public void got(String n) { if (n.length() > 0) hub.addOwnTask(n); show(); } });
            }});
        }
        final boolean wp = hub.prefs.getBoolean("wp_on", true);
        final boolean as = hub.prefs.getBoolean("wl_auto_site", true);
        LinearLayout r3 = row(tl);
        button(r3, as ? "Lugar automático: sí" : "Lugar automático: no", as ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("wl_auto_site", !as).apply(); show(); } });
        button(r3, wp ? "Panel de trabajo: sí" : "Panel de trabajo: no", wp ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("wp_on", !wp).apply(); show(); } });
        line(tl, I18n.t("El panel aparece a la derecha del inicio cuando estás estacionado en el trabajo, durante tu turno de Workinfo o mientras mides una tarea."), 12, Main.MUTED, false);
    }

    private void chooseUser() {
        toast("Buscando…");
        hub.wiUsers(new Hub.Users() { public void got(final java.util.List<String[]> users, String error) {
            if (error != null) { toast(I18n.t("Error") + ": " + error + (error.contains("401") ? " — " + I18n.t("clave no válida") : "")); show(); return; }
            String[] names = new String[users.size()];
            for (int i = 0; i < names.length; i++) names[i] = users.get(i)[1];
            new AlertDialog.Builder(HubActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(I18n.t("¿Quién eres?"))
                .setItems(names, new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    hub.prefs.edit().putInt("wi_user", Integer.parseInt(users.get(w)[0])).putString("wi_user_name", users.get(w)[1]).apply();
                    hub.refreshNow();
                    show();
                }}).show();
        }});
    }

    private ResolveInfo workinfoApp() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo r : getPackageManager().queryIntentActivities(i, 0)) {
                String l = String.valueOf(r.loadLabel(getPackageManager())).toLowerCase(Locale.ROOT);
                if (l.contains("workinfo") || r.activityInfo.packageName.toLowerCase(Locale.ROOT).contains("workinfo")) return r;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private void openWorkinfo() {
        ResolveInfo r = workinfoApp();
        if (r == null) return;
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(r.activityInfo.packageName, r.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Throwable ignored) { }
    }

    // ───── Ecofleet / ABAX ─────

    private void abax() {
        title("Ecofleet (ABAX)");
        LinearLayout c = card();
        line(c, I18n.t("Marca cada viaje en tu diario de conducción de ABAX (antes Ecofleet) como trabajo o privado, automáticamente."), 15, Main.MUTED, false);
        boolean hasId = hub.prefs.getString("abax_id", "").length() > 0, hasSec = hub.prefs.getString("abax_secret", "").length() > 0;
        line(c, "Client ID: " + (hasId ? "••••••" : "—") + "    Secret: " + (hasSec ? "••••••" : "—"), 16, Main.TEXT, false);
        line(c, hub.abaxStatus, 13, Main.MUTED, false);
        LinearLayout r = row(c);
        button(r, "Client ID", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("ABAX Client ID", "developers.abax.cloud → API credentials", hub.prefs.getString("abax_id", ""), false, new Text() { public void got(String s) { hub.prefs.edit().putString("abax_id", s).apply(); show(); } });
        }});
        button(r, "Client Secret", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("ABAX Client Secret", "", "", true, new Text() { public void got(String s) { if (s.length() > 0) hub.prefs.edit().putString("abax_secret", s).apply(); show(); } });
        }});
        button(r, "Probar", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            hub.abaxTest(new Hub.Result2() { public void done(boolean ok, String msg) { toast(ok ? "Conectado" : msg); show(); } });
        }});
        if (hasId) button(r, "Quitar", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            hub.prefs.edit().remove("abax_id").remove("abax_secret").remove("abax_done").apply(); show();
        }});
        if (!hub.abaxReady()) {
            line(c, I18n.t("Crea credenciales de API en developers.abax.cloud (Getting Started → API credentials) y pégalas aquí. No pegues el secret en el chat."), 12, Main.MUTED, false);
            return;
        }
        LinearLayout o = card();
        final boolean auto = hub.prefs.getBoolean("abax_auto", true);
        LinearLayout r2 = row(o);
        button(r2, auto ? "Automático: sí" : "Automático: no", auto ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("abax_auto", !auto).apply(); show(); } });
        button(r2, "Sincronizar ahora", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.abaxSync(true); toast("Buscando…"); } });
        final boolean sb = hub.prefs.getBoolean("abax_sandbox", false);
        button(r2, sb ? "Entorno: pruebas" : "Entorno: real", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.prefs.edit().putBoolean("abax_sandbox", !sb).apply(); hub.abaxTest(new Hub.Result2(){ public void done(boolean ok,String m){ show(); }}); } });
        line(o, I18n.t("Trabajo = el viaje empieza o termina en un lugar de trabajo, o coincide con tu jornada (turno de Workinfo o tarea en curso). Lo demás es privado. Solo se tocan los viajes aún «Sin marcar» en ABAX."), 12, Main.MUTED, false);

        java.util.List<Hub.AbaxTrip> l = hub.abaxTrips;
        if (l.isEmpty()) { line(body, I18n.t("No hay viajes todavía. Toca «Sincronizar ahora».") + " (" + hub.abaxStatus + ")", 15, Main.MUTED, false); return; }
        SimpleDateFormat df = new SimpleDateFormat("EEE d.M. HH:mm", Locale.getDefault());
        int n = 0;
        for (final Hub.AbaxTrip t : l) {
            if (n++ >= 25) break;
            LinearLayout tc = card();
            String when = t.start > 0 ? df.format(new Date(t.start)) + (t.end > t.start ? "–" + Hub.hm(t.end) : "") : I18n.t("sin hora");
            line(tc, when + String.format(Locale.US, "   %.1f km", t.meters / 1000.0), 16, Main.TEXT, true);
            if (t.addr.length() > 0) line(tc, t.addr, 14, Main.MUTED, false);
            boolean biz = "BusinessTrip".equals(t.cls);
            line(tc, Hub.abaxClassName(t.cls), 15, biz ? 0xFF3DDC84 : "PrivateTrip".equals(t.cls) ? Main.MUTED : 0xFFF5A524, true);
            LinearLayout br = row(tc);
            button(br, "Trabajo", biz ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                hub.abaxSetClass(t, true, new Hub.Result2() { public void done(boolean ok, String m) { if (!ok) toast(I18n.t("Error") + ": " + m); show(); } });
            }});
            button(br, "Privado", !biz && "PrivateTrip".equals(t.cls) ? Main.RED : Main.BTN, new View.OnClickListener() { public void onClick(View v) {
                hub.abaxSetClass(t, false, new Hub.Result2() { public void done(boolean ok, String m) { if (!ok) toast(I18n.t("Error") + ": " + m); show(); } });
            }});
        }
        LinearLayout d = card();
        line(d, I18n.t("Diagnóstico"), 16, Main.TEXT, true);
        TextView raw = line(d, hub.abaxLastRaw.length() > 0 ? hub.abaxLastRaw : I18n.t("(sincroniza para ver un viaje)"), 12, Main.MUTED, false);
        raw.setTextIsSelectable(true);
        line(body, hub.abaxStatus + " · ABAX Open API V4", 12, Main.MUTED, false);
    }

    // ───── Parking ─────

    private void parking() {
        title("Estacionamiento");
        final double[] p = hub.parking();
        LinearLayout c = card();
        if (p == null) line(c, I18n.t("Todavía no hay lugar guardado. Se guarda solo al terminar cada viaje."), 16, Main.MUTED, false);
        else {
            line(c, String.format(Locale.US, "%.5f, %.5f", p[0], p[1]), 24, Main.TEXT, true);
            line(c, I18n.t("Guardado") + " " + new SimpleDateFormat("d.M. HH:mm", Locale.US).format(new Date((long) p[2])), 15, Main.MUTED, false);
            if (!Double.isNaN(hub.lat)) line(c, String.format(Locale.US, "%.0f m", Hub.dist(hub.lat, hub.lon, p[0], p[1])) + " " + I18n.t("desde aquí"), 15, Main.MUTED, false);
            LinearLayout r = row(c);
            button(r, "QR al iPhone", Main.RED, new View.OnClickListener() { public void onClick(View v) {
                qr(I18n.t("Abre el lugar en Apple Maps"), String.format(Locale.US, "https://maps.apple.com/?ll=%.6f,%.6f&q=%s", p[0], p[1], "NordDrive"));
            }});
        }
        LinearLayout r2 = row(body);
        button(r2, "Guardar aquí ahora", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.parkHere(); show(); } });
    }

    // ───── Airsoft ─────

    private void airsoft() {
        title("Airsoft · kuulaportti.fi");
        List<Hub.Game> l = hub.myGames();
        String f = hub.prefs.getString("kp_filter", "");
        LinearLayout r = row(body);
        button(r, f.length() > 0 ? I18n.t("Filtro:") + " " + f : I18n.t("Radio:") + " " + hub.prefs.getInt("kp_radius", 150) + " km", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Equipos o campos (separados por comas)", "Turkusoft, Häämäki", hub.prefs.getString("kp_filter", ""), false, new Text() { public void got(String s) {
                hub.prefs.edit().putString("kp_filter", s).apply(); show();
            }});
        }});
        button(r, "Distancia", Main.BTN, new View.OnClickListener() { public void onClick(View v) {
            ask("Distancia máxima desde Casa (km)", "150", String.valueOf(hub.prefs.getInt("kp_radius", 150)), false, new Text() { public void got(String s) {
                try { hub.prefs.edit().putInt("kp_radius", Math.max(5, Integer.parseInt(s))).apply(); } catch (Throwable ignored) { }
                show();
            }});
        }});
        button(r, "Actualizar", Main.BTN, new View.OnClickListener() { public void onClick(View v) { hub.refreshNow(); toast("Buscando…"); } });
        if (l.isEmpty()) line(body, I18n.t("No hay partidas próximas con este filtro.") + " (" + hub.kpStatus + ")", 16, Main.MUTED, false);
        SimpleDateFormat df = new SimpleDateFormat("EEE d.M. HH:mm", Locale.getDefault());
        int n = 0;
        for (final Hub.Game g : l) {
            if (n++ >= 15) break;
            LinearLayout c = card();
            line(c, df.format(new Date(g.start)) + (g.end > 0 ? "–" + Hub.hm(g.end) : ""), 15, n == 1 ? Main.RED : Main.MUTED, true);
            line(c, g.name, 20, Main.TEXT, true);
            String dist = Double.isNaN(hub.lat) || Double.isNaN(g.lat) ? "" : String.format(Locale.US, " · %.0f km", Hub.dist(hub.lat, hub.lon, g.lat, g.lon) / 1000);
            line(c, g.location + dist + (g.team.length() > 0 ? " · " + g.team : "") + (g.limit > 0 ? " · " + g.players + "/" + g.limit : ""), 15, Main.MUTED, false);
            if (!Double.isNaN(g.lat)) {
                LinearLayout br = row(c);
                button(br, "Navegar", Main.RED, new View.OnClickListener() { public void onClick(View v) { navTo(g.location, g.lat, g.lon); } });
            }
        }
        line(body, hub.kpStatus + " · kuulaportti.fi", 12, Main.MUTED, false);
    }
}
