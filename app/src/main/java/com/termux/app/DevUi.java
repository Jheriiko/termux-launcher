package com.termux.app;

import android.graphics.Color;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Ayudas de interfaz compartidas (v40): respuesta al tocar, vibración corta,
 * desenfoque (Android 12+) y avisos tipo Snackbar con botón de acción.
 */
public final class DevUi {

    public static final int RADIUS_S = 8;
    public static final int RADIUS_M = 14;
    public static final int RADIUS_L = 22;
    public static final float TEXT_MIN = 12f;

    private DevUi() {
    }

    /** Efecto de pulsación: el elemento se encoge un poco y se atenúa mientras lo tocas. */
    public static void press(View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent ev) {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    view.animate().scaleX(0.94f).scaleY(0.94f).alpha(0.85f).setDuration(80).start();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start();
                }
                return false;
            }
        });
    }

    /** Vibración corta (por ejemplo al empezar a arrastrar un icono). */
    public static void haptic(View v) {
        try {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (Throwable t) {
            // sin vibración
        }
    }

    /** Desenfoca una vista (solo Android 12 o más). px = 0 quita el desenfoque. */
    public static void blur(View v, float px) {
        if (v == null || Build.VERSION.SDK_INT < 31) return;
        try {
            Api31.blur(v, px);
        } catch (Throwable t) {
            // sin desenfoque
        }
    }

    private static final class Api31 {
        // Reflexión: el SDK de compilación de Termux es anterior a Android 12.
        static void blur(View v, float px) throws Exception {
            Class<?> re = Class.forName("android.graphics.RenderEffect");
            java.lang.reflect.Method set = View.class.getMethod("setRenderEffect", re);
            if (px <= 0f) {
                set.invoke(v, (Object) null);
            } else {
                Object e = re.getMethod("createBlurEffect", float.class, float.class, Shader.TileMode.class)
                        .invoke(null, px, px, Shader.TileMode.CLAMP);
                set.invoke(v, e);
            }
        }
    }

    /** Aviso flotante sobre la barra, con botón de acción opcional. Se cierra solo a los 4,5 s. */
    public static void snack(final FrameLayout root, String msg, String action, final Runnable onAction,
                             int bg, int fg, int accent, int bottomPx) {
        if (root == null) return;
        final float d = root.getResources().getDisplayMetrics().density;
        View old = root.findViewWithTag("dev_snack");
        if (old != null) root.removeView(old);

        final LinearLayout bar = new LinearLayout(root.getContext());
        bar.setTag("dev_snack");
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding((int) (16 * d), (int) (10 * d), (int) (8 * d), (int) (10 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(14 * d);
        g.setStroke((int) Math.max(1, d), Color.parseColor("#33888888"));
        bar.setBackground(g);
        bar.setElevation(12 * d);

        TextView t = new TextView(root.getContext());
        t.setText(msg);
        t.setTextColor(fg);
        t.setTextSize(14);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (action != null && onAction != null) {
            TextView a = new TextView(root.getContext());
            a.setText(action);
            a.setTextColor(accent);
            a.setTextSize(14);
            a.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            a.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
            a.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (bar.getParent() != null) root.removeView(bar);
                    onAction.run();
                }
            });
            press(a);
            bar.addView(a);
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.leftMargin = (int) (12 * d);
        lp.rightMargin = (int) (12 * d);
        lp.bottomMargin = bottomPx + (int) (8 * d);
        root.addView(bar, lp);

        bar.setAlpha(0f);
        bar.setTranslationY(24 * d);
        bar.animate().alpha(1f).translationY(0f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        final float dd = d;
        bar.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (bar.getParent() == null) return;
                bar.animate().alpha(0f).translationY(24 * dd).setDuration(160)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                ViewGroup p = (ViewGroup) bar.getParent();
                                if (p != null) p.removeView(bar);
                            }
                        }).start();
            }
        }, 4500);
    }
}
