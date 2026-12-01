package com.bainamigo.filemanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Lock {
    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static boolean has(Context c) { return !Prefs.get(c).getString("lockType", "none").equals("none"); }

    static String hash(String salt, String s) {
        try {
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            byte[] d = f.generateSecret(new PBEKeySpec(s.toCharArray(), Base64.decode(salt, 0), 10000, 256)).getEncoded();
            return Base64.encodeToString(d, Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    static void store(Context c, String type, String secret) {
        byte[] sb = new byte[16];
        new SecureRandom().nextBytes(sb);
        String salt = Base64.encodeToString(sb, Base64.NO_WRAP);
        Prefs.get(c).edit().putString("lockType", type).putString("salt", salt).putString("hash", hash(salt, secret)).apply();
    }

    static boolean check(Context c, String s) {
        SharedPreferences p = Prefs.get(c);
        return hash(p.getString("salt", "AA=="), s).equals(p.getString("hash", "x"));
    }

    /** Runs ok immediately when no lock is set. */
    static void prompt(final Activity a, String title, boolean cancelable, final Runnable ok, final Runnable fail) {
        final SharedPreferences p = Prefs.get(a);
        String type = p.getString("lockType", "none");
        if (type.equals("none")) { ok.run(); return; }
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pd = dp(a, 16);
        box.setPadding(pd, pd, pd, pd);
        final AlertDialog[] dd = new AlertDialog[1];
        if (type.equals("pattern")) {
            final PatternView pv = new PatternView(a);
            pv.listener = new PatternView.Listener() {
                @Override public void done(String seq) {
                    if (check(a, seq)) { dd[0].dismiss(); ok.run(); }
                    else { Toast.makeText(a, "Wrong pattern", Toast.LENGTH_SHORT).show(); pv.reset(); }
                }
            };
            box.addView(pv, new LinearLayout.LayoutParams(dp(a, 260), dp(a, 260)));
        } else {
            final EditText et = new EditText(a);
            et.setHint("Password");
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            box.addView(et, new LinearLayout.LayoutParams(-1, -2));
            Button ub = new Button(a);
            ub.setText("Unlock");
            ub.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (check(a, et.getText().toString())) { dd[0].dismiss(); ok.run(); }
                    else et.setError("Wrong password");
                }
            });
            box.addView(ub);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle(title).setView(box).setCancelable(cancelable);
        if (cancelable) {
            b.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                @Override public void onCancel(android.content.DialogInterface x) { if (fail != null) fail.run(); }
            });
        } else {
            b.setNegativeButton("Exit", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface x, int y) { if (fail != null) fail.run(); }
            });
        }
        dd[0] = b.create();
        dd[0].setCanceledOnTouchOutside(false);
        dd[0].show();
        if (p.getBoolean("bio", false) && Build.VERSION.SDK_INT >= 28) bio(a, title, dd[0], ok);
    }

    static void bio(Activity a, String title, final AlertDialog d, final Runnable ok) {
        try {
            Executor ex = a.getMainExecutor();
            new BiometricPrompt.Builder(a).setTitle(title)
                .setNegativeButton("Use password or pattern", ex, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface x, int y) { }
                }).build()
                .authenticate(new CancellationSignal(), ex, new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                        if (d.isShowing()) d.dismiss();
                        ok.run();
                    }
                });
        } catch (Throwable t) { /* fingerprint unavailable: password/pattern still works */ }
    }

    static void setPassword(final Activity a, final Runnable done) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
        final EditText e1 = new EditText(a), e2 = new EditText(a);
        e1.setHint("New password"); e2.setHint("Repeat password");
        e1.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(e1); l.addView(e2);
        new AlertDialog.Builder(a).setTitle("Set password").setView(l).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) {
                    String s = e1.getText().toString();
                    if (s.length() < 4 || !s.equals(e2.getText().toString())) {
                        Toast.makeText(a, "Use 4+ characters and repeat it exactly", Toast.LENGTH_LONG).show();
                        return;
                    }
                    store(a, "pin", s);
                    done.run();
                }
            }).show();
    }

    static void setPattern(final Activity a, final Runnable done) {
        final PatternView pv = new PatternView(a);
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER);
        box.addView(pv, new LinearLayout.LayoutParams(dp(a, 260), dp(a, 260)));
        final AlertDialog d = new AlertDialog.Builder(a).setTitle("Draw a pattern (4+ dots)").setView(box)
            .setNegativeButton("Cancel", null).create();
        final String[] first = new String[1];
        pv.listener = new PatternView.Listener() {
            @Override public void done(String seq) {
                if (first[0] == null) { first[0] = seq; d.setTitle("Draw again to confirm"); pv.reset(); }
                else if (first[0].equals(seq)) { store(a, "pattern", seq); d.dismiss(); done.run(); }
                else { first[0] = null; d.setTitle("Did not match, draw again"); pv.reset(); }
            }
        };
        d.show();
    }

    static void settings(final Activity a, final Runnable changed) {
        final SharedPreferences p = Prefs.get(a);
        final boolean has = has(a);
        String[] items = {"Set password", "Set pattern",
            "Fingerprint: " + (p.getBoolean("bio", false) ? "on" : "off"),
            "Lock whole app: " + (p.getBoolean("lockApp", false) ? "on" : "off"),
            "Remove lock"};
        new AlertDialog.Builder(a).setTitle("Lock settings").setItems(items, new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int i) {
                switch (i) {
                    case 0: setPassword(a, changed); break;
                    case 1: setPattern(a, changed); break;
                    case 2:
                    case 3:
                        if (!has) { Toast.makeText(a, "Set a password or pattern first", Toast.LENGTH_SHORT).show(); break; }
                        if (i == 2 && Build.VERSION.SDK_INT < 28) { Toast.makeText(a, "Fingerprint needs Android 9 or newer", Toast.LENGTH_SHORT).show(); break; }
                        String k = i == 2 ? "bio" : "lockApp";
                        p.edit().putBoolean(k, !p.getBoolean(k, false)).apply();
                        changed.run();
                        break;
                    default:
                        p.edit().remove("lockType").remove("hash").putBoolean("bio", false).putBoolean("lockApp", false).apply();
                        changed.run();
                }
            }
        }).show();
    }
}

