package com.stradaos.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NordDrive: album art for Yle Areena podcasts played from the iPhone over Bluetooth.
 *
 * Yle's podcasts are mostly not on Apple Podcasts and Yle's public API no longer lists programmes, but every Areena
 * podcast has a public RSS feed (feeds.yle.fi/areena/v1/series/<id>.rss) made for podcast apps. The user adds the
 * shows they listen to once (Areena link or id); the feed gives the show name, its cover and the episode titles, so
 * an episode is recognised whether the phone sends the show name or only the episode title.
 */
final class AreenaShows {
    private static final String PREF = "areena_shows";
    private static final long REFRESH_MS = 6L * 3600 * 1000;   // new episodes appear in the feed
    private static final Pattern ID = Pattern.compile("1-\\d{4,}");

    static final class Show {
        String id, title, image;
        final List<String> episodes = new ArrayList<String>();   // normalised episode titles
    }

    private AreenaShows() { }

    static List<String> ids(Context c) {
        List<String> out = new ArrayList<String>();
        String s = c.getSharedPreferences("launcher", 0).getString(PREF, "");
        for (String p : s.split(",")) if (p.trim().length() > 0) out.add(p.trim());
        return out;
    }

    private static void save(Context c, List<String> ids) {
        StringBuilder b = new StringBuilder();
        for (String i : ids) { if (b.length() > 0) b.append(','); b.append(i); }
        c.getSharedPreferences("launcher", 0).edit().putString(PREF, b.toString()).apply();
    }

    static void remove(Context c, String id) {
        List<String> l = ids(c);
        l.remove(id);
        save(c, l);
        File d = dir(c);
        new File(d, "areena-" + id + ".xml").delete();
        new File(d, "areena-" + id + ".jpg").delete();
    }

    /** Areena link or id → series id, or null. */
    static String idFrom(String input) {
        if (input == null) return null;
        Matcher m = ID.matcher(input);
        return m.find() ? m.group() : null;
    }

    /** Adds a show (network: call off the UI thread). Returns its name; throws with a readable message. */
    static String add(Context c, String input) throws Exception {
        String id = idFrom(input);
        if (id == null) throw new Exception(I18n.t("No es un enlace de Yle Areena"));
        Show s;
        try { s = load(c, id, true, true); }
        catch (Exception e) { s = null; }
        if (s == null || s.title == null)
            throw new Exception(I18n.t("No se encontró el podcast. Usa el enlace de la página del programa, no de un episodio."));
        List<String> l = ids(c);
        if (!l.contains(id)) { l.add(id); save(c, l); }
        image(c, s);
        return s.title;
    }

    /** Names of the saved shows (from the cached feeds; no network). */
    static String name(Context c, String id) {
        try {
            Show s = load(c, id, false, false);
            if (s != null && s.title != null) return s.title;
        } catch (Throwable ignored) { }
        return id;
    }

    /** Cover for this track if it belongs to a saved show, else null. Network allowed (background thread). */
    static Bitmap match(Context c, String artist, String title) {
        String na = CoverFetch.norm(artist), nt = CoverFetch.norm(title);
        if (nt.length() == 0 && na.length() == 0) return null;
        for (String id : ids(c)) {
            try {
                Show s = load(c, id, true, false);
                if (s == null || s.title == null) continue;
                String ns = CoverFetch.norm(s.title);
                boolean hit = ns.length() > 0 && (ns.equals(na) || ns.equals(nt) || nt.startsWith(ns + " ") || na.startsWith(ns + " "))
                        || (nt.length() > 0 && s.episodes.contains(nt));
                if (!hit) continue;
                Bitmap b = image(c, s);
                if (b != null) { CoverFetch.lastInfo = title + ": Yle Areena · " + s.title; return b; }
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static File dir(Context c) { File d = new File(c.getCacheDir(), "covers"); d.mkdirs(); return d; }

    private static Show load(Context c, String id, boolean allowNet, boolean force) throws Exception {
        File f = new File(dir(c), "areena-" + id + ".xml");
        boolean stale = !f.exists() || System.currentTimeMillis() - f.lastModified() > REFRESH_MS;
        if (allowNet && (stale || force)) {
            try {
                Net.init(c);
                byte[] data = Net.get("https://feeds.yle.fi/areena/v1/series/" + id + ".rss", 15000);
                if (data != null && data.length > 0 && new String(data, 0, Math.min(data.length, 400), "UTF-8").contains("<rss")) {
                    FileOutputStream o = new FileOutputStream(f);
                    o.write(data);
                    o.close();
                } else if (force) return null;
            } catch (Exception e) {
                if (force || !f.exists()) throw e;   // offline: keep using the old copy
            }
        }
        if (!f.exists()) return null;
        byte[] all = new byte[(int) f.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        int n = 0;
        while (n < all.length) { int r = in.read(all, n, all.length - n); if (r < 0) break; n += r; }
        in.close();
        return parse(id, new String(all, 0, n, "UTF-8"));
    }

    private static final Pattern TITLE = Pattern.compile("<title>\\s*(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</title>", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("<itunes:image\\s+href=\"([^\"]+)\"");

    static Show parse(String id, String xml) {
        Show s = new Show();
        s.id = id;
        int items = xml.indexOf("<item>");
        String head = items > 0 ? xml.substring(0, items) : xml;
        Matcher t = TITLE.matcher(head);
        if (t.find()) s.title = unescape(t.group(1)).trim();
        Matcher im = IMAGE.matcher(head);
        if (im.find()) s.image = im.group(1);
        if (items > 0) {
            Matcher e = TITLE.matcher(xml.substring(items));
            while (e.find()) {
                String n = CoverFetch.norm(unescape(e.group(1)));
                if (n.length() > 0) s.episodes.add(n);
            }
        }
        return s;
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">");
    }

    /** Show cover, 600×600, cached. */
    private static Bitmap image(Context c, Show s) throws Exception {
        File f = new File(dir(c), "areena-" + s.id + ".jpg");
        if (f.exists()) {
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (b != null) return b;
        }
        if (s.image == null) return null;
        String url = s.image;
        int slash = url.lastIndexOf('/');
        if (url.contains("img-cdn.yle.fi") && slash > 0)   // the feed's 1400 px image with a watermark → plain 600 px
            url = "https://img.img-cdn.yle.fi/w_600,h_600,crop_fill,f_jpg" + url.substring(slash);
        byte[] img = Net.get(url, 15000);
        Bitmap b = BitmapFactory.decodeByteArray(img, 0, img.length);
        if (b == null) return null;
        FileOutputStream o = new FileOutputStream(f);
        o.write(img);
        o.close();
        return b;
    }
}
