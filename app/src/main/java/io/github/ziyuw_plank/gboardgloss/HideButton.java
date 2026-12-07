package io.github.ziyuw_plank.gboardgloss;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Injects a "hide keyboard" action button at the right end of Gboard's access-point strip
 * (the row with the grid / clipboard / cursor / emoji / settings icons). The button uses the
 * framework's built-in downward arrow; tapping it calls {@code requestHideSelf(0)}.
 */
final class HideButton {
  private static final String ACCESS_BAR =
      "com.google.android.libraries.inputmethod.accesspoint.widget.AccessPointsBar";

  private HideButton() {}

  /** Hook IME window-show callbacks so the button (re)appears after layout / mode switches. */
  static void install(Class<?> imeCls) {
    XC_MethodHook h = new XC_MethodHook() {
      @Override protected void afterHookedMethod(MethodHookParam p) {
        try {
          InputMethodService ims = (InputMethodService) p.thisObject;
          attach(ims);
        } catch (Throwable t) {
          Hook.log("hide btn attach err " + t);
        }
      }
    };
    for (Class<?> k = imeCls; k != null && k != Object.class; k = k.getSuperclass()) {
      boolean done = false;
      for (Method m : k.getDeclaredMethods()) {
        if (!m.getName().equals("onStartInputView") && !m.getName().equals("onWindowShown")) continue;
        try {
          XposedBridge.hookMethod(m, h);
          done = true;
        } catch (Throwable t) {
          Hook.log("hide btn hook " + k.getName() + "." + m.getName() + " " + t);
        }
      }
      if (done) break;
    }
  }

  private static void attach(InputMethodService ims) {
    if (!Hook.prefs.getBoolean(Prefs.HIDE_BUTTON, true)) return;
    View decor = null;
    try {
      if (ims.getWindow() != null && ims.getWindow().getWindow() != null) {
        decor = ims.getWindow().getWindow().getDecorView();
      }
    } catch (Throwable ignored) {}
    if (decor == null) return;
    final View decorFinal = decor;
    decorFinal.post(() -> {
      try {
        final ViewGroup bar = findBar(decorFinal);
        if (bar == null) return;
        View existing = bar.findViewWithTag(Hook.ME + ".hide");
        if (existing != null) {
          existing.setVisibility(View.VISIBLE);
          return;
        }
        bar.addView(buildButton(bar.getContext(), ims));
        Hook.log("hide button attached to " + bar.getClass().getName());
      } catch (Throwable t) {
        Hook.log("hide btn post err " + t);
      }
    });
  }

  /** Depth-first search for the access-point strip ViewGroup. */
  private static ViewGroup findBar(View root) {
    if (!(root instanceof ViewGroup)) return null;
    ViewGroup g = (ViewGroup) root;
    if (g.getClass().getName().equals(ACCESS_BAR)) return g;
    for (int i = 0; i < g.getChildCount(); i++) {
      ViewGroup hit = findBar(g.getChildAt(i));
      if (hit != null) return hit;
    }
    return null;
  }

  private static View buildButton(Context ctx, InputMethodService ims) {
    float d = ctx.getResources().getDisplayMetrics().density;
    ImageView btn = new ImageView(ctx);
    btn.setTag(Hook.ME + ".hide");
    btn.setId(R.id.gloss_hide_btn);
    int size = (int) (40 * d);
    ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(size, size);
    int margin = (int) (6 * d);
    lp.rightMargin = margin;
    btn.setLayoutParams(lp);
    btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    btn.setContentDescription("收起键盘");
    btn.setClickable(true);
    btn.setFocusable(true);

    Drawable arrow = ctx.getDrawable(android.R.drawable.arrow_down_float);
    btn.setImageDrawable(arrow);

    boolean night = (ctx.getResources().getConfiguration().uiMode
        & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    btn.setColorFilter(night ? 0xFFE8EAED : 0xFF3C4043);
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
