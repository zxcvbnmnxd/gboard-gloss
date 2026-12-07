package io.github.ziyuw_plank.gboardgloss;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Picks which editors get the code-completion strip. MT Manager is on by default. */
public class AppPickerActivity extends Activity {
  static final class Ent {
    String pkg;
    String label;
    Drawable icon;
  }

  private final List<Ent> items = new ArrayList<>();
  private final Set<String> selected = new HashSet<>();
  private SharedPreferences sp;
  private ListView list;

  @SuppressWarnings("deprecation")
  @Override protected void onCreate(Bundle b) {
    com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this);
    super.onCreate(b);
    try {
      sp = getSharedPreferences(Prefs.NAME, MODE_WORLD_READABLE);
    } catch (SecurityException e) {
      sp = getSharedPreferences(Prefs.NAME, 0);
    }
    String raw = sp.getString(Prefs.COMPLETE_APPS, Prefs.DEFAULT_COMPLETE_APPS);
    if (raw == null) raw = Prefs.DEFAULT_COMPLETE_APPS;
    for (String s : raw.split(",")) {
      s = s.trim();
      if (!s.isEmpty()) selected.add(s);
    }
    setContentView(buildUi());
    loadApps();
  }

  private View buildUi() {
    float d = getResources().getDisplayMetrics().density;
    int pad = Math.round(20 * d);

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setFitsSystemWindows(true);

    TextView title = new TextView(this);
    title.setText("代码补全应用");
    title.setTextSize(22);
    title.setPadding(pad, pad, pad, Math.round(4 * d));
    root.addView(title, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    TextView hint = new TextView(this);
    hint.setText("勾选后，在这些应用里打字会显示 C++ 单词补全。默认已勾选 MT 管理器。");
    hint.setTextSize(13);
    hint.setPadding(pad, 0, pad, Math.round(8 * d));
    root.addView(hint, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    list = new ListView(this);
    list.setDividerHeight(0);
    list.setAdapter(new Adapter());
    root.addView(list, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

    Button done = new Button(this);
    done.setText("完成");
    done.setOnClickListener(v -> finish());
    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    blp.setMargins(pad, Math.round(8 * d), pad, pad);
    root.addView(done, blp);
    return root;
  }

  private void loadApps() {
    new Thread(() -> {
      PackageManager pm = getPackageManager();
      List<Ent> found = new ArrayList<>();
      for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
        Ent e = new Ent();
        e.pkg = ai.packageName;
        e.label = String.valueOf(ai.loadLabel(pm));
        found.add(e);
      }
      found.sort((a, b) -> {
        boolean sa = selected.contains(a.pkg), sb = selected.contains(b.pkg);
        if (sa != sb) return sa ? -1 : 1;
        return a.label.compareToIgnoreCase(b.label);
      });
      for (Ent e : found) {
        try { e.icon = pm.getApplicationIcon(e.pkg); } catch (Throwable ignored) {}
        items.add(e);
      }
      runOnUiThread(() -> ((BaseAdapter) list.getAdapter()).notifyDataSetChanged());
    }).start();
  }

  private void save() {
    StringBuilder sb = new StringBuilder();
    for (String p : selected) {
      if (sb.length() > 0) sb.append(',');
      sb.append(p);
    }
    sp.edit().putString(Prefs.COMPLETE_APPS, sb.toString()).apply();
  }

  private final class Adapter extends BaseAdapter {
    @Override public int getCount() { return items.size(); }
    @Override public Object getItem(int i) { return items.get(i); }
    @Override public long getItemId(int i) { return i; }

    @Override public View getView(int i, View convert, ViewGroup parent) {
      float d = getResources().getDisplayMetrics().density;
      LinearLayout row;
      if (convert instanceof LinearLayout) {
        row = (LinearLayout) convert;
      } else {
        row = new LinearLayout(AppPickerActivity.this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Math.round(16 * d), Math.round(8 * d), Math.round(16 * d), Math.round(8 * d));
        ImageView icon = new ImageView(AppPickerActivity.this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d));
        ilp.rightMargin = Math.round(12 * d);
        row.addView(icon, ilp);
        LinearLayout text = new LinearLayout(AppPickerActivity.this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(AppPickerActivity.this);
        name.setTextSize(16);
        TextView pkg = new TextView(AppPickerActivity.this);
        pkg.setTextSize(11);
        text.addView(name);
        text.addView(pkg);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        CheckBox box = new CheckBox(AppPickerActivity.this);
        box.setClickable(false);
        box.setFocusable(false);
        row.addView(box);
        row.setTag(new View[]{icon, name, pkg, box});
      }
      Ent e = items.get(i);
      View[] v = (View[]) row.getTag();
      ((ImageView) v[0]).setImageDrawable(e.icon);
      ((TextView) v[1]).setText(e.label);
      ((TextView) v[2]).setText(e.pkg);
      CheckBox box = (CheckBox) v[3];
      box.setChecked(selected.contains(e.pkg));
      row.setOnClickListener(x -> {
        if (selected.contains(e.pkg)) selected.remove(e.pkg); else selected.add(e.pkg);
        box.setChecked(selected.contains(e.pkg));
        save();
      });
      return row;
    }
  }
}
