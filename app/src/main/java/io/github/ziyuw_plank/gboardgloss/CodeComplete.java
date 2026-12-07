package io.github.ziyuw_plank.gboardgloss;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Word-level C++ completion drawn over the suggestion strip of the IME window.
 *
 * <p>Enabled only for editors picked in settings. The word list is built from NDK libc++
 * headers by {@code tools/gen_cpp_words.py}. Typing reads the text before the cursor through
 * the live {@link InputConnection}; tapping a suggestion replaces the typed prefix.
 */
final class CodeComplete {
  private static final int MAX_SHOWN = 6;
  private static final int MAX_BEFORE = 48;
  private static final int LOOKAHEAD = 200;

  private static List<String> words;
  private static ViewGroup bar;
  private static LinearLayout row;
  private static InputMethodService ims;
  private static int prefixLen;

  private CodeComplete() {}

  /** Called from onStartInputView/onWindowShown: decide whether this editor gets completions. */
  static void onStartInputView(InputMethodService s) {
    if (s == null) return;
    ims = s;
    boolean on = Hook.prefs.getBoolean(Prefs.COMPLETE, true);
    EditorInfo ei = s.getCurrentInputEditorInfo();
    String pkg = ei == null ? null : ei.packageName;
    boolean wanted = pkg != null && apps(s).contains(pkg);
    Hook.log("complete check on=" + on + " pkg=" + pkg + " wanted=" + wanted
        + " apps=" + apps(s));
    if (!on) { hide(); return; }
    if (!wanted) { hide(); return; }
    loadWords();
    if (enOnly() && !englishKeyboard()) { hide(); return; }
    refresh(s.getCurrentInputConnection());
  }

  /** Optional: only show completions while the active keyboard subtype is English. */
  private static boolean enOnly() {
    return Hook.prefs.getBoolean(Prefs.COMPLETE_EN_ONLY, false);
  }

  private static boolean englishKeyboard() {
    if (ims == null) return true;
    try {
      android.view.inputmethod.InputMethodManager imm =
          (android.view.inputmethod.InputMethodManager) ims.getSystemService(Context.INPUT_METHOD_SERVICE);
      android.view.inputmethod.InputMethodSubtype st =
          imm == null ? null : imm.getCurrentInputMethodSubtype();
      if (st == null) return true;
      String tag = st.getLanguageTag();
      if (tag == null) tag = st.getLocale();
      if (tag != null && !tag.equals(lastTag)) {
        lastTag = tag;
        Hook.log("complete subtype tag=" + tag);
      }
      return tag != null && tag.toLowerCase(java.util.Locale.ROOT).startsWith("en");
    } catch (Throwable t) {
      return true;
    }
  }

  private static Set<String> apps(Context c) {
    String raw = Hook.prefs.getString(Prefs.COMPLETE_APPS, Prefs.DEFAULT_COMPLETE_APPS);
    Set<String> out = new HashSet<>();
    if (raw == null) raw = Prefs.DEFAULT_COMPLETE_APPS;
    for (String s : raw.split(",")) {
      s = s.trim();
      if (!s.isEmpty()) out.add(s);
    }
    return out;
  }

