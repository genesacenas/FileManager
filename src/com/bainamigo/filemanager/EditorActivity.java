package com.bainamigo.filemanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintManager;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

public class EditorActivity extends Activity {
    EditText et;
    File f;
    boolean dirty;
    float size = 15;
    ScaleGestureDetector sg;
    WebView printView;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.apply(this);
        f = new File(getIntent().getStringExtra("path"));
        String text;
        try {
            if (f.length() > 2000000) { toast("File too large for the editor (2 MB max)"); finish(); return; }
            text = read(f);
        } catch (IOException e) { toast("Cannot read file"); finish(); return; }

        getWindow().setStatusBarColor(Theme.bg);
        int fl = View.SYSTEM_UI_FLAG_VISIBLE;
        if (!Theme.dark) fl |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        getWindow().getDecorView().setSystemUiVisibility(fl);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Theme.bar);
        TextView title = tv(f.getName(), 17, Theme.text);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setPadding(dp(16), 0, dp(8), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        String[] acts = {"A-", "A+", "Print", "Save"};
        for (final String a : acts) {
            TextView t = tv(a, 14, Theme.accent);
            t.setPadding(dp(10), dp(14), dp(10), dp(14));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { act(a); }
            });
            bar.addView(t);
        }
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        et = new EditText(this);
        et.setBackground(null);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setTypeface(Typeface.MONOSPACE);
        et.setTextColor(Theme.text);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        et.setPadding(dp(14), dp(10), dp(14), dp(10));
        et.setText(text);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void afterTextChanged(Editable s) { dirty = true; }
        });
        sg = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                size = Math.max(8, Math.min(48, size * d.getScaleFactor()));
                et.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
                return true;
            }
        });
        et.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent ev) {
                sg.onTouchEvent(ev);
                return sg.isInProgress();
            }
        });
        root.addView(et, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        dirty = false;
    }

    void act(String a) {
        if (a.equals("A-")) { size = Math.max(8, size - 2); et.setTextSize(TypedValue.COMPLEX_UNIT_SP, size); }
        else if (a.equals("A+")) { size = Math.min(48, size + 2); et.setTextSize(TypedValue.COMPLEX_UNIT_SP, size); }
        else if (a.equals("Print")) print();
        else save();
    }

    boolean save() {
        try {
            FileOutputStream o = new FileOutputStream(f);
            try { o.write(et.getText().toString().getBytes("UTF-8")); } finally { o.close(); }
            dirty = false;
            toast("Saved");
            return true;
        } catch (IOException e) { toast("Could not save: " + e.getMessage()); return false; }
    }

    void print() {
        printView = new WebView(this);
        printView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String u) {
                PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                pm.print(f.getName(), v.createPrintDocumentAdapter(f.getName()), null);
            }
        });
        printView.loadDataWithBaseURL(null,
            "<html><body><pre style='white-space:pre-wrap;font-size:12px'>"
                + TextUtils.htmlEncode(et.getText().toString()) + "</pre></body></html>",
            "text/html", "UTF-8", null);
    }

    @Override public void onBackPressed() {
        if (!dirty) { super.onBackPressed(); return; }
        new AlertDialog.Builder(this).setTitle("Save changes?")
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { if (save()) finish(); }
            })
            .setNegativeButton("Discard", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { dirty = false; finish(); }
            })
            .setNeutralButton("Cancel", null).show();
    }

    static String read(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        } finally { in.close(); }
    }

    TextView tv(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        return t;
    }
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
