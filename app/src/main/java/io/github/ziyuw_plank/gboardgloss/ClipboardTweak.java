package io.github.ziyuw_plank.gboardgloss;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/**
 * Controls Gboard's clipboard suggestion strip (the row that appears above the
 * keyboard after copying). It can be hidden or laid out vertically instead of
 * the default horizontal row.
 */
final class ClipboardTweak {
  private static final String HOLDER =
      "com.google.android.apps.inputmethod.libs.proactivesuggestion.ProactiveSuggestionsHolderView";

  private static InputMethodService ims;
  private static View watched;
  private static long lastCheck;

  private ClipboardTweak() {}

  static void onStartInputView(InputMethodService s) {
    if (s == null) return;
    ims = s;
    apply();
  }

  private static void apply() {
    if (ims == null) return;
    View decor;
    try { decor = ims.getWindow().getWindow().getDecorView(); } catch (Throwable t) { return; }
    if (decor == null) return;
    watch(decor);
    applyTo(decor);
  }

  private static void applyTo(View decor) {
    boolean hide = Hook.prefs.getBoolean(Prefs.CLIPBOARD_HIDE, true);
    boolean vertical = Hook.prefs.getBoolean(Prefs.CLIPBOARD_VERTICAL, false);
    if (!hide && !vertical) return;
    View holder = find(decor, HOLDER);
    if (holder == null) return;
    if (hide) {
      if (holder.getVisibility() != View.GONE) holder.setVisibility(View.GONE);
      return;
    }
    LinearLayout row = findRow(holder);
    if (row != null && row.getOrientation() != LinearLayout.VERTICAL) {
      row.setOrientation(LinearLayout.VERTICAL);
      row.setGravity(android.view.Gravity.START);
    }
  }

  /** The suggestion items live in a LinearLayout inside a HorizontalScrollView. */
  private static LinearLayout findRow(View v) {
    if (!(v instanceof ViewGroup)) return null;
    ViewGroup g = (ViewGroup) v;
    for (int i = 0; i < g.getChildCount(); i++) {
      View c = g.getChildAt(i);
      if (c instanceof HorizontalScrollView) {
        View child = ((HorizontalScrollView) c).getChildAt(0);
        if (child instanceof LinearLayout) return (LinearLayout) child;
      }
      LinearLayout r = findRow(c);
      if (r != null) return r;
    }
    return null;
  }

  private static View find(View v, String name) {
    if (!(v instanceof ViewGroup)) return null;
    ViewGroup g = (ViewGroup) v;
    if (name.equals(g.getClass().getName())) return g;
    for (int i = 0; i < g.getChildCount(); i++) {
      View r = find(g.getChildAt(i), name);
      if (r != null) return r;
    }
    return null;
  }

  private static void watch(View decor) {
    if (decor == watched) return;
    watched = decor;
    try {
      decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastCheck < 150) return;
        lastCheck = now;
        try { applyTo(decor); } catch (Throwable ignored) {}
      });
    } catch (Throwable t) {
      Hook.log("clipboard watch " + t);
    }
  }
}
