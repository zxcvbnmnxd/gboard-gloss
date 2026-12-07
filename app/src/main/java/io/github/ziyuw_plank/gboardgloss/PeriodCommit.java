package io.github.ziyuw_plank.gboardgloss;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputConnection;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Period-key commit: when the user taps the "." key while a candidate currently shows a gloss,
 * commit that gloss to the editor instead of a plain period. Otherwise the original key behavior
 * is left untouched.
 *
 * <p>Gboard soft-key taps do not reach {@code onKeyDown}/{@code onKeyUp} on recent builds and the
 * touch pipeline differs between versions, so the primary hook is the live
 * {@code InputConnection.commitText}: a committed period is swapped for the pending gloss. Older
 * builds dispatch through {@code AbstractIme.ab(Lqey)} and hard keyboards through
 * {@code onKeyDown}; both stay installed as fallbacks.
 */
final class PeriodCommit {
  private static final String ABSTRACT_IME =
      "com.google.android.libraries.inputmethod.ime.AbstractIme";
  private static final String PERIOD = ".";

  private PeriodCommit() {}

  /** Latest visible candidate gloss (translation), null when none pending. */
  static volatile String pendingGloss;

  private static Field fE, fD, fC;
  private static int keyLogs = 6;

  /** Install all dispatch hooks: internal soft-key action entry + service hard-key fallback. */
  static void install(Class<?> imeCls) {
    hookActionEntry(imeCls);
    hookServiceKey(imeCls);
  }

  /** Swap the period for the pending gloss at the final commit, whatever path produced it. */
  private static long lastIcCheck;

