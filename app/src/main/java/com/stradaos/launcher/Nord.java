package com.stradaos.launcher;

import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.util.Random;

/**
 * NordDrive themes, built on Faro's widgets (speedometer + car column, glass cards, weather, maintenance, player,
 * dock) but with their own layout, background, glass colours, map tone and accent:
 * <ul>
 *   <li><b>Revontuli</b> (northern lights): wide panoramic map on the left, weather and maintenance side by side
 *       under it, speedometer + car on the right. Night sky with green and violet aurora curtains and stars.</li>
 *   <li><b>Kaamos</b> (polar night): instrument cluster in the middle (speedometer + car), map on the left, weather
 *       and maintenance on the right, player across the bottom. Near-black with a cold blue horizon glow.</li>
 *   <li><b>Ruska</b> (autumn colours): player as a wide banner at the top; below it the car, weather + maintenance and
 *       a tall map on the right. Warm dark brown with blurred orange, red and gold leaves.</li>
 * </ul>
 * Faro's colour functions ask {@link #v()} and hand over to this class when one of these themes is in use.
 */
final class Nord {
    private Nord() { }

    static final String REV = "revontuli", KAAMOS = "kaamos", RUSKA = "ruska";
    static final String[] IDS = {REV, KAAMOS, RUSKA};

    /** Thumbnails draw a theme that isn't the one in use: they set this while drawing (UI thread only). */
    static int override = -1;

    /** 0 = Faro itself, 1 = Revontuli, 2 = Kaamos, 3 = Ruska. */
    static int v() { return override >= 0 ? override : of(Prem.style); }

    static int of(String id) { return REV.equals(id) ? 1 : KAAMOS.equals(id) ? 2 : RUSKA.equals(id) ? 3 : 0; }

    static boolean is(String id) { return of(id) > 0; }

    static String name(String id) { return REV.equals(id) ? "Revontuli" : KAAMOS.equals(id) ? "Kaamos" : "Ruska"; }

    static String desc(String id) {
        if (REV.equals(id))
            return "Cielo nocturno con auroras boreales verdes y violetas. Mapa panorámico a la izquierda, clima y mantenimiento debajo, y el velocímetro con tu carro a la derecha.";
        if (KAAMOS.equals(id))
            return "Noche polar: casi negro con un brillo azul frío en el horizonte. El velocímetro y el carro van al centro como un tablero; el mapa a la izquierda y el clima a la derecha.";
        return "Colores de otoño: hojas naranjas, rojas y doradas difuminadas sobre un fondo cálido. El reproductor arriba a lo ancho; debajo el carro, el clima y un mapa alto a la derecha.";
    }

    // ───────────────────────── colours ─────────────────────────

    static int base(int v, boolean l) {
        if (v == 1) return l ? 0xFFE6F0F1 : 0xFF050A14;
        if (v == 2) return l ? 0xFFF0F2F5 : 0xFF040507;
        return l ? 0xFFF5EDE4 : 0xFF130B07;
    }
    static int glass(int v, boolean l) {
        if (v == 1) return l ? 0xC8F6FBFB : 0x9A0B1626;
        if (v == 2) return l ? 0xD6FFFFFF : 0xB30E1014;
        return l ? 0xC8FFF9F2 : 0xA0231410;
    }
    static int glassEdge(int v, boolean l) {
        if (v == 1) return l ? 0xE6FFFFFF : 0x2E5CF2C0;
        if (v == 2) return l ? 0xF2FFFFFF : 0x248EC5FF;
        return l ? 0xE6FFFFFF : 0x30FF9A55;
    }
    static int pill(int v, boolean l) {
        if (v == 1) return l ? 0xDDF6FBFB : 0xE6081221;
        if (v == 2) return l ? 0xE6FFFFFF : 0xF00A0B0E;
        return l ? 0xDDFFF9F2 : 0xE61E110C;
    }
    static int pillEdge(int v, boolean l) { return glassEdge(v, l); }
    static int pillIcon(int v, boolean l) {
        if (v == 1) return l ? 0xFF10302A : 0xFFE3FFF4;
        if (v == 2) return l ? 0xFF1A2230 : 0xFFE6F0FF;
        return l ? 0xFF3A2015 : 0xFFFFEEDF;
    }
    static int soft(int v, boolean l) { return l ? 0x0F000000 : 0x14FFFFFF; }
    static int tile(int v, boolean l) {
        if (v == 1) return l ? 0xFFFFFFFF : 0xFF10213A;
        if (v == 2) return l ? 0xFFFFFFFF : 0xFF14171D;
        return l ? 0xFFFFFFFF : 0xFF2E1B13;
    }
    static int track(int v, boolean l) {
        if (v == 1) return l ? 0xFFCFE2DF : 0xFF1A2E3E;
        if (v == 2) return l ? 0xFFD6DCE4 : 0xFF22262E;
        return l ? 0xFFE8D6C6 : 0xFF3A2519;
    }
    /** Speedometer arc: deep → main → light. */
    static int accentDeep(int v) { return v == 1 ? 0xFF1FA67A : v == 2 ? 0xFF4A7FB8 : 0xFFB8441E; }
    static int accent(int v) { return v == 1 ? 0xFF3DF2B0 : v == 2 ? 0xFF8EC5FF : 0xFFFF7A3D; }
    static int accentLight(int v) { return v == 1 ? 0xFFB8FFE6 : v == 2 ? 0xFFDCEEFF : 0xFFFFD0A8; }
    /** Headlight beam colour on the car (Faro's warm white). */
    static int beam(int v) { return v == 1 ? 0xFFDFFFF3 : v == 2 ? 0xFFE6F2FF : 0xFFFFE7CC; }

