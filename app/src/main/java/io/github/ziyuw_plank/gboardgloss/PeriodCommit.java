package io.github.ziyuw_plank.gboardgloss;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputConnection;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Period-key commit: when the user taps the "." key while a candidate currently shows a gloss,
 * commit that gloss to the editor instead of a plain period. Otherwise the original key behavior
 * is left untouched.
 *
 * <p>The pending gloss is harvested from every candidate {@link SoftKeyView} tag each time the
 * input view is (re)shown; only the first non-empty gloss on the top row is committed.
 */
final class PeriodCommit {
  private static final String PERIOD = ".";

  private PeriodCommit() {}

  /** Latest visible candidate gloss (translation), null when none pending. */
  static volatile String pendingGloss;

  /**
   * Hook IME service key dispatch. Gboard symbol keys flow through {@code onKeyDown} /
   * {@code onKeyUp}; we also scan the SoftKeyView hierarchy for a "." label as a fallback.
   */
  static void install(Class<?> imeCls) {
    for (Class<?> k = imeCls; k != null && k != Object.class; k = k.getSuperclass()) {
      for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
        if (!m.getName().equals("onKeyDown") && !m.getName().equals("onKeyUp")) continue;
        Class<?>[] pt = m.getParameterTypes();
        if (pt.length != 2 || pt[0] != int.class || pt[1] != android.view.KeyEvent.class) continue;
        // onKeyDown(int, KeyEvent) returns boolean; skip the long-press variant.
        if (m.getReturnType() != boolean.class) continue;
        try {
          XposedBridge.hookMethod(m, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
              try {
                if (!Hook.prefs.getBoolean(Prefs.PERIOD_COMMIT, true)) return;
                android.view.KeyEvent ev = (android.view.KeyEvent) p.args[1];
                if (ev == null || ev.getAction() != android.view.KeyEvent.ACTION_DOWN) return;
                String gloss = pendingGloss;
                if (gloss == null || gloss.isEmpty()) return;
                // Match period code point, period character, or "." carried as composing text.
                CharSequence ch = ev.getCharacters();
                boolean isPeriod = ev.getKeyCode() == android.view.KeyEvent.KEYCODE_PERIOD
                    || (ch != null && ch.toString().trim().equals(PERIOD));
                if (!isPeriod) return;
                InputMethodService ims = (InputMethodService) p.thisObject;
                InputConnection ic = ims.getCurrentInputConnection();
                if (ic == null) return;
                ic.commitText(gloss, 1);
                pendingGloss = null;
                p.setResult(true); // consume: do not also insert "."
                Hook.log("period commit gloss → " + gloss);
              } catch (Throwable t) {
                Hook.log("period commit err " + t);
              }
            }
          });
          Hook.log("hook installed: " + k.getName() + "." + m.getName() + " (period commit)");
        } catch (Throwable t) {
          Hook.log("hook period " + k.getName() + "." + m.getName() + " " + t);
        }
      }
    }
  }

  /** Walk the IME view tree and refresh {@link #pendingGloss} from tagged candidate views. */
  static void harvest(View root) {
    pendingGloss = null;
    if (root == null) return;
    List<View> out = new ArrayList<>();
    collect(root, out);
    for (View v : out) {
      Object g = v.getTag(R.id.gloss_text);
      if (g instanceof String && !((String) g).isEmpty()) {
        pendingGloss = (String) g;
        return;
      }
    }
  }

  private static void collect(View v, List<View> out) {
    if (v == null || v.getVisibility() != View.VISIBLE) return;
    out.add(v);
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
    }
  }
}
