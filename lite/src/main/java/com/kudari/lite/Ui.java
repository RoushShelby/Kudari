package com.kudari.lite;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The app's look: colours and small builders for cards, buttons and labels. Plain views only. */
final class Ui {
  static final int BG = 0xFF0E1116;
  static final int CARD = 0xFF171C23;
  static final int CARD_LINE = 0xFF252C35;
  static final int RAISED = 0xFF212831;
  static final int TEXT = 0xFFF2F4F7;
  static final int TEXT2 = 0xFF9AA3AE;
  static final int TEXT3 = 0xFF66707C;
  static final int ACCENT = 0xFFFF7A2F;
  static final int ACCENT_DARK = 0xFFC9541A;
  static final int GOOD = 0xFF35C46A;
  static final int BAD = 0xFFFF4A3D;
  static final int BLUE = 0xFF2FB8FF;

  private final Context c;
  private final float density;

  Ui(Context c) {
    this.c = c;
    density = c.getResources().getDisplayMetrics().density;
  }

  int dp(float v) {
    return Math.round(v * density);
  }

  static Typeface light() {
    return Typeface.create("sans-serif-light", Typeface.NORMAL);
  }

  static Typeface medium() {
    // sans-serif-medium exists from Android 5; older phones fall back to bold.
    return android.os.Build.VERSION.SDK_INT >= 21 ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT_BOLD;
  }

  GradientDrawable round(int color, float radiusDp, int strokeColor) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(radiusDp));
    if (strokeColor != 0) g.setStroke(Math.max(1, dp(1)), strokeColor);
    return g;
  }

  /** A background that darkens while pressed. */
  Drawable pressable(int color, int pressed, float radiusDp, int strokeColor) {
    StateListDrawable s = new StateListDrawable();
    s.addState(new int[] {android.R.attr.state_pressed}, round(pressed, radiusDp, strokeColor));
    s.addState(new int[] {-android.R.attr.state_enabled}, round(RAISED, radiusDp, strokeColor));
    s.addState(new int[0], round(color, radiusDp, strokeColor));
    return s;
  }

  TextView text(float sp, int color, boolean bold) {
    TextView t = new TextView(c);
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    t.setTextColor(color);
    if (bold) t.setTypeface(medium());
    return t;
  }

  /** A rounded card with padding, filled top to bottom. */
  LinearLayout card() {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.VERTICAL);
    l.setBackgroundDrawable(round(CARD, 16, CARD_LINE));
    l.setPadding(dp(16), dp(12), dp(16), dp(12));
    return l;
  }

  LinearLayout.LayoutParams cardParams(int topDp) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    p.topMargin = dp(topDp);
    return p;
  }

  /** A full-width rounded button: primary is filled with the accent colour. */
  TextView button(String label, boolean primary) {
    TextView b = text(17, primary ? 0xFF1A0E06 : TEXT, true);
    b.setText(label);
    b.setGravity(Gravity.CENTER);
    b.setPadding(dp(16), dp(12), dp(16), dp(12));
    b.setClickable(true);
    b.setFocusable(true);
    b.setBackgroundDrawable(primary ? pressable(ACCENT, ACCENT_DARK, 26, 0) : pressable(RAISED, CARD_LINE, 26, CARD_LINE));
    return b;
  }

  void setButtonColor(TextView b, int color, int pressed, int textColor) {
    b.setBackgroundDrawable(pressable(color, pressed, 26, 0));
    b.setTextColor(textColor);
  }

  /** Round map button, for zoom and follow. */
  TextView roundButton(String label) {
    TextView b = text(22, TEXT, true);
    b.setText(label);
    b.setGravity(Gravity.CENTER);
    b.setClickable(true);
    b.setBackgroundDrawable(pressable(0xF2212831, CARD_LINE, 24, 0xFF333C47));
    return b;
  }

  /** Small uppercase label over a value. */
  TextView caption(String s) {
    TextView t = text(12, TEXT2, false);
    t.setText(s.toUpperCase(java.util.Locale.US));
    return t;
  }

  /** A label and a large value stacked; returns the value view. */
  TextView stat(LinearLayout parent, String label, float weight) {
    LinearLayout box = new LinearLayout(c);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(0, dp(6), 0, dp(6));
    TextView l = text(12, TEXT2, false);
    l.setText(label);
    TextView v = text(22, TEXT, true);
    box.addView(l);
    box.addView(v);
    parent.addView(box, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight));
    return v;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  View divider() {
    View v = new View(c);
    v.setBackgroundColor(CARD_LINE);
    v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
    return v;
  }

  View space(int dpH) {
    View v = new View(c);
    v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(dpH)));
    return v;
  }
}