  private static void loadWords() {
    if (words != null) return;
    List<String> list = new ArrayList<>();
    try (InputStream in = Hook.openAsset("cpp_words.tsv");
         BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = br.readLine()) != null) {
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#") || line.length() > 40) continue;
        list.add(line);
      }
    } catch (Throwable t) {
      Hook.log("complete words " + t);
    }
    Collections.sort(list);
    words = list;
    Hook.log("complete words loaded=" + list.size());
  }

  /** Read the word before the cursor, list matches, and update the strip. */
  static void refresh(InputConnection ic) {
    if (ic == null || !Hook.prefs.getBoolean(Prefs.COMPLETE, true)) { hide(); return; }
    if (enOnly() && !englishKeyboard()) { hide(); return; }
    String before;
    try {
      CharSequence cs = ic.getTextBeforeCursor(MAX_BEFORE, 0);
      before = cs == null ? "" : cs.toString();
    } catch (Throwable t) {
      hide();
      return;
    }
    int i = before.length();
    while (i > 0) {
      char ch = before.charAt(i - 1);
      if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || ch == '_') i--;
      else break;
    }
    String prefix = before.substring(i);
    if (prefix.length() < 2 || words == null) { hide(); return; }
    List<String> hits = match(prefix);
    if (refreshLogs > 0) {
      refreshLogs--;
      Hook.log("complete refresh prefix=[" + prefix + "] hits=" + hits.size()
          + (hits.isEmpty() ? "" : " first=" + hits.get(0)));
    }
    if (hits.isEmpty()) { hide(); return; }
    show(hits, prefix.length());
  }

  private static int refreshLogs = 12;
  private static String lastTag;

  private static List<String> match(String prefix) {
    List<String> out = new ArrayList<>();
    int lo = 0, hi = words.size();
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      if (words.get(mid).compareTo(prefix) < 0) lo = mid + 1; else hi = mid;
    }
    for (int i = lo; i < words.size() && out.size() < LOOKAHEAD; i++) {
      String w = words.get(i);
      if (!w.startsWith(prefix)) break;
      if (w.length() > prefix.length()) out.add(w);
    }
    // Prefer the shortest exact extensions first (vector before vector_bool)
    Collections.sort(out, (a, b) -> {
      int d = Integer.compare(a.length(), b.length());
      return d != 0 ? d : a.compareTo(b);
    });
    return out;
  }

  private static void show(List<String> hits, int typed) {
    if (ims == null) return;
    View decor;
    try { decor = ims.getWindow().getWindow().getDecorView(); } catch (Throwable t) { return; }
    if (decor == null) return;
    ViewGroup anchor = findAnchor(decor);
    if (anchor == null) {
      if (refreshLogs-- > 0) Hook.log("complete no anchor under decor");
      return;
    }
    prefixLen = typed;
    if (bar == null || bar.getParent() != anchor) build(anchor);
    fill(hits);
    try { bar.bringToFront(); } catch (Throwable ignored) {}
    watch(decor);
  }

  private static void fill(List<String> hits) {
    if (bar == null) return;
    row.removeAllViews();
    int n = Math.min(MAX_SHOWN, hits.size());
    for (int i = 0; i < n; i++) {
      try {
        row.addView(chip(hits.get(i)));
      } catch (Throwable t) {
        Hook.log("complete chip err " + t);
      }
    }
    if (row.getChildCount() == 0) { hide(); return; }
    lastHits = hits;
    bar.setVisibility(View.VISIBLE);
  }

  private static View watchedDecor;
  private static long lastWatch;
  private static List<String> lastHits;

  /** Gboard rebuilds its input view; re-attach the strip after any layout loss. */
  private static void watch(View decor) {
    if (decor == watchedDecor) return;
    watchedDecor = decor;
    try {
      decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastWatch < 150) return;
        lastWatch = now;
        if (lastHits == null || lastHits.isEmpty()) return;
        try {
          ViewGroup anchor = findAnchor(decor);
          if (anchor == null) return;
          if (bar == null || bar.getParent() != anchor) {
            build(anchor);
            fill(lastHits);
          }
          bar.bringToFront();
        } catch (Throwable ignored) {}
      });
    } catch (Throwable t) {
      Hook.log("complete watch " + t);
    }
  }

  private static void hide() {
    lastHits = null;
    if (bar != null) {
      bar.setVisibility(View.GONE);
      row.removeAllViews();
    }
  }

  /** Nearest FrameLayout hosting the input view: DecorView ignores foreign children. */
  private static ViewGroup findAnchor(View v) {
    if (!(v instanceof ViewGroup)) return null;
    ViewGroup g = (ViewGroup) v;
    for (int i = 0; i < g.getChildCount(); i++) {
      View c = g.getChildAt(i);
      if (c.getClass().getName().contains("InputView") && g instanceof FrameLayout) return g;
      ViewGroup r = findAnchor(c);
      if (r != null) return r;
    }
    return null;
  }

  private static void build(ViewGroup root) {
    Context ctx = root.getContext();
    float d = ctx.getResources().getDisplayMetrics().density;
    int h = Math.round(40 * d);
    boolean night = (ctx.getResources().getConfiguration().uiMode
        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

    FrameLayout wrap = new FrameLayout(ctx);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(systemColor(ctx, night ? "system_neutral1_800" : "system_neutral1_50",
        night ? 0xFF2B2B2D : 0xFFF2F3F5));
    wrap.setBackground(bg);

    HorizontalScrollView scroll = new HorizontalScrollView(ctx);
    scroll.setHorizontalScrollBarEnabled(false);
    row = new LinearLayout(ctx);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    int pad = Math.round(6 * d);
    row.setPadding(pad, 0, pad, 0);
    scroll.addView(row, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
    wrap.addView(scroll, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, h, Gravity.TOP);
    root.addView(wrap, lp);
    if (bar != null && bar.getParent() instanceof ViewGroup) {
      ((ViewGroup) bar.getParent()).removeView(bar);
    }
    bar = wrap;
  }

  private static View chip(String word) {
    Context ctx = row.getContext();
    float d = ctx.getResources().getDisplayMetrics().density;
    boolean night = (ctx.getResources().getConfiguration().uiMode
        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    TextView tv = new TextView(ctx);
    tv.setText(word);
    tv.setTextSize(12);
    tv.setSingleLine(true);
    tv.setGravity(Gravity.CENTER);
    tv.setTextColor(systemColor(ctx, night ? "system_neutral1_50" : "system_neutral1_900",
        night ? 0xFFE3E3E5 : 0xFF1B1B1F));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(systemColor(ctx, night ? "system_accent1_700" : "system_accent1_100",
        night ? 0xFF3B4A6B : 0xFFD7E3FF));
    bg.setCornerRadius(8 * d);
    tv.setBackground(bg);
    int px = Math.round(10 * d), py = Math.round(4 * d);
    tv.setPadding(px, py, px, py);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.rightMargin = Math.round(6 * d);
    tv.setLayoutParams(lp);
    tv.setClickable(true);
    tv.setOnClickListener(v -> commit(word, prefixLen));
    return tv;
  }

  private static void commit(String word, int typed) {
    if (ims == null) return;
    InputConnection ic = ims.getCurrentInputConnection();
    if (ic == null) return;
    try {
      if (typed > 0) ic.deleteSurroundingText(typed, 0);
      ic.commitText(word, 1);
    } catch (Throwable t) {
      Hook.log("complete commit " + t);
    }
    hide();
  }

  /** Material You dynamic colour from the system palette, falling back on older Android. */
  static int systemColor(Context c, String name, int fallback) {
    if (Build.VERSION.SDK_INT >= 31) {
      try {
        int id = c.getResources().getIdentifier(name, "color", "android");
        if (id != 0) return c.getColor(id);
      } catch (Throwable ignored) {}
    }
    return fallback;
  }
}
