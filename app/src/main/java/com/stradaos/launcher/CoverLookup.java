package com.stradaos.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;

/**
 * NordDrive: album art from the internet for tracks that arrive without a picture.
 *
 * Bluetooth (AVRCP) on Android 9 head units only carries title, artist and album; iPhones never get their cover
 * through. This looks the song up in the free iTunes Search API (no key needed; matches Apple Music / iPhone
 * libraries very well) and keeps every cover found on disk, so a song already seen needs no internet in the car.
 */
final class CoverLookup {
    private CoverLookup() { }

    interface Cb { void on(String key, Bitmap art); }

    private static final HashSet<String> missing = new HashSet<String>();   // no result this session: don't ask again
    private static final HashSet<String> busy = new HashSet<String>();
    static String lastStatus = "—";

    static String key(String artist, String title) {
        return norm(artist) + "|" + norm(title);
    }

    /** Async; cb runs on a background thread (art == null when nothing was found). */
    static void find(final Context c, final String artist, final String title, final Cb cb) {
        final String k = key(artist, title);
        if (title == null || norm(title).length() < 2) return;
        synchronized (CoverLookup.class) {
            if (missing.contains(k) || !busy.add(k)) return;
        }
        new Thread(new Runnable() { public void run() {
            Bitmap b = null;
            try {
                File f = file(c, k);
                if (f.exists() && f.length() > 0) {
                    b = BitmapFactory.decodeFile(f.getAbsolutePath());
                    lastStatus = "cache: " + title;
                }
                if (b == null) {
                    byte[] img = search(artist, title);
                    if (img == null && artist != null) img = search(null, title + " " + artist);
                    if (img != null) {
                        b = BitmapFactory.decodeByteArray(img, 0, img.length);
                        if (b != null) {
                            try { FileOutputStream o = new FileOutputStream(f); o.write(img); o.close(); } catch (Throwable ignored) { }
                            trim(f.getParentFile());
                        }
                    }
                    lastStatus = (b != null ? "found online: " : "not found: ") + title;
                }
            } catch (Throwable e) {
                lastStatus = "error: " + e.getClass().getSimpleName();
            }
            synchronized (CoverLookup.class) {
                busy.remove(k);
                if (b == null && !lastStatus.startsWith("error")) missing.add(k);   // network errors may be retried
            }
            try { cb.on(k, b); } catch (Throwable ignored) { }
        }}, "NordDrive-cover").start();
    }

    private static byte[] search(String artist, String title) throws Exception {
        String term = (artist != null && artist.trim().length() > 0 ? clean(artist) + " " : "") + clean(title);
        String url = "https://itunes.apple.com/search?media=music&entity=song&limit=10&term="
            + URLEncoder.encode(term.trim(), "UTF-8");
        JSONArray rs = new JSONObject(new String(Net.get(url, 8000), "UTF-8")).optJSONArray("results");
        if (rs == null || rs.length() == 0) return null;
        // best match: same title, then same artist; otherwise the first result
        String nt = norm(clean(title)), na = norm(artist);
        JSONObject best = null;
        int bestScore = -1;
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.getJSONObject(i);
            String rt = norm(clean(r.optString("trackName"))), ra = norm(r.optString("artistName"));
            int s = 0;
            if (rt.equals(nt)) s += 4; else if (rt.startsWith(nt) || nt.startsWith(rt)) s += 2;
            if (na.length() > 0 && (ra.equals(na) || ra.contains(na) || na.contains(ra))) s += 3;
            if (s > bestScore) { bestScore = s; best = r; }
        }
        if (best == null || (bestScore < 2 && na.length() > 0)) return null;   // avoid random wrong covers
        String art = best.optString("artworkUrl100", null);
        if (art == null || art.length() == 0) return null;
        art = art.replace("100x100bb", "600x600bb");
        return Net.get(art, 10000);
    }

    /** Drops "(feat. …)", "- Remastered 2011", "[Live]" etc. that often break the search. */
    static String clean(String s) {
        if (s == null) return "";
        s = s.replaceAll("(?i)\\s*[\\(\\[](feat\\.?|ft\\.?|with|remaster|live|explicit|radio edit|bonus)[^\\)\\]]*[\\)\\]]", "");
        s = s.replaceAll("(?i)\\s+-\\s+(\\d{4}\\s+)?(remaster(ed)?|live|radio edit|single version|mono|stereo).*$", "");
        return s.trim();
    }

    static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static File file(Context c, String k) throws Exception {
        File d = new File(c.getFilesDir(), "covers");
        if (!d.exists()) d.mkdirs();
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest(k.getBytes("UTF-8"))) sb.append(String.format(Locale.US, "%02x", x & 0xFF));
        return new File(d, sb + ".jpg");
    }

    /** Keeps the cover cache under ~60 MB (oldest out first). */
    private static void trim(File d) {
        try {
            File[] fs = d.listFiles();
            if (fs == null) return;
            long total = 0;
            for (File f : fs) total += f.length();
            if (total < 60L * 1024 * 1024) return;
            java.util.Arrays.sort(fs, new java.util.Comparator<File>() { public int compare(File a, File b) {
                return a.lastModified() < b.lastModified() ? -1 : a.lastModified() > b.lastModified() ? 1 : 0; } });
            for (File f : fs) { if (total < 45L * 1024 * 1024) break; total -= f.length(); f.delete(); }
        } catch (Throwable ignored) { }
    }

    static void clearCache(Context c) {
        File[] fs = new File(c.getFilesDir(), "covers").listFiles();
        if (fs != null) for (File f : fs) f.delete();
        synchronized (CoverLookup.class) { missing.clear(); }
    }
}
