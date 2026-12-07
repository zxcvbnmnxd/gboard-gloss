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
    try { Hook.prefs.reload(); } catch (Throwable ignored) {}
    apply();
  }

  private static void apply() {
    if (ims == null) return;
    View decor;
    try { decor = ims.getWindow().getWindow().getDecorView(); } catch (Throwable t) { return; }
    if (decor == null) return;
    watch(decor);
    applyTo(decor);
    oneColumn(decor);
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

  /** The clipboard panel is a support-v7 RecyclerView; force it to one vertical column. */
  private static void oneColumn(View decor) {
    if (!Hook.prefs.getBoolean(Prefs.CLIPBOARD_ONE_COLUMN, false)) return;
    View rv = findClipboardRv(decor);
    if (rv == null || rv.getVisibility() != View.VISIBLE || rv.getWidth() == 0) return;
    try {
      Object lm = rv.getClass().getMethod("getLayoutManager").invoke(rv);
      if (lm == null) return;
      String lmn = lm.getClass().getName();
      if (lmn.contains("GridLayoutManager")) {
        lm.getClass().getMethod("setSpanCount", int.class).invoke(lm, 1);
        return;
      }
      if (lmn.contains("LinearLayoutManager")) return;
      ClassLoader cl = rv.getClass().getClassLoader();
      Class<?> lmc = Class.forName("android.support.v7.widget.LinearLayoutManager", false, cl);
      Object newLm = lmc.getConstructor(android.content.Context.class, int.class, boolean.class)
          .newInstance(rv.getContext(), LinearLayout.VERTICAL, false);
      Class<?> lmBase = Class.forName("android.support.v7.widget.RecyclerView$LayoutManager", false, cl);
      rv.getClass().getMethod("setLayoutManager", lmBase).invoke(rv, newLm);
      if (clipLogs > 0) { clipLogs--; Hook.log("clipboard list -> linear (" + lmn + ")"); }
    } catch (Throwable t) {
      if (clipLogs > 0) { clipLogs--; Hook.log("clipboard column err " + t); }
    }
  }

  private static int clipLogs = 5;

  /** Prefer a RecyclerView whose ancestor chain mentions the clipboard panel. */
  private static View findClipboardRv(View decor) {
    View plain = null;
    java.util.ArrayDeque<View> q = new java.util.ArrayDeque<>();
    q.add(decor);
    while (!q.isEmpty()) {
      View v = q.poll();
      if (!(v instanceof ViewGroup)) continue;
      ViewGroup g = (ViewGroup) v;
      String cn = g.getClass().getName();
      boolean clip = cn.toLowerCase().contains("clipboard");
      for (int i = 0; i < g.getChildCount(); i++) {
        View c = g.getChildAt(i);
        if (c.getClass().getName().contains("RecyclerView")) {
          if (clip) return c;
          if (plain == null && c.isShown()) plain = c;
        }
        q.add(c);
      }
    }
    return plain;
  }

  private static View findClassEndsWith(View v, String name) {
    if (!(v instanceof ViewGroup)) return null;
    ViewGroup g = (ViewGroup) v;
    if (g.getClass().getName().contains(name)) return g;
    for (int i = 0; i < g.getChildCount(); i++) {
      View r = findClassEndsWith(g.getChildAt(i), name);
      if (r != null) return r;
    }
    return null;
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
        if (now - lastCheck < 400) return;
        lastCheck = now;
        try { applyTo(decor); oneColumn(decor); } catch (Throwable ignored) {}
      });
    } catch (Throwable t) {
      Hook.log("clipboard watch " + t);
    }
  }
}
