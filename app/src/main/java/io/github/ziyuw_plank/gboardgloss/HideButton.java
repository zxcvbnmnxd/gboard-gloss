package io.github.ziyuw_plank.gboardgloss;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Injects a "hide keyboard" action button at the right end of Gboard's access-point strip
 * (the row with the grid / clipboard / cursor / emoji / settings icons). Tapping it calls
 * {@code requestHideSelf(0)}.
 *
 * <p>{@code AccessPointsBar} lays out only the items it created itself, so a plain child added to
 * it stays at 0x0. The button therefore goes into the bar's parent (a FrameLayout) and the bar is
 * narrowed to make room. The strip may appear after the window callbacks, so attaching is retried
 * a few times.
 */
final class HideButton {
  private static final String ACCESS_BAR =
      "com.google.android.libraries.inputmethod.accesspoint.widget.AccessPointsBar";
  private static final String TAG = Hook.ME + ".hide";
  private static final int MAX_ATTEMPTS = 3;

  private HideButton() {}

  /** Hook IME window-show callbacks so the button (re)appears after layout / mode switches. */
  static void install(Class<?> imeCls) {
    XC_MethodHook h = new XC_MethodHook() {
      @Override protected void afterHookedMethod(MethodHookParam p) {
        try {
          InputMethodService ims = (InputMethodService) p.thisObject;
          Hook.ims = ims;
          attach(ims);
        } catch (Throwable t) {
          Hook.log("hide btn attach err " + t);
        }
      }
    };
    for (Class<?> k = imeCls; k != null && k != Object.class; k = k.getSuperclass()) {
      boolean done = false;
      for (Method m : k.getDeclaredMethods()) {
        if (!m.getName().equals("onStartInputView") && !m.getName().equals("onWindowShown")
            && !m.getName().equals("onCreateInputView")) continue;
        try {
          XposedBridge.hookMethod(m, h);
          done = true;
          Hook.log("hook installed: " + k.getName() + "." + m.getName() + " (hide btn)");
        } catch (Throwable t) {
          Hook.log("hide btn hook " + k.getName() + "." + m.getName() + " " + t);
        }
      }
      if (done) break;
    }
  }

  private static long lastRetryAt;

  /** Retry from a soft-key bind: the bar may only exist after the first candidate is laid out. */
  static void retry(InputMethodService ims) {
    if (ims == null) return;
    long now = android.os.SystemClock.uptimeMillis();
    if (now - lastRetryAt < 500) return;
    lastRetryAt = now;
    try { attach(ims); } catch (Throwable t) { Hook.log("hide btn retry " + t); }
  }

  private static void attach(InputMethodService ims) { attach(ims, 0); }

  private static void attach(InputMethodService ims, int attempt) {
    if (!Hook.prefs.getBoolean(Prefs.HIDE_BUTTON, true)) return;
    View root = resolveRoot(ims);
    if (root == null) return;
    watch(root, ims);
    root.post(() -> {
      try {
        ViewGroup bar = findBar(root);
        if ((bar == null || !place(bar, ims)) && attempt < MAX_ATTEMPTS) {
          root.postDelayed(() -> attach(ims, attempt + 1), 200);
        }
      } catch (Throwable t) {
        Hook.log("hide btn post err " + t);
      }
    });
  }

  private static long lastReloadAt;

  private static boolean place(ViewGroup bar, InputMethodService ims) {
    long now = android.os.SystemClock.uptimeMillis();
    if (now - lastReloadAt > 2000) {
      lastReloadAt = now;
      try { Hook.prefs.reload(); } catch (Throwable ignored) {}
    }
    ViewParent parent = bar.getParent();
    if (!(parent instanceof FrameLayout)) return false;
    FrameLayout host = (FrameLayout) parent;
    float d = bar.getResources().getDisplayMetrics().density;
    int btnW = Math.round(40 * d);
    int hostW = host.getWidth();
    if (hostW <= btnW) return false;

    int offset = Math.round(Hook.prefs.getInt(Prefs.HIDE_BUTTON_OFFSET, 8) * d);
    int barW = Math.max(btnW, hostW - btnW - offset);
    ViewGroup.LayoutParams lp = bar.getLayoutParams();
    if (lp != null && lp.width != barW) {
      lp.width = barW;
      bar.setLayoutParams(lp);
    }

    View existing = host.findViewWithTag(TAG);
    if (existing != null) {
      ViewGroup.LayoutParams ep = existing.getLayoutParams();
      if (ep instanceof FrameLayout.LayoutParams
          && ((FrameLayout.LayoutParams) ep).rightMargin != offset) {
        ((FrameLayout.LayoutParams) ep).rightMargin = offset;
        existing.setLayoutParams(ep);
      }
      existing.setVisibility(View.VISIBLE);
      return true;
    }
    View btn = buildButton(host.getContext(), ims);
    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(btnW, ViewGroup.LayoutParams.MATCH_PARENT);
    flp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
    flp.rightMargin = offset;
    host.addView(btn, flp);
    Hook.log("hide button attached to " + host.getClass().getName());
    return true;
  }

  private static View resolveRoot(InputMethodService ims) {
    try {
      if (ims.getWindow() != null && ims.getWindow().getWindow() != null) {
        return ims.getWindow().getWindow().getDecorView();
      }
    } catch (Throwable ignored) {}
    return null;
  }

  /** Depth-first search for the access-point strip ViewGroup. */
  private static View watched;
  private static long lastWatchCheck;

  /** The strip is rebuilt on keyboard/language switches; re-attach after every layout. */
  private static void watch(View root, InputMethodService ims) {
    if (root == watched) return;
    watched = root;
    try {
      root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastWatchCheck < 400) return;
        lastWatchCheck = now;
        try { attach(ims); } catch (Throwable ignored) {}
      });
    } catch (Throwable t) {
      Hook.log("hide watch " + t);
    }
  }

  private static ViewGroup findBar(View root) {
    if (!(root instanceof ViewGroup)) return null;
    ViewGroup g = (ViewGroup) root;
    String name = g.getClass().getName();
    if (name.equals(ACCESS_BAR) || name.contains("AccessPointsBar")) return g;
    for (int i = 0; i < g.getChildCount(); i++) {
      ViewGroup hit = findBar(g.getChildAt(i));
      if (hit != null) return hit;
    }
    return null;
  }

  private static View buildButton(Context ctx, InputMethodService ims) {
    float d = ctx.getResources().getDisplayMetrics().density;
    ImageView btn = new ImageView(ctx);
    btn.setTag(TAG);
    btn.setId(R.id.gloss_hide_btn);
    btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    btn.setContentDescription("收起键盘");
    btn.setClickable(true);
    btn.setFocusable(true);

    Drawable arrow = ctx.getDrawable(android.R.drawable.arrow_down_float);
    btn.setImageDrawable(arrow);

    boolean night = (ctx.getResources().getConfiguration().uiMode
        & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    btn.setColorFilter(night ? 0xFFE8EAED : 0xFF3C4043);
    int pad = Math.round(10 * d);
    btn.setPadding(pad, pad, pad, pad);
    btn.setOnClickListener(v -> {
      try {
        ims.requestHideSelf(0);
        Hook.log("hide keyboard via injected button");
      } catch (Throwable t) {
        Hook.log("requestHideSelf err " + t);
      }
    });
    return btn;
  }
}