  static void onInputView(InputMethodService ims) {
    if (ims == null) return;
    long now = android.os.SystemClock.uptimeMillis();
    if (now - lastIcCheck < 2000) return;
    lastIcCheck = now;
    try {
      InputConnection ic = ims.getCurrentInputConnection();
      if (ic == null) return;
      Class<?> cls = ic.getClass();
      if (!hookedIc.add(cls)) return;
      int n = 0;
      for (Method m : cls.getDeclaredMethods()) {
        if (!m.getName().equals("commitText")) continue;
        Class<?>[] pt = m.getParameterTypes();
        if (pt.length < 1 || !CharSequence.class.isAssignableFrom(pt[0])) continue;
        try {
          XposedBridge.hookMethod(m, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
              try { swapPeriod(p); } catch (Throwable t) {
                if (keyLogs > 0) { keyLogs--; Hook.log("period swap err " + t); }
              }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
              try {
                Object t = p.args != null && p.args.length > 0 ? p.args[0] : null;
                CodeComplete.onCommit(t == null ? null : t.toString());
              } catch (Throwable ignored) {}
            }
          });
          n++;
        } catch (Throwable t) {
          Hook.log("hook fail commitText " + t);
        }
      }
      Hook.log("hook installed: " + cls.getName() + ".commitText x" + n);
    } catch (Throwable t) {
      Hook.log("ic hook " + t);
    }
  }

  private static final java.util.Set<Class<?>> hookedIc = new java.util.HashSet<>();
  /** Last non-period text committed to the editor; the candidate Gboard types before the period. */
  private static String lastCommit;
  private static long lastCommitAt;

  /** Replace a committed period with the gloss; leaves every other commit untouched. */
  private static void swapPeriod(XC_MethodHook.MethodHookParam p) {
    if (!Hook.prefs.getBoolean(Prefs.PERIOD_COMMIT, true)) return;
    CharSequence text = (CharSequence) p.args[0];
    if (text == null) return;
    String s = text.toString();
    String trimmed = s.trim();
    long now = android.os.SystemClock.uptimeMillis();

    if (!PERIOD.equals(trimmed) && !"。".equals(trimmed)) {
      if (!s.isEmpty()) {
        lastCommit = s;
        lastCommitAt = now;
      }
      return;
    }

    String gloss = pendingGloss;
    if (gloss == null || gloss.isEmpty()) return;
    // Drop the CJK candidate Gboard commits just before the period; latin keystrokes stay.
    InputConnection ic = Hook.ims != null ? Hook.ims.getCurrentInputConnection() : null;
    int del = 0;
    if (lastCommit != null && now - lastCommitAt < 1000 && hasNonAscii(lastCommit)) {
      del = lastCommit.length();
      lastCommit = null;
    } else if (ic != null) {
      // Composing text may not pass through commitText; fall back to what is before the cursor.
      try {
        CharSequence before = ic.getTextBeforeCursor(8, 0);
        if (before != null) {
          int n = 0;
          for (int i = before.length() - 1; i >= 0 && n < 4 && before.charAt(i) > 0x7F; i--) n++;
          del = n;
        }
      } catch (Throwable ignored) {}
    }
    if (del > 0 && ic != null) {
      try { ic.deleteSurroundingText(del, 0); }
      catch (Throwable t) { Hook.log("period delete err " + t); }
    }
    p.args[0] = gloss;
    pendingGloss = null;
    Hook.log("period commit gloss → " + gloss);
  }

  private static boolean hasNonAscii(String s) {
    for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0x7F) return true;
    return false;
  }

  /** Hook {@code AbstractIme.ab(Lqey)}: the unified soft-key action entry. */
  private static void hookActionEntry(Class<?> imeCls) {
    Class<?> imeBase = null;
    for (Class<?> k = imeCls; k != null && k != Object.class; k = k.getSuperclass()) {
      if (k.getName().equals(ABSTRACT_IME)) { imeBase = k; break; }
    }
    if (imeBase == null) {
      // In case the class name resolves under the runtime class loader path, resolve by lookup.
      try { imeBase = XposedHelpers.findClass(ABSTRACT_IME, imeCls.getClassLoader()); }
      catch (Throwable t) { Hook.log("AbstractIme NOT found " + t); return; }
    }

    MethodHook abHook = new MethodHook(/*actionEntry=*/ true);
    for (java.lang.reflect.Method m : imeBase.getDeclaredMethods()) {
      if (!m.getName().equals("ab")) continue;
      Class<?>[] pt = m.getParameterTypes();
      if (pt.length != 1) continue;
      try {
        XposedBridge.hookMethod(m, abHook);
        Hook.log("hook installed: " + imeBase.getName() + ".ab (period commit)");
      } catch (Throwable t) {
        Hook.log("hook ab " + imeBase.getName() + " " + t);
      }
    }
  }

  /** Service-level hard-key fallback: {@code onKeyDown(int, KeyEvent)} / {@code onKeyUp}. */
  private static void hookServiceKey(Class<?> imeCls) {
    for (Class<?> k = imeCls; k != null && k != Object.class; k = k.getSuperclass()) {
      for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
        if (!m.getName().equals("onKeyDown") && !m.getName().equals("onKeyUp")) continue;
        Class<?>[] pt = m.getParameterTypes();
        if (pt.length != 2 || pt[0] != int.class || pt[1] != android.view.KeyEvent.class) continue;
        if (m.getReturnType() != boolean.class) continue;
        try {
          XposedBridge.hookMethod(m, new MethodHook(false));
          Hook.log("hook installed: " + k.getName() + "." + m.getName() + " (period fallback)");
        } catch (Throwable t) {
          Hook.log("hook period fallback " + k.getName() + "." + m.getName() + " " + t);
        }
      }
    }
  }

  private static Field field(Class<?> eventCls, String name) {
    try {
      Field f = eventCls.getDeclaredField(name);
      f.setAccessible(true);
      return f;
    } catch (Throwable t) { return null; }
  }

  private static Object readEvent(Object ev, Field f) {
    if (f == null || ev == null) return null;
    try { return f.get(ev); } catch (Throwable t) { return null; }
  }

  /** Shared pre-hook: decide whether to commit the pending gloss and consume the period. */
  private static boolean tryCommitPeriod(Object ev, boolean actionEntry) {
    if (!Hook.prefs.getBoolean(Prefs.PERIOD_COMMIT, true)) return false;
    String gloss = pendingGloss;
    if (gloss == null || gloss.isEmpty()) return false;

    boolean isPeriod;
    if (actionEntry) {
      if (ev == null) return false;
      if (fE == null || fD == null || fC == null) {
        Class<?> ec = ev.getClass();
        fE = field(ec, "e"); fD = field(ec, "d"); fC = field(ec, "c");
      }
      Object data = readEvent(ev, fE);
      Object action = readEvent(ev, fD);
      Object codeObj = readEvent(ev, fC);
      int code = codeObj instanceof Integer ? (Integer) codeObj : -1;
      String s = data == null ? "" : data.toString().trim();
      // period by typed character, code point, or the "." key code
      isPeriod = PERIOD.equals(s) || code == android.view.KeyEvent.KEYCODE_PERIOD;
      // action enum name: COMMIT / D / C / DECODE — accept commit-like text actions
      if (!isPeriod && action != null) {
        String an = action.toString();
        isPeriod = s.equals(PERIOD) && an.toUpperCase().contains("COMMIT");
      }
      if (!isPeriod) return false;
    } else {
      if (!(ev instanceof android.view.KeyEvent)) return false;
      android.view.KeyEvent ke = (android.view.KeyEvent) ev;
      if (ke.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
      CharSequence ch = ke.getCharacters();
      isPeriod = ke.getKeyCode() == android.view.KeyEvent.KEYCODE_PERIOD
          || (ch != null && ch.toString().trim().equals(PERIOD));
      if (!isPeriod) {
        if (keyLogs > 0) {
          keyLogs--;
          Hook.log("period skip key=" + ke.getKeyCode() + " chars=[" + ch + "]");
        }
        return false;
      }
    }

    InputConnection ic = Hook.ims != null ? Hook.ims.getCurrentInputConnection() : null;
    if (ic == null) return false;
    ic.commitText(gloss, 1);
    pendingGloss = null;
    Hook.log("period commit gloss → " + gloss);
    return true;
  }

  private static final class MethodHook extends XC_MethodHook {
    private final boolean actionEntry;

    MethodHook(boolean actionEntry) {
      this.actionEntry = actionEntry;
    }

    @Override protected void beforeHookedMethod(MethodHookParam p) {
      try {
        // onKeyDown/onKeyUp(int, KeyEvent) carry the event as the second argument; ab(Lqey) as the first.
        Object ev = p.args == null ? null : p.args[actionEntry ? 0 : 1];
        if (tryCommitPeriod(ev, actionEntry)) {
          if (actionEntry) {
            // AbstractIme.ab(Lqey) returns void: skip the original dispatch so "." isn't inserted.
            p.setResult(null);
          } else {
            p.setResult(true); // consume hard-key period
          }
        }
      } catch (Throwable t) {
        Hook.log("period commit err " + t);
      }
    }
  }

  /** Walk the IME view tree and refresh {@link #pendingGloss} from tagged candidate views. */
  private static long lastHarvest;

  static void harvest(View root) {
    long now = android.os.SystemClock.uptimeMillis();
    if (now - lastHarvest < 250) return;
    lastHarvest = now;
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
