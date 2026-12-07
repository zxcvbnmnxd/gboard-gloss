package io.github.ziyuw_plank.gboardgloss;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.Bundle;

import java.util.HashSet;
import java.util.Set;

/**
 * Keeps a personal word list of the identifiers the user actually typed in the
 * selected editors. No completion UI is drawn; the collected words live in the
 * module's preferences (via {@link MtProvider}).
 */
final class CodeComplete {
  private static final Set<String> recent = new HashSet<>();

  private CodeComplete() {}

  /** Called after every commitText with the committed text. */
  static void onCommit(String text) {
    if (text == null || !Hook.prefs.getBoolean(Prefs.COMPLETE, true)) return;
    if (!selectedEditor()) return;
    String w = text.trim();
    if (w.length() < 2 || w.length() > 40) return;
    for (int i = 0; i < w.length(); i++) {
      char c = w.charAt(i);
      boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
          || (c >= '0' && c <= '9') || c == '_';
      if (!ok) return;
    }
    if (!recent.add(w)) return;
    if (recent.size() > 200) recent.clear();
    send(w);
  }

  private static boolean selectedEditor() {
    android.view.inputmethod.EditorInfo ei =
        Hook.ims == null ? null : Hook.ims.getCurrentInputEditorInfo();
    String pkg = ei == null ? null : ei.packageName;
    if (pkg == null) return false;
    String raw = Hook.prefs.getString(Prefs.COMPLETE_APPS, Prefs.DEFAULT_COMPLETE_APPS);
    if (raw == null) raw = Prefs.DEFAULT_COMPLETE_APPS;
    for (String s : raw.split(",")) if (pkg.equals(s.trim())) return true;
    return false;
  }

  private static void send(String word) {
    final android.content.Context ctx =
        Hook.ims == null ? null : Hook.ims.getApplicationContext();
    if (ctx == null) return;
    new Thread(() -> {
      try {
        Bundle ex = new Bundle();
        ex.putString("word", word);
        ctx.getContentResolver().call(
            Uri.parse("content://" + MtProvider.AUTH), MtProvider.M_LEARN, word, ex);
      } catch (Throwable ignored) {}
    }, "gloss-learn").start();
  }
}
