package com.bainamigo.filemanager;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.webkit.MimeTypeMap;
import android.widget.ImageView;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Prefs {
    static SharedPreferences get(Context c) {
        return c.getApplicationContext().getSharedPreferences("fm", Context.MODE_PRIVATE);
    }
    static Set<String> set(Context c, String k) {
        return new HashSet<String>(get(c).getStringSet(k, new HashSet<String>()));
    }
    static void saveSet(Context c, String k, Set<String> s) {
        get(c).edit().putStringSet(k, s).apply();
    }
}

final class Theme {
    static int bg, bar, accent, text, sub, folder;
    static boolean dark;

    static void apply(Context c) {
        SharedPreferences p = Prefs.get(c);
        String t = p.getString("theme", "green");
        dark = t.equals("dark");
        switch (t) {
            case "blue": accent = 0xFF1A73E8; break;
            case "purple": accent = 0xFF7B3FE4; break;
            case "orange": accent = 0xFFE8710A; break;
            case "dark": accent = 0xFF3DDC84; break;
            default: accent = 0xFF0B9E6B;
        }
        bg = dark ? 0xFF121212 : 0xFFFBFDF8;
        text = dark ? 0xFFEAEAEA : 0xFF1B1B1B;
        sub = dark ? 0xFFA3A3A3 : 0xFF5F6368;
        bar = dark ? 0xFF22302B : mix(accent, 0xFFFFFFFF, 0.8f);
        folder = p.getBoolean("colorIcons", false) ? accent : (dark ? 0xFF8FA89A : 0xFF4E6558);
    }

    static int mix(int a, int b, float t) {
        return Color.rgb(
            (int) (Color.red(a) * (1 - t) + Color.red(b) * t),
            (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
            (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }
}

final class Fmt {
    static final String[] CATS = {"Images", "Videos", "Audio", "Documents", "Archives", "APKs", "Other"};

    static String size(long b) {
        if (b < 1000) return b + " B";
        double v = b;
        String[] u = {"kB", "MB", "GB", "TB"};
        int i = -1;
        do { v /= 1000; i++; } while (v >= 1000 && i < 3);
        return String.format(Locale.US, "%.1f %s", v, u[i]);
    }

    static String date(long t) {
        return new SimpleDateFormat("dd.MM.yyyy, hh:mm a", Locale.US).format(new Date(t));
    }

    static String ext(String n) {
        int i = n.lastIndexOf('.');
        return (i < 0 || i == n.length() - 1) ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    static String mime(String n) {
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(n));
        return m == null ? "*/*" : m;
    }

    static int cat(String n) {
        String m = mime(n), e = ext(n);
        if (m.startsWith("image/")) return 0;
        if (m.startsWith("video/")) return 1;
        if (m.startsWith("audio/")) return 2;
        if (e.equals("apk")) return 5;
        if (e.matches("zip|rar|7z|tar|gz|bz2|xz")) return 4;
        if (m.startsWith("text/") || e.matches("pdf|docx?|xlsx?|pptx?|odt|ods|epub|ics|json|xml|md|csv")) return 3;
        return 6;
    }
}

class FolderIcon extends Drawable {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    FolderIcon(int color) { p.setColor(color); }
    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float w = b.width(), h = b.height();
        float l = b.left + w * 0.06f, r = b.right - w * 0.06f;
        float t = b.top + h * 0.18f, bt = b.bottom - h * 0.18f;
        c.drawRoundRect(new RectF(l, t, l + (r - l) * 0.42f, t + h * 0.2f), w * 0.05f, w * 0.05f, p);
        c.drawRoundRect(new RectF(l, t + h * 0.08f, r, bt), w * 0.07f, w * 0.07f, p);
    }
    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

class FileIcon extends Drawable {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final String label;
    int color;
    FileIcon(String ext) {
        label = ext.isEmpty() ? "FILE" : (ext.length() > 4 ? ext.substring(0, 4) : ext).toUpperCase(Locale.ROOT);
        switch (ext) {
            case "pdf": color = 0xFFD0453B; break;
            case "zip": case "rar": case "7z": color = 0xFF3B6FB5; break;
            case "ics": color = 0xFFE8710A; break;
            case "apk": color = 0xFF3DA35D; break;
            case "txt": color = 0xFF7A8794; break;
            default: color = 0xFF6B7C93;
        }
    }
    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float w = b.width(), h = b.height();
        float l = b.left + w * 0.2f, r = b.right - w * 0.2f;
        float t = b.top + h * 0.06f, bt = b.bottom - h * 0.06f;
        p.setColor(0xFFE6E8EB);
        c.drawRoundRect(new RectF(l, t, r, bt), w * 0.06f, w * 0.06f, p);
        float lt = t + (bt - t) * 0.68f;
        p.setColor(color);
        c.drawRect(l, lt, r, bt, p);
        p.setColor(0xFFB8BDC4);
        for (int i = 0; i < 3; i++) {
            float y = t + (lt - t) * (0.2f + 0.22f * i);
            c.drawRect(l + w * 0.08f, y, r - w * 0.08f, y + h * 0.03f, p);
        }
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        p.setTextSize(w * 0.17f);
        c.drawText(label, (l + r) / 2, lt + (bt - lt) * 0.72f, p);
        p.setFakeBoldText(false);
    }
    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

final class Thumbs {
    static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(100);
    static final ExecutorService ex = Executors.newFixedThreadPool(3);

    static void load(final ImageView iv, final File f, Drawable fallback) {
        iv.setImageDrawable(fallback);
        final String key = f.getAbsolutePath() + f.lastModified();
        iv.setTag(key);
        Bitmap hit = cache.get(key);
        if (hit != null) { iv.setImageBitmap(hit); return; }
        ex.execute(new Runnable() {
            @Override public void run() {
                final Bitmap bm = decode(f);
                if (bm == null) return;
                cache.put(key, bm);
                iv.post(new Runnable() {
                    @Override public void run() {
                        if (key.equals(iv.getTag())) iv.setImageBitmap(bm);
                    }
                });
            }
        });
    }

    static Bitmap decode(File f) {
        try {
            if (Fmt.cat(f.getName()) == 1) {
                if (Build.VERSION.SDK_INT >= 29) return ThumbnailUtils.createVideoThumbnail(f, new Size(192, 192), null);
                return ThumbnailUtils.createVideoThumbnail(f.getPath(), MediaStore.Images.Thumbnails.MINI_KIND);
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int s = 1;
            while (o.outWidth / s > 256) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            return BitmapFactory.decodeFile(f.getPath(), o2);
        } catch (Throwable t) {
            return null;
        }
    }
}
