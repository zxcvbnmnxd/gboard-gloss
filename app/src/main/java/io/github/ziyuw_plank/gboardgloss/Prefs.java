package io.github.ziyuw_plank.gboardgloss;
public final class Prefs {
  public static final String NAME = "gloss";
  public static final String ENABLED = "enabled";
  public static final String LANG = "lang";
  public static final String SIZE = "size";
  public static final String BANNER = "banner";
  public static final String DEBUG = "debug";
  /** Optional online translate when offline miss (default off). */
  public static final String ONLINE = "online";
  /** User-imported glossary TSV body (exact matches). */
  public static final String USER_GLOSSARY = "user_glossary";
  /** On-device NMT for phrases (default on; needs downloaded models). */
  public static final String MT = "mt";
  public static final String WIFI_ONLY = "wifi_only";
  public static final String MT_STATUS = "mt_status";
  public static final String MT_STATUS_AT = "mt_status_at";
  /** Pressing the period key commits the pending candidate's gloss (translation). */
  public static final String PERIOD_COMMIT = "period_commit";
  /** Show a hide-keyboard button at the right end of the Gboard access-point strip. */
  public static final String HIDE_BUTTON = "hide_button";
  /** Horizontal offset (dp) of the hide button from the right edge of the access-point strip. */
  public static final String HIDE_BUTTON_OFFSET = "hide_button_offset";
  /** Word-level C++ completion strip for the editors listed in COMPLETE_APPS. */
  public static final String COMPLETE = "complete";
  /** Comma-separated package names that get code completion. */
  public static final String COMPLETE_APPS = "complete_apps";
  /** Only show completions while the keyboard subtype is English. */
  public static final String COMPLETE_EN_ONLY = "complete_en_only_v2";
  /** Personal word list: "word\tcount" lines of identifiers committed in the selected editors. */
  public static final String LEARNED_WORDS = "learned_words";
  /** Hide Gboard's clipboard suggestion strip. */
  public static final String CLIPBOARD_HIDE = "clipboard_hide";
  /** Lay the clipboard suggestion strip out vertically. */
  public static final String CLIPBOARD_VERTICAL = "clipboard_vertical";
  /** Show the clipboard panel as one column instead of a grid. */
  public static final String CLIPBOARD_ONE_COLUMN = "clipboard_one_column";
  public static final String DEFAULT_COMPLETE_APPS = "bin.mt.plus";
}
