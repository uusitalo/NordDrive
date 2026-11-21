package com.stradaos.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * NordDrive radio page (FYT units: MCU tuner such as the TDA7708). Station name and frequency large, a tuning dial
 * you drag, seek/step, FM/AM, NordDrive's own 12 favourites (tap = tune, hold = save/clear) and the head unit's
 * station list filled by "Search". Leaving the page keeps the radio playing; ⏻ gives the sound back.
 */
public class RadioActivity extends Activity implements FytRadio.Listener {

    private FytRadio r;
    private float u = 1f;
    private FrameLayout frame;
    private TextView psTv, freqTv, unitTv, rtTv, flagsTv, statusTv, fmBtn, amBtn, searchBtn;
    private ImageView powerIc;
    private Dial dial;
    private LinearLayout favRow, listRow;
    private TextView[] toggles = new TextView[4];
    private String lastFavSig = "", lastListSig = "";
    // Stock (non-FYT) mode: control the factory radio app through its media session
    private boolean stockMode;
    private android.media.session.MediaController stockCtl;
    private TextView stockStation, stockState;
    private final android.os.Handler sh = new android.os.Handler();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.init(this, getSharedPreferences("launcher", 0));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        r = FytRadio.get(this);
        build();
        if (getIntent().getBooleanExtra("play", true) && !r.playing()) r.on();
    }

    @Override protected void onResume() {
        super.onResume();
        r.addListener(this);
        if (stockMode) { sh.post(stockTick); } else onRadio();
    }
    @Override protected void onPause() { r.removeListener(this); sh.removeCallbacks(stockTick); super.onPause(); }

    private final Runnable stockTick = new Runnable() { public void run() {
        sh.removeCallbacks(this);
        refreshStock();
        sh.postDelayed(this, 1500);
    }};
    @Override public void onConfigurationChanged(android.content.res.Configuration c) { super.onConfigurationChanged(c); build(); onRadio(); }

    private int px(float v) { return Math.round(v * u); }

    private TextView tv(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp * u);
        v.setTextColor(color);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return v;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius * u);
        return g;
    }

    private Bitmap icon(String name) {
        try { return BitmapFactory.decodeStream(getAssets().open("ic/" + name + ".png")); } catch (Throwable e) { return null; }
    }

    private ImageView iconBtn(String name, float size, int bg, View.OnClickListener l) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(icon(name));
        iv.setColorFilter(new PorterDuffColorFilter(Main.TEXT, PorterDuff.Mode.SRC_IN));
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int p = px(size * 0.26f);
        iv.setPadding(p, p, p, p);
        iv.setBackground(round(bg, size / 2));
        iv.setOnClickListener(l);
        return iv;
    }

    private TextView chip(String t, View.OnClickListener l) {
        TextView v = tv(I18n.t(t), 17, Main.TEXT, true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(px(16), 0, px(16), 0);
        v.setBackground(round(Main.BTN, 20));
        v.setOnClickListener(l);
        return v;
    }

    private void build() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        int w = m.widthPixels, h = m.heightPixels;
        u = Math.min(Math.max(w, h) / 1024f, Math.min(w, h) / 600f);
        if (frame == null) { frame = new FrameLayout(this); setContentView(frame); }
        frame.removeAllViews();
        frame.setBackgroundColor(Main.BG);
        lastFavSig = lastListSig = "";
        stockMode = !FytRadio.available(this) && StockRadio.available(this);
        if (stockMode) { buildStock(); return; }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(20), px(12), px(20), px(12));
        frame.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // ── top bar: back · title · FM/AM · settings toggles · search
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(top, new LinearLayout.LayoutParams(-1, px(52)));
        top.addView(iconBtn("arrow_back", 48, Main.BTN, new View.OnClickListener() { public void onClick(View v) { finish(); } }),
            new LinearLayout.LayoutParams(px(48), px(48)));
        TextView title = tv(I18n.t("Radio"), 24, Main.TEXT, true);
        title.setPadding(px(14), 0, px(18), 0);
        top.addView(title);
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(round(Main.BTN, 22));
        fmBtn = tv("FM", 18, Main.TEXT, true); amBtn = tv("AM", 18, Main.TEXT, true);
        for (final TextView t : new TextView[]{fmBtn, amBtn}) {
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.band(t == fmBtn); } });
            seg.addView(t, new LinearLayout.LayoutParams(px(70), px(44)));
        }
        top.addView(seg, new LinearLayout.LayoutParams(-2, px(44)));
        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        final int[] codes = {FytRadio.C_STEREO, FytRadio.C_LOC, FytRadio.C_AF, FytRadio.C_TA};
        String[] names = {"Estéreo", "Local", "AF", "TA"};
        for (int i = 0; i < 4; i++) {
            final int c = codes[i];
            toggles[i] = chip(names[i], new View.OnClickListener() { public void onClick(View v) { r.toggle(c); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(44));
            lp.leftMargin = px(8);
            top.addView(toggles[i], lp);
        }
        TextView diag = chip("Diagnóstico", new View.OnClickListener() { public void onClick(View v) { showDiag(); } });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, px(44));
        dlp.leftMargin = px(8);
        top.addView(diag, dlp);
        searchBtn = chip("Buscar emisoras", new View.OnClickListener() { public void onClick(View v) { r.search(); } });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, px(44));
        slp.leftMargin = px(16);
        top.addView(searchBtn, slp);

        // ── station display
        LinearLayout disp = new LinearLayout(this);
        disp.setOrientation(LinearLayout.VERTICAL);
        disp.setGravity(Gravity.CENTER_HORIZONTAL);
        disp.setPadding(0, px(6), 0, 0);
        col.addView(disp, new LinearLayout.LayoutParams(-1, 0, 1f));
        psTv = tv("", 30, Main.MUTED, true);
        psTv.setGravity(Gravity.CENTER);
        disp.addView(psTv, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout fr = new LinearLayout(this);
        fr.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        freqTv = tv("—", 118, Main.TEXT, true);
        freqTv.setIncludeFontPadding(false);
        unitTv = tv("MHz", 28, Main.RED, true);
        unitTv.setPadding(px(10), 0, 0, px(18));
        fr.addView(freqTv);
        fr.addView(unitTv);
        disp.addView(fr, new LinearLayout.LayoutParams(-1, -2));
        rtTv = tv("", 20, Main.TEXT, false);
        rtTv.setGravity(Gravity.CENTER);
        rtTv.setSelected(true);
        rtTv.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        rtTv.setMarqueeRepeatLimit(-1);
        disp.addView(rtTv, new LinearLayout.LayoutParams(-1, -2));
        flagsTv = tv("", 15, Main.MUTED, true);
        flagsTv.setGravity(Gravity.CENTER);
        flagsTv.setPadding(0, px(4), 0, 0);
        disp.addView(flagsTv, new LinearLayout.LayoutParams(-1, -2));

        // ── dial
        dial = new Dial(this);
        col.addView(dial, new LinearLayout.LayoutParams(-1, px(84)));

        // ── transport: seek ‹‹  step ‹  power  step ›  seek ››
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER);
        tr.setPadding(0, px(6), 0, px(6));
        col.addView(tr, new LinearLayout.LayoutParams(-1, px(84)));
        addT(tr, iconBtn("skip_previous", 64, Main.BTN, new View.OnClickListener() { public void onClick(View v) { r.seek(false); } }), 64);
        ImageView stepDown = iconBtn("chevron_right", 64, Main.BTN, new View.OnClickListener() { public void onClick(View v) { r.step(false); } });
        stepDown.setRotation(180);
        addT(tr, stepDown, 64);
        ImageView pw = iconBtn("pause", 72, Main.RED, new View.OnClickListener() { public void onClick(View v) {
            if (r.playing()) r.off(); else r.on();
        }});
        powerIc = pw;
        addT(tr, pw, 72);
        addT(tr, iconBtn("chevron_right", 64, Main.BTN, new View.OnClickListener() { public void onClick(View v) { r.step(true); } }), 64);
        addT(tr, iconBtn("skip_next", 64, Main.BTN, new View.OnClickListener() { public void onClick(View v) { r.seek(true); } }), 64);

        // ── favourites
        col.addView(label("Favoritas  ·  toca para sintonizar, mantén para guardar"));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        favRow = new LinearLayout(this);
        hs.addView(favRow);
        col.addView(hs, new LinearLayout.LayoutParams(-1, px(72)));

        // ── station list from the head unit (after Search)
        col.addView(label("Lista de emisoras de la pantalla"));
        HorizontalScrollView ls = new HorizontalScrollView(this);
        ls.setHorizontalScrollBarEnabled(false);
        listRow = new LinearLayout(this);
        ls.addView(listRow);
        col.addView(ls, new LinearLayout.LayoutParams(-1, px(48)));

        statusTv = tv("", 13, Main.MUTED, false);
        col.addView(statusTv);
    }

    private TextView label(String t) {
        TextView l = tv(I18n.t(t), 14, Main.MUTED, true);
        l.setPadding(px(4), px(8), 0, px(4));
        return l;
    }

    private void addT(LinearLayout row, View v, float size) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(size), px(size));
        lp.leftMargin = lp.rightMargin = px(14);
        row.addView(v, lp);
    }

    @Override public void onRadio() {
        if (stockMode) return;
        if (freqTv == null) return;
        r.learnName();
        boolean on = r.playing();
        freqTv.setText(FytRadio.fmt(r.khz));
        unitTv.setText(FytRadio.unit(r.khz > 0 ? r.khz : (r.fm ? 98000 : 900)));
        psTv.setText(r.ps.length() > 0 ? r.ps : (on ? I18n.t("Radio") + " " + (r.fm ? "FM" : "AM") : I18n.t("Radio apagada · toca ▶")));
        psTv.setTextColor(r.ps.length() > 0 ? Main.TEXT : Main.MUTED);
        rtTv.setText(r.rt);
        StringBuilder f = new StringBuilder();
        if (r.stereo) f.append("STEREO   ");
        if (r.tp) f.append("TP   ");
        if (r.ta) f.append("TA   ");
        if (r.searching) f.append(I18n.t("Buscando…"));
        flagsTv.setText(f.toString().trim());
        boolean[] st = {r.stereo, r.loc, r.af, r.taOn};
        for (int i = 0; i < 4; i++) toggles[i].setBackground(round(st[i] ? Main.RED : Main.BTN, 20));
        fmBtn.setBackground(round(r.fm ? Main.RED : 0, 22));
        amBtn.setBackground(round(!r.fm ? Main.RED : 0, 22));
        searchBtn.setBackground(round(r.searching ? Main.RED : Main.BTN, 20));
        powerIc.setImageBitmap(icon(on ? "pause" : "play_arrow"));
        powerIc.setBackground(round(on ? Main.RED : Main.BTN, 36));
        String st2 = r.status;
        if (r.socFm()) st2 = I18n.t("En esta pantalla el sintonizador lo maneja la app de radio de fábrica: si no cambia de emisora, ábrela una vez.");
        else if (!r.connected()) st2 = I18n.t("Conectando con el sintonizador…") + " (" + r.status + ")";
        else st2 = "";
        statusTv.setText(st2);
        dial.invalidate();
        fillFavs();
        fillList();
    }

    private void fillFavs() {
        StringBuilder sig = new StringBuilder().append(r.khz);
        for (int i = 0; i < FytRadio.FAV_N; i++) sig.append('|').append(r.favKhz(i)).append(r.favName(i));
        if (sig.toString().equals(lastFavSig)) return;
        lastFavSig = sig.toString();
        favRow.removeAllViews();
        for (int i = 0; i < FytRadio.FAV_N; i++) {
            final int idx = i, k = r.favKhz(i);
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER);
            boolean cur = k > 0 && Math.abs(k - r.khz) < 5;
            c.setBackground(round(cur ? Main.RED : Main.CARD, 14));
            if (k > 0) {
                String n = r.favName(i);
                TextView a = tv(n.length() > 0 ? n : FytRadio.fmt(k), 18, Main.TEXT, true);
                a.setGravity(Gravity.CENTER);
                c.addView(a, new LinearLayout.LayoutParams(-1, -2));
                TextView b = tv(FytRadio.fmt(k) + " " + FytRadio.unit(k), 13, cur ? Main.TEXT : Main.MUTED, false);
                b.setGravity(Gravity.CENTER);
                if (n.length() > 0) c.addView(b, new LinearLayout.LayoutParams(-1, -2));
            } else {
                TextView a = tv("+  " + (i + 1), 18, Main.MUTED, true);
                a.setGravity(Gravity.CENTER);
                c.addView(a);
            }
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if (k > 0) r.tune(k); else r.saveFav(idx);
            }});
            c.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) { favMenu(idx); return true; } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(150), -1);
            lp.rightMargin = px(10);
            favRow.addView(c, lp);
        }
    }

    private void favMenu(final int i) {
        String cur = FytRadio.fmt(r.khz) + " " + FytRadio.unit(r.khz) + (r.ps.length() > 0 ? " · " + r.ps : "");
        String[] items = r.favKhz(i) > 0
            ? new String[]{I18n.t("Guardar aquí:") + " " + cur, I18n.t("Borrar")}
            : new String[]{I18n.t("Guardar aquí:") + " " + cur};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.t("Favorita") + " " + (i + 1))
            .setItems(items, new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                if (w == 0) r.saveFav(i); else r.clearFav(i);
            }}).show();
    }

    private void fillList() {
        int[] p = r.mcuPresets;
        StringBuilder sig = new StringBuilder().append(r.khz).append(r.fm);
        for (int k : p) sig.append(',').append(k);
        if (sig.toString().equals(lastListSig)) return;
        lastListSig = sig.toString();
        listRow.removeAllViews();
        if (p.length == 0) {
            TextView e = tv(I18n.t("Vacía: toca «Buscar emisoras» arriba"), 15, Main.MUTED, false);
            e.setGravity(Gravity.CENTER_VERTICAL);
            listRow.addView(e, new LinearLayout.LayoutParams(-2, -1));
            return;
        }
        for (int i = 0; i < p.length; i++) {
            final int idx = i, k = p[i];
            if ((k >= 64000) != r.fm) continue;
            boolean cur = Math.abs(k - r.khz) < 5;
            TextView c = tv(FytRadio.fmt(k), 17, Main.TEXT, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(px(18), 0, px(18), 0);
            c.setBackground(round(cur ? Main.RED : Main.BTN, 20));
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.tune(k); } });
            c.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) { r.selectMcuPreset(idx); return true; } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
            lp.rightMargin = px(8);
            listRow.addView(c, lp);
        }
    }

    private void buildStock() {
        String pkg = StockRadio.installedPackage(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(24), px(16), px(24), px(16));
        frame.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(top, new LinearLayout.LayoutParams(-1, px(56)));
        top.addView(iconBtn("arrow_back", 48, Main.BTN, new View.OnClickListener() { public void onClick(View v) { finish(); } }),
            new LinearLayout.LayoutParams(px(48), px(48)));
        TextView title = tv(I18n.t("Radio"), 24, Main.TEXT, true);
        title.setPadding(px(14), 0, 0, 0);
        top.addView(title);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER);
        col.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));
        stockStation = tv(I18n.t("Radio de fábrica"), 40, Main.TEXT, true);
        stockStation.setGravity(Gravity.CENTER);
        mid.addView(stockStation);
        stockState = tv("", 18, Main.MUTED, false);
        stockState.setGravity(Gravity.CENTER);
        stockState.setPadding(0, px(8), 0, 0);
        mid.addView(stockState);

        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER);
        tr.setPadding(0, px(10), 0, px(10));
        col.addView(tr);
        addT(tr, iconBtn("skip_previous", 66, Main.BTN, new View.OnClickListener() { public void onClick(View v) { withCtl(true, 0); } }), 66);
        ImageView pp = iconBtn("pause", 76, Main.RED, new View.OnClickListener() { public void onClick(View v) { withCtl(false, 1); } });
        addT(tr, pp, 76);
        addT(tr, iconBtn("skip_next", 66, Main.BTN, new View.OnClickListener() { public void onClick(View v) { withCtl(true, 2); } }), 66);

        TextView open = tv(I18n.t("Abrir la radio de fábrica"), 18, Main.TEXT, true);
        open.setGravity(Gravity.CENTER);
        open.setBackground(round(Main.BTN, 22));
        open.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { StockRadio.openApp(RadioActivity.this); sh.postDelayed(stockTick, 1500); } });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, px(54));
        olp.topMargin = px(6);
        col.addView(open, olp);

        TextView note = tv(I18n.t("Esta pantalla no permite sintonizar desde otra app. NordDrive puede encender la radio, pasar de emisora y mostrar la actual; la sintonía fina y las memorias se hacen en la app de fábrica.") + "  (" + (pkg != null ? pkg : "stock") + ")", 13, Main.MUTED, false);
        note.setPadding(px(2), px(10), px(2), 0);
        col.addView(note);
        refreshStock();
    }

    /** which: 0 prev, 1 play/pause, 2 next. open the app first if there's no session yet. */
    private void withCtl(boolean seek, int which) {
        android.media.session.MediaController m = stockCtl != null ? stockCtl : StockRadio.controller(this);
        if (m == null) { StockRadio.openApp(this); sh.postDelayed(stockTick, 1500); return; }
        stockCtl = m;
        if (which == 0) StockRadio.prev(m);
        else if (which == 2) StockRadio.next(m);
        else if (StockRadio.playing(m)) StockRadio.pause(m); else StockRadio.play(m);
        sh.postDelayed(stockTick, 400);
    }

    private void refreshStock() {
        if (stockStation == null) return;
        stockCtl = StockRadio.controller(this);
        if (stockCtl == null) {
            stockStation.setText(I18n.t("Radio de fábrica"));
            stockState.setText(I18n.t("Toca «Abrir la radio de fábrica» para empezar"));
            return;
        }
        String st = StockRadio.station(stockCtl);
        stockStation.setText(st.length() > 0 ? st : I18n.t("Radio de fábrica"));
        stockState.setText(I18n.t(StockRadio.playing(stockCtl) ? "Sonando" : "En pausa"));
    }

    private void showDiag() {
        final String txt = r.diag();
        TextView t = tv(txt, 13, Main.TEXT, false);
        t.setSingleLine(false);
        t.setEllipsize(null);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(px(16), px(12), px(16), px(12));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(t);
        final boolean wh = r.wheel();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.t("Diagnóstico de la radio")).setView(sv)
            .setPositiveButton(I18n.t("Guardar en Descargas"), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                try {
                    java.io.File f = new java.io.File(Hub.get(RadioActivity.this).exportDir(), "radio-log.txt");
                    Hub.write(f, txt);
                    android.widget.Toast.makeText(RadioActivity.this, f.getAbsolutePath(), android.widget.Toast.LENGTH_LONG).show();
                } catch (Throwable e) { android.widget.Toast.makeText(RadioActivity.this, String.valueOf(e), android.widget.Toast.LENGTH_LONG).show(); }
            }})
            .setNeutralButton(I18n.t(wh ? "Volante: favoritas" : "Volante: de fábrica"), new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                r.setWheel(!wh);
                android.widget.Toast.makeText(RadioActivity.this, I18n.t(!wh ? "Volante: favoritas" : "Volante: de fábrica"), android.widget.Toast.LENGTH_SHORT).show();
            }})
            .setNegativeButton("OK", null).show();
    }

    /** Tuning scale: drag left/right, the station under the red needle is tuned when you let go. */
    private final class Dial extends View {
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG), needle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float downX, dragKhz = -1, startKhz;
        Dial(Context c) {
            super(c);
            tick.setColor(Main.MUTED);
            txt.setColor(Main.TEXT);
            txt.setTextAlign(Paint.Align.CENTER);
            needle.setColor(Main.RED);
        }

        /** Pixels per kHz: FM shows ~6 MHz across, AM ~300 kHz. */
        private float ppk() { return getWidth() / (r.fm ? 6000f : 300f); }

        private int cur() { int k = r.khz > 0 ? r.khz : (r.fm ? 98000 : 900); return dragKhz >= 0 ? Math.round(dragKhz) : k; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), mid = w / 2f, ppk = ppk();
            int k0 = cur();
            int major = r.fm ? 1000 : 100, minor = r.fm ? 100 : 10;
            int lo = k0 - (int) (mid / ppk) - major, hi = k0 + (int) (mid / ppk) + major;
            int min = r.bandMin(), max = r.bandMax();
            txt.setTextSize(15 * u);
            for (int k = (lo / minor) * minor; k <= hi; k += minor) {
                if (k < min || k > max) continue;
                float x = mid + (k - k0) * ppk;
                boolean big = k % major == 0, half = k % (major / 2) == 0;
                tick.setStrokeWidth((big ? 3 : 1.5f) * u);
                tick.setAlpha(big ? 255 : 140);
                float th = big ? h * 0.42f : half ? h * 0.28f : h * 0.18f;
                c.drawLine(x, h - th, x, h, tick);
                if (big) c.drawText(r.fm ? String.valueOf(k / 1000) : String.valueOf(k), x, h - th - 8 * u, txt);
            }
            needle.setStrokeWidth(4 * u);
            c.drawLine(mid, 0, mid, h, needle);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); startKhz = cur(); dragKhz = startKhz;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    dragKhz = Math.max(r.bandMin(), Math.min(r.bandMax(), startKhz - (e.getX() - downX) / ppk()));
                    int step = r.bandStep();
                    int snapped = Math.round(dragKhz / step) * step;
                    freqTv.setText(FytRadio.fmt(snapped));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragKhz >= 0) {
                        int st = r.bandStep();
                        int target = Math.round(dragKhz / st) * st;
                        dragKhz = -1;
                        if (Math.abs(target - startKhz) >= st) r.tune(target);
                        else if (e.getAction() == MotionEvent.ACTION_UP && Math.abs(e.getX() - downX) < 10 * u)
                            r.step(e.getX() > getWidth() / 2f);   // a tap: one step to that side
                        invalidate();
                    }
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }
}
