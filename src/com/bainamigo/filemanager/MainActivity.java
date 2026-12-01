package com.bainamigo.filemanager;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {
    static class E { File f; boolean dir; long size, mod; int count; }

    static final Set<String> TEXT = new HashSet<String>(Arrays.asList("txt", "md", "json", "xml", "csv", "log",
        "java", "html", "htm", "js", "css", "ini", "conf", "properties", "yml", "yaml", "sh", "py", "c", "h",
        "cpp", "kt", "sql", "ics"));
    static final int[] PAL = {0xFF4285F4, 0xFFEA4335, 0xFFFBBC05, 0xFF34A853, 0xFF8E24AA, 0xFF00ACC1, 0xFF757575};
    static final List<File> clip = new ArrayList<File>();
    static boolean clipMove, appUnlocked, hiddenUnlocked, keep;

    final ExecutorService ex = Executors.newCachedThreadPool();
    SharedPreferences sp;
    File cwd, pendingOpen;
    final List<File> volumes = new ArrayList<File>();
    List<E> all = new ArrayList<E>(), shown = new ArrayList<E>();
    final Set<String> sel = new LinkedHashSet<String>();
    boolean selMode, deep, showHidden, grid, prompting;
    int tab;
    String query = "";

    LinearLayout searchBar, selBar, crumbs, pasteBar, storageCol;
    HorizontalScrollView hs;
    EditText searchEt;
    TextView selCount, pasteTv, emptyTv;
    ListView list;
    GridView gridV;
    ScrollView storageView;
    ImageView fab, starB;
    final ImageView[] navI = new ImageView[3];
    final TextView[] navT = new TextView[3];
    Adp listAdp, gridAdp;
    AlertDialog accessDlg;

    // ------------------------------------------------------------ lifecycle
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = Prefs.get(this);
        Theme.apply(this);
        grid = sp.getBoolean("grid", true);
        findVolumes();
        String home = sp.getString("home", null);
        cwd = (home != null && new File(home).isDirectory()) ? new File(home) : Environment.getExternalStorageDirectory();
        buildUi();
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); resume(); }

    void handleIntent(Intent i) {
        String p = i == null ? null : i.getStringExtra("path");
        if (p == null) return;
        File f = new File(p);
        if (f.isDirectory()) cwd = f;
        else if (f.exists() && f.getParentFile() != null) { cwd = f.getParentFile(); pendingOpen = f; }
    }

    @Override protected void onStart() {
        super.onStart();
        keep = false;
        if (sp.getBoolean("lockApp", false) && Lock.has(this) && !appUnlocked) {
            if (prompting) return;
            prompting = true;
            Lock.prompt(this, "Unlock File Manager", false, new Runnable() {
                @Override public void run() { prompting = false; appUnlocked = true; resume(); }
            }, new Runnable() {
                @Override public void run() { prompting = false; finish(); }
            });
        }
    }

    @Override protected void onResume() { super.onResume(); resume(); }

    @Override protected void onStop() {
        super.onStop();
        if (!keep && !isChangingConfigurations()) { appUnlocked = false; hiddenUnlocked = false; }
    }

    boolean unlockedOk() { return !(sp.getBoolean("lockApp", false) && Lock.has(this)) || appUnlocked; }

    void resume() {
        if (!unlockedOk()) return;
        if (!hasAccess()) { askAccess(); return; }
        if (accessDlg != null) { accessDlg.dismiss(); accessDlg = null; }
        load();
    }

    boolean hasAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    void askAccess() {
        if (accessDlg != null && accessDlg.isShowing()) return;
        accessDlg = new AlertDialog.Builder(this).setTitle("Allow file access")
            .setMessage("File Manager works fully offline. It needs access to all files on this device so it can browse and manage them.")
            .setCancelable(false)
            .setPositiveButton("Grant", (d, w) -> {
                if (Build.VERSION.SDK_INT >= 30) {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                    }
                } else {
                    requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
                }
            })
            .setNegativeButton("Exit", (d, w) -> finish()).show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (hasAccess()) resume(); else finish();
    }

    void startAct(Intent i) { keep = true; startActivity(i); }

    // ------------------------------------------------------------ UI build
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    TextView tv(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        return t;
    }

    ImageView icon(int res, int color) {
        ImageView v = new ImageView(this);
        v.setImageResource(res); v.setColorFilter(color);
        v.setPadding(dp(11), dp(11), dp(11), dp(11));
        return v;
    }

    GradientDrawable shape(int color, int r, int stroke, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(r);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    void buildUi() {
        Window w = getWindow();
        w.setStatusBarColor(Theme.bg);
        w.setNavigationBarColor(Theme.bar);
        int fl = View.SYSTEM_UI_FLAG_VISIBLE;
        if (!Theme.dark) {
            fl |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) fl |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(fl);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg);
        root.setFitsSystemWindows(true);
        setContentView(root);

        FrameLayout top = new FrameLayout(this);
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // search pill
        searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(shape(Theme.bar, dp(28), 0, 0));
        searchBar.addView(icon(R.drawable.ic_search, Theme.sub), new LinearLayout.LayoutParams(dp(48), dp(48)));
        searchEt = new EditText(this);
        searchEt.setHint("Search");
        searchEt.setSingleLine();
        searchEt.setBackground(null);
        searchEt.setTextColor(Theme.text);
        searchEt.setHintTextColor(Theme.sub);
        searchEt.setTextSize(17);
        searchEt.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                if (query.isEmpty() && deep) { deep = false; load(); chrome(); }
                else applyFilter();
            }
        });
        searchEt.setOnEditorActionListener((v, a, ev) -> {
            if (a == EditorInfo.IME_ACTION_SEARCH) { deepSearch(query); hideKb(); return true; }
            return false;
        });
        searchBar.addView(searchEt, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView sortB = icon(R.drawable.ic_sort, Theme.text);
        starB = icon(R.drawable.ic_star_border, Theme.text);
        ImageView moreB = icon(R.drawable.ic_more, Theme.text);
        for (View v : new View[]{sortB, starB, moreB})
            searchBar.addView(v, new LinearLayout.LayoutParams(dp(42), dp(48)));
        sortB.setOnClickListener(v -> sortDialog());
        starB.setOnClickListener(v -> favDialog());
        moreB.setOnClickListener(v -> menu(v));
        FrameLayout.LayoutParams lp1 = new FrameLayout.LayoutParams(-1, dp(56));
        lp1.setMargins(dp(12), dp(8), dp(12), dp(4));
        top.addView(searchBar, lp1);

        // selection bar
        selBar = new LinearLayout(this);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selBar.setBackground(shape(Theme.bar, dp(28), 0, 0));
        selBar.setVisibility(View.GONE);
        ImageView cl = icon(R.drawable.ic_close, Theme.text);
        cl.setOnClickListener(v -> exitSel());
        selBar.addView(cl, new LinearLayout.LayoutParams(dp(48), dp(48)));
        selCount = tv("0", 17, Theme.text);
        selBar.addView(selCount, new LinearLayout.LayoutParams(0, -2, 1f));
        for (final String a : new String[]{"Copy", "Cut", "Delete", "More"}) {
            TextView t = tv(a, 14, Theme.accent);
            t.setPadding(dp(9), dp(14), dp(9), dp(14));
            t.setOnClickListener(v -> selAction(a));
            selBar.addView(t);
        }
        FrameLayout.LayoutParams lp2 = new FrameLayout.LayoutParams(-1, dp(56));
        lp2.setMargins(dp(12), dp(8), dp(12), dp(4));
        top.addView(selBar, lp2);

        // breadcrumb row
        hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        crumbs = new LinearLayout(this);
        crumbs.setGravity(Gravity.CENTER_VERTICAL);
        crumbs.setPadding(dp(12), dp(4), dp(12), dp(4));
        hs.addView(crumbs);
        root.addView(hs, new LinearLayout.LayoutParams(-1, -2));

        // paste bar
        pasteBar = new LinearLayout(this);
        pasteBar.setGravity(Gravity.CENTER_VERTICAL);
        pasteBar.setBackgroundColor(Theme.bar);
        pasteBar.setPadding(dp(16), dp(6), dp(8), dp(6));
        pasteBar.setVisibility(View.GONE);
        pasteTv = tv("", 14, Theme.text);
        pasteBar.addView(pasteTv, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView pb = tv("PASTE", 14, Theme.accent), pc = tv("CANCEL", 14, Theme.sub);
        pb.setPadding(dp(12), dp(10), dp(12), dp(10));
        pc.setPadding(dp(12), dp(10), dp(12), dp(10));
        pb.setOnClickListener(v -> paste());
        pc.setOnClickListener(v -> { clip.clear(); chrome(); });
        pasteBar.addView(pb);
        pasteBar.addView(pc);
        root.addView(pasteBar, new LinearLayout.LayoutParams(-1, -2));

        // content
        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        list = new ListView(this);
        list.setDivider(null);
        listAdp = new Adp(false);
        list.setAdapter(listAdp);
        gridV = new GridView(this);
        gridV.setNumColumns(4);
        gridV.setVerticalSpacing(dp(10));
        gridV.setPadding(dp(8), dp(8), dp(8), dp(80));
        gridV.setClipToPadding(false);
        gridAdp = new Adp(true);
        gridV.setAdapter(gridAdp);
        AdapterView.OnItemClickListener ocl = (p, v, i, id) -> {
            E e = shown.get(i);
            if (selMode) toggle(e.f); else open(e.f);
        };
        AdapterView.OnItemLongClickListener olc = (p, v, i, id) -> { toggle(shown.get(i).f); return true; };
        list.setOnItemClickListener(ocl); gridV.setOnItemClickListener(ocl);
        list.setOnItemLongClickListener(olc); gridV.setOnItemLongClickListener(olc);
        storageView = new ScrollView(this);
        storageCol = new LinearLayout(this);
        storageCol.setOrientation(LinearLayout.VERTICAL);
        storageCol.setPadding(dp(16), dp(12), dp(16), dp(24));
        storageView.addView(storageCol);
        emptyTv = tv("Nothing here", 16, Theme.sub);
        emptyTv.setGravity(Gravity.CENTER);
        content.addView(list, new FrameLayout.LayoutParams(-1, -1));
        content.addView(gridV, new FrameLayout.LayoutParams(-1, -1));
        content.addView(storageView, new FrameLayout.LayoutParams(-1, -1));
        content.addView(emptyTv, new FrameLayout.LayoutParams(-1, -1));

        fab = new ImageView(this);
        fab.setImageResource(R.drawable.ic_add);
        fab.setColorFilter(0xFFFFFFFF);
        fab.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(Theme.accent);
        fab.setBackground(oval);
        fab.setElevation(dp(6));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END | Gravity.BOTTOM);
        fp.setMargins(0, 0, dp(20), dp(20));
        content.addView(fab, fp);
        fab.setOnClickListener(v -> newDialog());

        // bottom navigation
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(Theme.bar);
        int[] ic = {R.drawable.ic_folder, R.drawable.ic_history, R.drawable.ic_storage};
        String[] lb = {"Files", "Recents", "Storage"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout it = new LinearLayout(this);
            it.setOrientation(LinearLayout.VERTICAL);
            it.setGravity(Gravity.CENTER);
            it.setPadding(0, dp(10), 0, dp(10));
            navI[i] = new ImageView(this);
            navI[i].setImageResource(ic[i]);
            it.addView(navI[i], new LinearLayout.LayoutParams(dp(24), dp(24)));
            navT[i] = tv(lb[i], 11, Theme.text);
            it.addView(navT[i]);
            it.setOnClickListener(v -> setTab(idx));
            nav.addView(it, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        root.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        chrome();
    }

    void hideKb() {
        InputMethodManager m = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (m != null) m.hideSoftInputFromWindow(searchEt.getWindowToken(), 0);
    }

    void chrome() {
        searchBar.setVisibility(selMode ? View.GONE : View.VISIBLE);
        selBar.setVisibility(selMode ? View.VISIBLE : View.GONE);
        hs.setVisibility(tab == 0 && !deep ? View.VISIBLE : View.GONE);
        pasteBar.setVisibility(tab == 0 && !clip.isEmpty() && !selMode ? View.VISIBLE : View.GONE);
        pasteTv.setText((clipMove ? "Move " : "Copy ") + clip.size() + " item(s) here?");
        fab.setVisibility(tab == 0 && !selMode ? View.VISIBLE : View.GONE);
        boolean files = tab != 2;
        list.setVisibility(files && !grid ? View.VISIBLE : View.GONE);
        gridV.setVisibility(files && grid ? View.VISIBLE : View.GONE);
        storageView.setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        emptyTv.setVisibility(files && shown.isEmpty() ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 3; i++) {
            navI[i].setColorFilter(i == tab ? Theme.accent : Theme.sub);
            navT[i].setTextColor(i == tab ? Theme.accent : Theme.sub);
        }
        starB.setImageResource(favs().contains(cwd.getAbsolutePath()) ? R.drawable.ic_star : R.drawable.ic_star_border);
    }

    // ------------------------------------------------------------ adapters
    class Cell extends LinearLayout {
        final boolean g;
        final ImageView iv;
        final TextView name, subT, dateT;

        Cell(boolean g) {
            super(MainActivity.this);
            this.g = g;
            iv = new ImageView(MainActivity.this);
            name = tv("", g ? 12 : 17, Theme.text);
            name.setMaxLines(g ? 2 : 1);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            subT = tv("", 14, Theme.sub);
            dateT = tv("", 12, Theme.sub);
            if (g) {
                setOrientation(VERTICAL);
                setGravity(Gravity.CENTER_HORIZONTAL);
                setPadding(dp(2), dp(4), dp(2), dp(4));
                addView(iv, new LayoutParams(dp(56), dp(56)));
                name.setGravity(Gravity.CENTER);
                addView(name, new LayoutParams(-1, -2));
            } else {
                setOrientation(HORIZONTAL);
                setGravity(Gravity.CENTER_VERTICAL);
                setPadding(dp(16), dp(8), dp(16), dp(8));
                addView(iv, new LayoutParams(dp(44), dp(44)));
                LinearLayout t = new LinearLayout(MainActivity.this);
                t.setOrientation(VERTICAL);
                name.setSingleLine();
                t.addView(name);
                t.addView(subT);
                LayoutParams lp = new LayoutParams(0, -2, 1f);
                lp.leftMargin = dp(16);
                addView(t, lp);
                addView(dateT);
            }
        }

        void bind(E e, boolean s) {
            String n = e.f.getName();
            name.setText(n);
            Drawable d = e.dir ? new FolderIcon(Theme.folder) : new FileIcon(Fmt.ext(n));
            int c = Fmt.cat(n);
            if (!e.dir && (c == 0 || c == 1)) {
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Thumbs.load(iv, e.f, d);
            } else {
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setTag(null);
                iv.setImageDrawable(d);
            }
            if (!g) {
                String st = e.dir ? (e.count == 1 ? "1 item" : e.count + " items") : Fmt.size(e.size);
                if ((tab == 1 || deep) && e.f.getParentFile() != null) st += "  \u00B7  " + e.f.getParentFile().getName();
                subT.setText(st);
                dateT.setText(e.dir ? "" : Fmt.date(e.mod));
            }
            setBackgroundColor(s ? ((Theme.accent & 0xFFFFFF) | 0x33000000) : 0);
        }
    }

    class Adp extends BaseAdapter {
        final boolean g;
        Adp(boolean g) { this.g = g; }
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View cv, ViewGroup p) {
            E e = shown.get(i);
            Cell c = cv instanceof Cell ? (Cell) cv : new Cell(g);
            c.bind(e, sel.contains(e.f.getAbsolutePath()));
            return c;
        }
    }

    void notifyAll_() { listAdp.notifyDataSetChanged(); gridAdp.notifyDataSetChanged(); }

    // ------------------------------------------------------------ loading
    void findVolumes() {
        volumes.clear();
        File in = Environment.getExternalStorageDirectory();
        volumes.add(in);
        File[] dirs = getExternalFilesDirs(null);
        for (File d : dirs) {
            if (d == null) continue;
            String p = d.getAbsolutePath();
            int i = p.indexOf("/Android/data");
            if (i > 0) {
                File r = new File(p.substring(0, i));
                if (!r.equals(in) && !volumes.contains(r)) volumes.add(r);
            }
        }
        volumes.add(new File("/"));
    }

    File volumeOf(File f) {
        File best = volumes.get(0);
        int len = -1;
        String p = f.getAbsolutePath();
        for (File v : volumes) {
            String vp = v.getAbsolutePath();
            boolean in = vp.equals("/") || p.equals(vp) || p.startsWith(vp + "/");
            if (in && vp.length() > len) { best = v; len = vp.length(); }
        }
        return best;
    }

    String volName(File v) {
        if (v.equals(volumes.get(0))) return "Internal";
        if (v.getPath().equals("/")) return "Root";
        return "SD " + v.getName();
    }

    E mk(File f) {
        E e = new E();
        e.f = f; e.dir = f.isDirectory(); e.mod = f.lastModified();
        if (e.dir) { String[] c = f.list(); e.count = c == null ? 0 : c.length; } else e.size = f.length();
        return e;
    }

    void sort(List<E> l) {
        final int by = sp.getInt("sortBy", 0);
        final boolean rev = sp.getBoolean("sortRev", false);
        Collections.sort(l, new Comparator<E>() {
            @Override public int compare(E a, E b) {
                if (a.dir != b.dir) return a.dir ? -1 : 1;
                int c;
                if (by == 1) c = Long.compare(a.size, b.size);
                else if (by == 2) c = Long.compare(a.mod, b.mod);
                else c = a.f.getName().compareToIgnoreCase(b.f.getName());
                return rev ? -c : c;
            }
        });
    }

    List<E> listDir(File d) {
        List<E> out = new ArrayList<E>();
        File[] fs = d.listFiles();
        if (fs == null) return out;
        Set<String> hid = Prefs.set(this, "hiddenPaths");
        boolean reveal = showHidden && hiddenUnlocked;
        for (File f : fs) {
            if (!reveal && (f.getName().startsWith(".") || hid.contains(f.getAbsolutePath()))) continue;
            out.add(mk(f));
        }
        sort(out);
        return out;
    }

    void load() {
        if (tab == 1) { loadRecents(); return; }
        if (tab == 2) { buildStorage(); chrome(); return; }
        final File d = cwd;
        ex.execute(() -> {
            final List<E> l = listDir(d);
            runOnUiThread(() -> {
                if (d != cwd || tab != 0) return;
                all = l;
                applyFilter();
                buildCrumbs();
                chrome();
                if (pendingOpen != null) { File p = pendingOpen; pendingOpen = null; open(p); }
            });
        });
    }

    void applyFilter() {
        List<E> r = new ArrayList<E>();
        String q = query.toLowerCase();
        for (E e : all) if (q.isEmpty() || e.f.getName().toLowerCase().contains(q)) r.add(e);
        shown = r;
        notifyAll_();
        chrome();
    }

    void deepSearch(String q) {
        if (q.trim().isEmpty() || tab != 0) return;
        final File base = cwd;
        final String lq = q.toLowerCase();
        toast("Searching\u2026");
        ex.execute(() -> {
            List<E> r = new ArrayList<E>();
            walk(base, lq, r, 0);
            sort(r);
            runOnUiThread(() -> { deep = true; all = r; applyFilter(); chrome(); });
        });
    }

    void walk(File d, String q, List<E> out, int depth) {
        if (out.size() >= 300 || depth > 12) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            if (f.getName().toLowerCase().contains(q)) out.add(mk(f));
            if (f.isDirectory()) walk(f, q, out, depth + 1);
        }
    }

    void loadRecents() {
        ex.execute(() -> {
            List<E> r = new ArrayList<E>();
            walkRecent(volumes.get(0), r, 0, new int[]{0});
            Collections.sort(r, (a, b) -> Long.compare(b.mod, a.mod));
            final List<E> top = new ArrayList<E>(r.subList(0, Math.min(100, r.size())));
            runOnUiThread(() -> {
                if (tab != 1) return;
                all = top;
                applyFilter();
            });
        });
    }

    void walkRecent(File d, List<E> out, int depth, int[] seen) {
        File[] fs = d.listFiles();
        if (fs == null || depth > 8) return;
        for (File f : fs) {
            if (seen[0]++ > 60000) return;
            String n = f.getName();
            if (n.startsWith(".") || (depth == 0 && n.equals("Android"))) continue;
            if (f.isDirectory()) walkRecent(f, out, depth + 1, seen);
            else { E e = new E(); e.f = f; e.mod = f.lastModified(); e.size = f.length(); out.add(e); }
        }
    }

    // ------------------------------------------------------------ navigation
    void setTab(int t) {
        tab = t;
        sel.clear(); selMode = false; deep = false;
        searchEt.setText("");
        query = "";
        all = new ArrayList<E>(); shown = new ArrayList<E>();
        notifyAll_();
        load();
        chrome();
    }

    void go(File d) {
        if (!d.isDirectory()) return;
        cwd = d; tab = 0; deep = false; query = "";
        sel.clear(); selMode = false;
        searchEt.setText("");
        load();
        chrome();
    }

    void buildCrumbs() {
        crumbs.removeAllViews();
        File vol = volumeOf(cwd);
        TextView chip = tv(volName(vol), 14, Theme.text);
        chip.setPadding(dp(12), dp(8), dp(12), dp(8));
        chip.setBackground(shape(0, dp(8), dp(1), Theme.sub));
        chip.setOnClickListener(v -> pickVolume());
        crumbs.addView(chip);
        String rel = cwd.getAbsolutePath().substring(Math.min(vol.getAbsolutePath().length(), cwd.getAbsolutePath().length()));
        File cur = vol;
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            cur = new File(cur, seg);
            final File target = cur;
            TextView t = tv("\u203A " + seg, 14, Theme.sub);
            t.setPadding(dp(8), dp(8), dp(4), dp(8));
            t.setOnClickListener(v -> go(target));
            crumbs.addView(t);
        }
        hs.post(() -> hs.fullScroll(View.FOCUS_RIGHT));
    }

    void pickVolume() {
        final String[] names = new String[volumes.size()];
        for (int i = 0; i < names.length; i++) names[i] = volName(volumes.get(i));
        new AlertDialog.Builder(this).setTitle("Storage").setItems(names, (d, i) -> go(volumes.get(i))).show();
    }

    @Override public void onBackPressed() {
        if (selMode) { exitSel(); return; }
        if (!searchEt.getText().toString().isEmpty()) { searchEt.setText(""); return; }
        if (tab != 0) { setTab(0); return; }
        File par = cwd.getParentFile();
        if (!cwd.equals(volumeOf(cwd)) && par != null) { go(par); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ opening
    void open(File f) {
        if (f.isDirectory()) { go(f); return; }
        String e = Fmt.ext(f.getName());
        if (e.equals("zip")) {
            new AlertDialog.Builder(this).setTitle(f.getName())
                .setItems(new String[]{"Extract here", "Open with\u2026"}, (d, i) -> { if (i == 0) extract(f); else view(f); }).show();
        } else if (TEXT.contains(e)) edit(f);
        else view(f);
    }

    void edit(File f) { startAct(new Intent(this, EditorActivity.class).putExtra("path", f.getAbsolutePath())); }

    void view(File f) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(ShareProvider.uriFor(f), Fmt.mime(f.getName()));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startAct(i); } catch (Exception e) { toast("No app can open this file"); }
    }

    void share(List<File> fs) {
        ArrayList<Uri> us = new ArrayList<Uri>();
        for (File f : fs) if (f.isFile()) us.add(ShareProvider.uriFor(f));
        if (us.isEmpty()) { toast("Select files to share"); return; }
        Intent i = new Intent(us.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        i.setType("*/*");
        if (us.size() == 1) i.putExtra(Intent.EXTRA_STREAM, us.get(0));
        else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        ClipData cd = ClipData.newRawUri("files", us.get(0));
        for (int k = 1; k < us.size(); k++) cd.addItem(new ClipData.Item(us.get(k)));
        i.setClipData(cd);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startAct(Intent.createChooser(i, "Share"));
    }

    // ------------------------------------------------------------ selection
    void toggle(File f) {
        String p = f.getAbsolutePath();
        if (!sel.remove(p)) sel.add(p);
        selMode = !sel.isEmpty();
        selCount.setText(sel.size() + " selected");
        notifyAll_();
        chrome();
    }

    void exitSel() { sel.clear(); selMode = false; notifyAll_(); chrome(); }

    List<File> selFiles() {
        List<File> l = new ArrayList<File>();
        for (String p : sel) l.add(new File(p));
        return l;
    }

    void selAction(String a) {
        switch (a) {
            case "Copy":
            case "Cut":
                clip.clear(); clip.addAll(selFiles()); clipMove = a.equals("Cut");
                exitSel();
                break;
            case "Delete": confirmDelete(selFiles()); break;
            default: more();
        }
    }

    void more() {
        final List<File> fs = selFiles();
        final List<String> names = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        names.add("Select all"); acts.add(() -> { for (E e : shown) sel.add(e.f.getAbsolutePath()); toggleRefresh(); });
        if (fs.size() == 1) {
            final File f = fs.get(0);
            names.add("Rename"); acts.add(() -> rename(f));
            names.add("Properties"); acts.add(() -> props(f));
            names.add("Create shortcut"); acts.add(() -> shortcut(f));
            if (f.isFile()) {
                if (Fmt.ext(f.getName()).equals("zip")) { names.add("Extract here"); acts.add(() -> extract(f)); }
                names.add("Open with\u2026"); acts.add(() -> view(f));
                names.add("Open in editor"); acts.add(() -> edit(f));
            }
        }
        names.add("Compress to ZIP"); acts.add(() -> zip(fs));
        names.add("Share"); acts.add(() -> share(fs));
        names.add("Hide / unhide"); acts.add(() -> toggleHidden(fs));
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> acts.get(i).run()).show();
    }

    void toggleRefresh() { selCount.setText(sel.size() + " selected"); notifyAll_(); chrome(); }

    // ------------------------------------------------------------ file ops
    void ask(String title, String init, final Consumer<String> ok) {
        final EditText et = new EditText(this);
        et.setText(init); et.setSingleLine(); et.setSelectAllOnFocus(true);
        FrameLayout fl = new FrameLayout(this);
        fl.setPadding(dp(20), dp(8), dp(20), 0);
        fl.addView(et);
        new AlertDialog.Builder(this).setTitle(title).setView(fl).setNegativeButton("Cancel", null)
            .setPositiveButton("OK", (d, w) -> {
                String s = et.getText().toString().trim();
                if (!s.isEmpty() && !s.contains("/")) ok.accept(s);
            }).show();
    }

    void newDialog() {
        new AlertDialog.Builder(this).setItems(new String[]{"New folder", "New file"}, (d, i) ->
            ask(i == 0 ? "New folder" : "New file", "", n -> {
                File t = new File(cwd, n);
                boolean ok;
                try { ok = i == 0 ? t.mkdir() : t.createNewFile(); } catch (IOException x) { ok = false; }
                toast(ok ? "Created" : "Could not create");
                load();
            })).show();
    }

    void rename(File f) {
        ask("Rename", f.getName(), n -> {
            File t = new File(f.getParentFile(), n);
            if (t.exists()) toast("Name already exists"); else toast(f.renameTo(t) ? "Renamed" : "Rename failed");
            exitSel(); load();
        });
    }

    void confirmDelete(final List<File> fs) {
        new AlertDialog.Builder(this).setTitle("Delete " + fs.size() + " item(s)?").setMessage("This cannot be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", (d, w) -> {
                exitSel();
                ex.execute(() -> {
                    int n = 0;
                    for (File f : fs) if (delRec(f)) n++;
                    final int k = n;
                    runOnUiThread(() -> { toast("Deleted " + k); load(); });
                });
            }).show();
    }

    static boolean delRec(File f) {
        File[] c = f.isDirectory() ? f.listFiles() : null;
        if (c != null) for (File x : c) delRec(x);
        return f.delete();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    static void copyRec(File s, File t) throws IOException {
        if (s.isDirectory()) {
            t.mkdirs();
            File[] c = s.listFiles();
            if (c != null) for (File x : c) copyRec(x, new File(t, x.getName()));
        } else {
            InputStream in = new FileInputStream(s);
            try {
                OutputStream o = new FileOutputStream(t);
                try { copy(in, o); } finally { o.close(); }
            } finally { in.close(); }
        }
    }

    static File unique(File dir, String name) {
        File t = new File(dir, name);
        if (!t.exists()) return t;
        int i = name.lastIndexOf('.');
        String b = i > 0 ? name.substring(0, i) : name, x = i > 0 ? name.substring(i) : "";
        for (int k = 1; ; k++) {
            t = new File(dir, b + " (" + k + ")" + x);
            if (!t.exists()) return t;
        }
    }

    static String strip(String n) { int i = n.lastIndexOf('.'); return i > 0 ? n.substring(0, i) : n; }

    void paste() {
        final List<File> src = new ArrayList<File>(clip);
        final boolean mv = clipMove;
        final File dst = cwd;
        clip.clear();
        chrome();
        toast(mv ? "Moving\u2026" : "Copying\u2026");
        ex.execute(() -> {
            int n = 0;
            String err = null;
            for (File f : src) {
                try {
                    File t = unique(dst, f.getName());
                    if (f.isDirectory() && (t.getCanonicalPath() + "/").startsWith(f.getCanonicalPath() + "/")) {
                        err = "can't put a folder inside itself";
                        continue;
                    }
                    if (mv && f.renameTo(t)) { n++; continue; }
                    copyRec(f, t);
                    if (mv) delRec(f);
                    n++;
                } catch (IOException e) { err = e.getMessage(); }
            }
            final String msg = (mv ? "Moved " : "Copied ") + n + (err == null ? "" : " (" + err + ")");
            runOnUiThread(() -> { toast(msg); load(); });
        });
    }

    void zip(final List<File> fs) {
        exitSel();
        final File out = unique(cwd, (fs.size() == 1 ? strip(fs.get(0).getName()) : "Archive") + ".zip");
        toast("Compressing\u2026");
        ex.execute(() -> {
            String msg;
            try {
                ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)));
                try { for (File f : fs) addZip(z, f, f.getName(), out); } finally { z.close(); }
                msg = "Created " + out.getName();
            } catch (IOException e) { msg = "Zip failed: " + e.getMessage(); }
            final String m = msg;
            runOnUiThread(() -> { toast(m); load(); });
        });
    }

    void addZip(ZipOutputStream z, File f, String path, File skip) throws IOException {
        if (f.equals(skip)) return;
        if (f.isDirectory()) {
            File[] c = f.listFiles();
            if (c == null || c.length == 0) { z.putNextEntry(new ZipEntry(path + "/")); z.closeEntry(); return; }
            for (File x : c) addZip(z, x, path + "/" + x.getName(), skip);
        } else {
            ZipEntry ze = new ZipEntry(path);
            ze.setTime(f.lastModified());
            z.putNextEntry(ze);
            InputStream in = new FileInputStream(f);
            try { copy(in, z); } finally { in.close(); }
            z.closeEntry();
        }
    }

    void extract(final File zf) {
        toast("Extracting\u2026");
        ex.execute(() -> {
            String msg;
            File dst = unique(zf.getParentFile(), strip(zf.getName()));
            try {
                ZipInputStream in = new ZipInputStream(new BufferedInputStream(new FileInputStream(zf)));
                try {
                    dst.mkdirs();
                    String root = dst.getCanonicalPath() + File.separator;
                    ZipEntry e;
                    while ((e = in.getNextEntry()) != null) {
                        File t = new File(dst, e.getName());
                        if (!(t.getCanonicalPath() + File.separator).startsWith(root)) throw new IOException("blocked unsafe path in archive");
                        if (e.isDirectory()) t.mkdirs();
                        else {
                            t.getParentFile().mkdirs();
                            OutputStream o = new FileOutputStream(t);
                            try { copy(in, o); } finally { o.close(); }
                        }
                    }
                } finally { in.close(); }
                msg = "Extracted to " + dst.getName();
            } catch (IOException e) { msg = "Extract failed: " + e.getMessage(); }
            final String m = msg;
            runOnUiThread(() -> { toast(m); load(); });
        });
    }

    static long sizeOf(File f) {
        if (!f.isDirectory()) return f.length();
        long s = 0;
        File[] c = f.listFiles();
        if (c != null) for (File x : c) s += sizeOf(x);
        return s;
    }

    void props(final File f) {
        ex.execute(() -> {
            final long sz = sizeOf(f);
            runOnUiThread(() -> new AlertDialog.Builder(this).setTitle(f.getName())
                .setMessage("Location: " + f.getParent() + "\nType: " + (f.isDirectory() ? "Folder" : Fmt.mime(f.getName()))
                    + "\nSize: " + Fmt.size(sz) + "\nModified: " + Fmt.date(f.lastModified())
                    + "\nReadable: " + f.canRead() + "   Writable: " + f.canWrite())
                .setPositiveButton("OK", null).show());
        });
    }

    void toggleHidden(List<File> fs) {
        Set<String> s = Prefs.set(this, "hiddenPaths");
        for (File f : fs) { String p = f.getAbsolutePath(); if (!s.remove(p)) s.add(p); }
        Prefs.saveSet(this, "hiddenPaths", s);
        exitSel();
        toast("Updated. Use \u22EE > Show hidden items to see them.");
        load();
    }

    void shortcut(File f) {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (Build.VERSION.SDK_INT < 26 || sm == null || !sm.isRequestPinShortcutSupported()) { toast("Your launcher doesn't support shortcuts"); return; }
        Intent i = new Intent(Intent.ACTION_VIEW).setClass(this, MainActivity.class).putExtra("path", f.getAbsolutePath());
        Drawable d = f.isDirectory() ? new FolderIcon(Theme.folder) : new FileIcon(Fmt.ext(f.getName()));
        Bitmap bm = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.drawColor(0xFFFFFFFF);
        d.setBounds(0, 0, 128, 128);
        d.draw(c);
        ShortcutInfo info = new ShortcutInfo.Builder(this, "p" + f.getAbsolutePath().hashCode())
            .setShortLabel(f.getName()).setIcon(Icon.createWithBitmap(bm)).setIntent(i).build();
        sm.requestPinShortcut(info, null);
    }

    // ------------------------------------------------------------ dialogs / menu
    Set<String> favs() { return Prefs.set(this, "favs"); }

    void sortDialog() {
        int by = sp.getInt("sortBy", 0);
        boolean rev = sp.getBoolean("sortRev", false);
        String[] it = {"Name" + (by == 0 ? "  \u2713" : ""), "Size" + (by == 1 ? "  \u2713" : ""),
            "Date modified" + (by == 2 ? "  \u2713" : ""), "Reverse order: " + (rev ? "on" : "off")};
        new AlertDialog.Builder(this).setTitle("Sort by").setItems(it, (d, i) -> {
            if (i < 3) sp.edit().putInt("sortBy", i).apply();
            else sp.edit().putBoolean("sortRev", !sp.getBoolean("sortRev", false)).apply();
            sort(all);
            applyFilter();
        }).show();
    }

    void favDialog() {
        final List<String> fl = new ArrayList<String>(favs());
        Collections.sort(fl);
        final String cur = cwd.getAbsolutePath();
        String[] names = new String[fl.size()];
        for (int i = 0; i < names.length; i++) names[i] = new File(fl.get(i)).getName();
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Favorites");
        if (fl.isEmpty()) b.setMessage("No favorites yet. Open a folder and add it here.");
        else b.setItems(names, (d, i) -> go(new File(fl.get(i))));
        b.setPositiveButton(fl.contains(cur) ? "Remove this folder" : "Add this folder", (d, w) -> {
            Set<String> s = favs();
            if (!s.remove(cur)) s.add(cur);
            Prefs.saveSet(this, "favs", s);
            chrome();
        });
        b.setNegativeButton("Close", null).show();
    }

    void menu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, grid ? "Switch to list view" : "Switch to grid view");
        m.add(0, 2, 0, "Set as home folder");
        m.add(0, 3, 0, "Go to home folder");
        m.add(0, 4, 0, "Show hidden items: " + (showHidden ? "on" : "off"));
        m.add(0, 5, 0, "Lock settings");
        m.add(0, 6, 0, "Appearance");
        m.add(0, 7, 0, "Refresh");
        m.add(0, 8, 0, "About");
        pm.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1:
                    grid = !grid;
                    sp.edit().putBoolean("grid", grid).apply();
                    chrome();
                    break;
                case 2: sp.edit().putString("home", cwd.getAbsolutePath()).apply(); toast("Home folder set"); break;
                case 3: {
                    String h = sp.getString("home", null);
                    go(h != null && new File(h).isDirectory() ? new File(h) : Environment.getExternalStorageDirectory());
                    break;
                }
                case 4:
                    if (showHidden) { showHidden = false; load(); }
                    else Lock.prompt(this, "Show hidden items", true, () -> { hiddenUnlocked = true; showHidden = true; load(); }, null);
                    break;
                case 5:
                    Lock.prompt(this, "Confirm it's you", true, () -> Lock.settings(this, () -> toast("Lock updated")), null);
                    break;
                case 6: appearance(); break;
                case 7: load(); break;
                default:
                    new AlertDialog.Builder(this).setTitle("File Manager 1.0")
                        .setMessage("Offline, ad-free file manager.\nThis app has no internet permission, so your files never leave the device.")
                        .setPositiveButton("OK", null).show();
            }
            return true;
        });
        pm.show();
    }

    void appearance() {
        final String[] keys = {"green", "blue", "purple", "orange", "dark"};
        String[] th = {"Green", "Blue", "Purple", "Orange", "Dark"};
        boolean on = sp.getBoolean("colorIcons", false);
        new AlertDialog.Builder(this).setTitle("Theme").setItems(th, (d, i) -> {
            sp.edit().putString("theme", keys[i]).apply();
            keep = true;
            recreate();
        }).setNeutralButton("Coloured folder icons: " + (on ? "on" : "off"), (d, w) -> {
            sp.edit().putBoolean("colorIcons", !sp.getBoolean("colorIcons", false)).apply();
            keep = true;
            recreate();
        }).show();
    }

    // ------------------------------------------------------------ storage tab
    void buildStorage() {
        storageCol.removeAllViews();
        for (File v : volumes) {
            if (v.getPath().equals("/")) continue;
            try {
                StatFs s = new StatFs(v.getPath());
                long tot = s.getTotalBytes(), fr = s.getAvailableBytes(), used = tot - fr;
                storageCol.addView(tv(volName(v) + " storage", 18, Theme.text));
                LinearLayout bar = new LinearLayout(this);
                bar.setBackground(shape(Theme.bar, dp(5), 0, 0));
                View u = new View(this);
                u.setBackground(shape(Theme.accent, dp(5), 0, 0));
                bar.addView(u, new LinearLayout.LayoutParams(0, dp(10), (float) Math.max(used, 1)));
                bar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(10), (float) Math.max(fr, 1)));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(10));
                bp.topMargin = dp(8);
                storageCol.addView(bar, bp);
                TextView t = tv(Fmt.size(used) + " used of " + Fmt.size(tot) + "  \u00B7  " + Fmt.size(fr) + " free", 14, Theme.sub);
                t.setPadding(0, dp(6), 0, dp(18));
                storageCol.addView(t);
            } catch (Exception e) { /* volume not readable */ }
        }
        final TextView ph = tv("Analysing storage\u2026", 14, Theme.sub);
        storageCol.addView(ph);
        ex.execute(() -> {
            long[] sz = new long[7];
            int[] cn = new int[7];
            PriorityQueue<E> top = new PriorityQueue<E>(25, (a, b) -> Long.compare(a.size, b.size));
            scan(volumes.get(0), sz, cn, top, new int[]{0});
            final List<E> big = new ArrayList<E>(top);
            Collections.sort(big, (a, b) -> Long.compare(b.size, a.size));
            runOnUiThread(() -> {
                if (tab != 2) return;
                storageCol.removeView(ph);
                storageCol.addView(tv("Breakdown", 18, Theme.text));
                for (int i = 0; i < 7; i++) {
                    LinearLayout r = new LinearLayout(this);
                    r.setGravity(Gravity.CENTER_VERTICAL);
                    r.setPadding(0, dp(8), 0, dp(8));
                    View dot = new View(this);
                    dot.setBackground(shape(PAL[i], dp(3), 0, 0));
                    r.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));
                    TextView n = tv(Fmt.CATS[i], 15, Theme.text);
                    n.setPadding(dp(12), 0, 0, 0);
                    r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
                    r.addView(tv(cn[i] + " files  \u00B7  " + Fmt.size(sz[i]), 14, Theme.sub));
                    storageCol.addView(r);
                }
                TextView h = tv("Largest files", 18, Theme.text);
                h.setPadding(0, dp(18), 0, dp(4));
                storageCol.addView(h);
                for (final E e : big) {
                    TextView t = tv(e.f.getName() + "\n" + Fmt.size(e.size) + "  \u00B7  " + e.f.getParent(), 14, Theme.text);
                    t.setPadding(0, dp(8), 0, dp(8));
                    t.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(e.f.getName())
                        .setItems(new String[]{"Open", "Show in folder", "Delete"}, (d, i) -> {
                            if (i == 0) open(e.f);
                            else if (i == 1) go(e.f.getParentFile());
                            else confirmDelete(Arrays.asList(e.f));
                        }).show());
                    storageCol.addView(t);
                }
            });
        });
    }

    void scan(File d, long[] sz, int[] cn, PriorityQueue<E> top, int[] seen) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (seen[0]++ > 200000) return;
            if (f.isDirectory()) { scan(f, sz, cn, top, seen); continue; }
            int c = Fmt.cat(f.getName());
            long l = f.length();
            sz[c] += l; cn[c]++;
            if (top.size() < 20 || l > top.peek().size) {
                E e = new E();
                e.f = f; e.size = l; e.mod = f.lastModified();
                top.add(e);
                if (top.size() > 20) top.poll();
            }
        }
    }
}