class PatternView extends View {
    interface Listener { void done(String seq); }
    Listener listener;
    final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    final List<Integer> seq = new ArrayList<Integer>();
    float fx, fy;
    boolean down;

    PatternView(Context c) {
        super(c);
        line.setColor(Theme.accent);
        line.setStrokeWidth(Lock.dp(c, 5));
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    float nx(int i) { return getWidth() * ((i % 3) + 0.5f) / 3f; }
    float ny(int i) { return getHeight() * ((i / 3) + 0.5f) / 3f; }

    @Override protected void onDraw(Canvas c) {
        for (int k = 1; k < seq.size(); k++) c.drawLine(nx(seq.get(k - 1)), ny(seq.get(k - 1)), nx(seq.get(k)), ny(seq.get(k)), line);
        if (down && !seq.isEmpty()) { int l = seq.get(seq.size() - 1); c.drawLine(nx(l), ny(l), fx, fy, line); }
        for (int i = 0; i < 9; i++) {
            boolean on = seq.contains(i);
            dot.setColor(on ? Theme.accent : Theme.sub);
            c.drawCircle(nx(i), ny(i), Lock.dp(getContext(), on ? 12 : 9), dot);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) { reset(); down = true; }
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            fx = e.getX(); fy = e.getY();
            for (int i = 0; i < 9; i++) {
                if (!seq.contains(i) && Math.hypot(fx - nx(i), fy - ny(i)) < getWidth() / 7f) seq.add(i);
            }
            invalidate();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            down = false;
            invalidate();
            if (seq.size() >= 4) {
                StringBuilder sb = new StringBuilder();
                for (int i : seq) sb.append(i).append('-');
                if (listener != null) listener.done(sb.toString());
            } else if (!seq.isEmpty()) {
                Toast.makeText(getContext(), "Connect at least 4 dots", Toast.LENGTH_SHORT).show();
                reset();
            }
        }
        return true;
    }

    void reset() { seq.clear(); invalidate(); }
}