    /** Map tint per theme (on top of Faro's level-based saturation/contrast). */
    static float[] mapTint(int v, boolean l) {
        if (v == 1) return l ? new float[]{0.96f, 1.01f, 1.01f} : new float[]{0.82f, 1.02f, 1.06f};
        if (v == 2) return l ? new float[]{0.97f, 0.99f, 1.03f} : new float[]{0.88f, 0.94f, 1.10f};
        return l ? new float[]{1.03f, 0.99f, 0.94f} : new float[]{1.12f, 0.96f, 0.82f};
    }
    static float mapSat(int v) { return v == 2 ? 0.55f : 1f; }   // Kaamos: almost monochrome

    // ───────────────────────── backgrounds ─────────────────────────

    static void paint(int v, Canvas c, float w, float h, boolean light) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        if (v == 1) revontuli(c, p, w, h, light);
        else if (v == 2) kaamos(c, p, w, h, light);
        else ruska(c, p, w, h, light);
        p.setShader(null);
    }

    private static void revontuli(Canvas c, Paint p, float w, float h, boolean light) {
        p.setShader(new LinearGradient(0, 0, 0, h,
            light ? new int[]{0xFFD9ECEF, 0xFFE6F1F1, 0xFFF1F4F2} : new int[]{0xFF02050C, 0xFF061226, 0xFF0A2230},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        // stars (dark only)
        if (!light) {
            Random r = new Random(7);
            p.setShader(null);
            float m = Math.min(w, h);
            for (int i = 0; i < 160; i++) {
                float x = r.nextFloat() * w, y = r.nextFloat() * h * 0.75f;
                p.setColor(Aurora.a(0xFFFFFFFF, 0.25f + r.nextFloat() * 0.55f));
                c.drawCircle(x, y, m * (0.0012f + r.nextFloat() * 0.0022f), p);
            }
        }
        // curtains: a wavy lower edge, light rising from it and fading upwards
        curtain(c, p, w, h, 0.62f, 0.34f, 0.07f, 1.6f, 0.0f, light ? 0xFF6FD9B5 : 0xFF2CF2A0, light ? 0.45f : 0.55f);
        curtain(c, p, w, h, 0.48f, 0.28f, 0.05f, 2.3f, 1.3f, light ? 0xFFB9A6F0 : 0xFF8B5CFF, light ? 0.30f : 0.38f);
        curtain(c, p, w, h, 0.72f, 0.22f, 0.04f, 3.1f, 2.4f, light ? 0xFF8FE6D0 : 0xFF46FFD0, light ? 0.25f : 0.30f);
        // horizon: dark tree line feel (soft) at the very bottom
        p.setShader(new LinearGradient(0, h * 0.82f, 0, h, new int[]{0, Aurora.a(light ? 0xFFDDE8E6 : 0xFF020509, light ? 0.6f : 0.85f)},
            null, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.82f, w, h, p);
    }

    private static void curtain(Canvas c, Paint p, float w, float h, float baseY, float height, float amp, float freq,
                                float phase, int color, float alpha) {
        int n = 48;
        float rise = h * height;
        // vertical streaks give the curtain its texture
        for (int i = 0; i < n; i++) {
            float x0 = w * i / n, x1 = w * (i + 1) / n, xm = (x0 + x1) / 2;
            float y = h * (baseY + amp * (float) Math.sin(freq * Math.PI * xm / w + phase))
                + h * 0.02f * (float) Math.sin(11 * xm / w + phase * 3);
            float k = 0.55f + 0.45f * (float) Math.abs(Math.sin(7.3 * xm / w + phase * 2));
            float top = y - rise * (0.6f + 0.5f * k);
            p.setShader(new LinearGradient(0, y, 0, top, new int[]{Aurora.a(color, alpha * k), Aurora.a(color, alpha * k * 0.35f), 0},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(x0, top, x1 + 1, y + h * 0.012f, p);
        }
        p.setShader(null);
    }

    private static void kaamos(Canvas c, Paint p, float w, float h, boolean light) {
        p.setShader(new LinearGradient(0, 0, 0, h,
            light ? new int[]{0xFFF7F8FA, 0xFFEEF1F5, 0xFFDDE4EE} : new int[]{0xFF020203, 0xFF05070A, 0xFF0A1220},
            new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        // cold horizon glow, wide ellipse at the bottom centre
        c.save();
        c.scale(1f, 0.35f, w / 2, h);
        p.setShader(new RadialGradient(w / 2, h, w * 0.62f,
            new int[]{Aurora.a(light ? 0xFF9DB8DA : 0xFF3F7FD0, light ? 0.45f : 0.42f), Aurora.a(light ? 0xFFB9CCE6 : 0xFF2A5490, 0.12f), 0},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 2, p);
        c.restore();
        // faint centre light behind the cluster
        p.setShader(new RadialGradient(w / 2, h * 0.38f, Math.min(w, h) * 0.55f,
            new int[]{Aurora.a(light ? 0xFFFFFFFF : 0xFF8EC5FF, light ? 0.7f : 0.06f), 0}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        // a thin, crisp horizon line
        p.setShader(new LinearGradient(0, 0, w, 0, new int[]{0, Aurora.a(light ? 0xFF7D97BC : 0xFF8EC5FF, light ? 0.35f : 0.22f), 0},
            null, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.86f, w, h * 0.86f + Math.max(1f, h * 0.002f), p);
    }

    private static void ruska(Canvas c, Paint p, float w, float h, boolean light) {
        p.setShader(new LinearGradient(0, 0, w, h,
            light ? new int[]{0xFFFBF5EE, 0xFFF5ECE2, 0xFFEEDFD0} : new int[]{0xFF1A0E09, 0xFF120A07, 0xFF0B0605},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        // blurred leaves (bokeh): big soft discs in autumn colours, mostly near the edges
        int[] cols = {0xFFFF7A3D, 0xFFE8432A, 0xFFF2B33D, 0xFFC2361B, 0xFFFF9F4A, 0xFFB5651D};
        Random r = new Random(11);
        float m = Math.min(w, h);
        for (int i = 0; i < 22; i++) {
            boolean edge = r.nextFloat() < 0.75f;
            float x = edge ? (r.nextBoolean() ? r.nextFloat() * w * 0.25f : w - r.nextFloat() * w * 0.25f) : r.nextFloat() * w;
            float y = r.nextFloat() * h;
            float rad = m * (0.06f + r.nextFloat() * 0.22f);
            int col = cols[r.nextInt(cols.length)];
            float a = (light ? 0.16f : 0.20f) * (0.5f + r.nextFloat() * 0.5f);
            p.setShader(new RadialGradient(x, y, rad, new int[]{Aurora.a(col, a), Aurora.a(col, a * 0.45f), 0},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, rad, p);
        }
        // a few small sharp leaves
        Path leaf = new Path();
        for (int i = 0; i < 9; i++) {
            float x = r.nextFloat() * w, y = r.nextFloat() * h, s = m * (0.012f + r.nextFloat() * 0.014f);
            float ang = r.nextFloat() * 360;
            leaf.reset();
            leaf.moveTo(0, -s * 1.6f);
            leaf.quadTo(s * 1.1f, -s * 0.2f, 0, s * 1.6f);
            leaf.quadTo(-s * 1.1f, -s * 0.2f, 0, -s * 1.6f);
            c.save();
            c.translate(x, y);
            c.rotate(ang);
            p.setShader(null);
            p.setColor(Aurora.a(cols[r.nextInt(cols.length)], light ? 0.35f : 0.30f));
            c.drawPath(leaf, p);
            c.restore();
        }
        // darken the middle a little so cards stay readable
        p.setShader(new RadialGradient(w * 0.55f, h * 0.55f, Math.max(w, h) * 0.55f,
            new int[]{Aurora.a(base(3, light), light ? 0.35f : 0.55f), 0}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
    }

    static ColorMatrix tintMatrix(int v, boolean l) {
        float[] t = mapTint(v, l);
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(mapSat(v));
        ColorMatrix s = new ColorMatrix();
        s.setScale(t[0], t[1], t[2], 1f);
        m.postConcat(s);
        return m;
    }
}
