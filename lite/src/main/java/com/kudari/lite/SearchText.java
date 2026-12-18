package com.kudari.lite;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Text rules for search, kept free of Android types so they can be tested on a computer:
 * reading "heb georgetown" as a place plus a town, forgiving typos ("whatabuger"), and matching
 * names that sound alike ("kwiktrip" for QuikTrip). Same rules as the main Kudari app.
 */
final class SearchText {
  private SearchText() {}

  /** One way to read a query: place somewhere in area. */
  static final class Split {
    final String place, area;
    final boolean explicit;

    Split(String place, String area, boolean explicit) {
      this.place = place;
      this.area = area;
      this.explicit = explicit;
    }

    @Override public String toString() {
      return place + " | " + area + (explicit ? " (explicit)" : "");
    }
  }

  /** Lower case letters and digits only: "H-E-B" and "heb" both become "heb". */
  static String normalize(String s) {
    StringBuilder sb = new StringBuilder(s.length());
    String low = s.toLowerCase(Locale.US);
    for (int i = 0; i < low.length(); i++) {
      char c = low.charAt(i);
      if (Character.isLetterOrDigit(c)) sb.append(c);
    }
    return sb.toString();
  }

  /**
   * The ways query could be "place + area", most likely first: "X in Y", "X near Y" and "X, Y",
   * then the last three, two or one words as the area. A trailing "TX" or "Texas" is dropped, and
   * a street address is left alone.
   */
  static ArrayList<Split> splits(String query) {
    ArrayList<Split> out = new ArrayList<Split>();
    String q = query.trim().replaceAll("\\s+", " ");
    if (q.length() < 4 || q.matches("^\\d+[A-Za-z]?\\s.*")) return out;
    java.util.regex.Matcher m = java.util.regex.Pattern
        .compile("^(.+?)\\s+(?:in|near|around|by)\\s+(.+)$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(q);
    if (m.matches()) add(out, m.group(1), m.group(2), true);
    int comma = q.indexOf(',');
    if (comma > 0) add(out, q.substring(0, comma), q.substring(comma + 1), true);
    String[] words = q.replace(',', ' ').trim().split(" +");
    for (int k = Math.min(3, words.length - 1); k >= 1; k--) {
      StringBuilder place = new StringBuilder(), area = new StringBuilder();
      for (int i = 0; i < words.length; i++) {
        StringBuilder sb = i < words.length - k ? place : area;
        if (sb.length() > 0) sb.append(' ');
        sb.append(words[i]);
      }
      add(out, place.toString(), area.toString(), false);
    }
    return out;
  }

  private static void add(ArrayList<Split> out, String place, String area, boolean explicit) {
    place = place.trim();
    while (place.endsWith(",")) place = place.substring(0, place.length() - 1).trim();
    ArrayList<String> words = new ArrayList<String>();
    for (String w : area.replace(',', ' ').trim().split(" +")) if (w.length() > 0) words.add(w);
    while (!words.isEmpty()) {
      String last = words.get(words.size() - 1).toLowerCase(Locale.US).replace(".", "");
      if (last.equals("tx") || last.equals("texas")) words.remove(words.size() - 1);
      else break;
    }
    StringBuilder a = new StringBuilder();
    for (String w : words) {
      if (a.length() > 0) a.append(' ');
      a.append(w);
    }
    String areaText = a.toString();
    if (normalize(place).length() < 2 || normalize(areaText).length() < 3) return;
    for (Split s : out) if (s.place.equalsIgnoreCase(place) && s.area.equalsIgnoreCase(areaText)) return;
    out.add(new Split(place, areaText, explicit));
  }

  private static final String[][] ABBREVIATIONS = {
      {"st", "street"}, {"rd", "road"}, {"dr", "drive"}, {"ave", "avenue"}, {"av", "avenue"},
      {"blvd", "boulevard"}, {"hwy", "highway"}, {"ln", "lane"}, {"pkwy", "parkway"}, {"ct", "court"},
      {"cir", "circle"}, {"trl", "trail"}, {"pl", "place"}, {"fwy", "freeway"}, {"expy", "expressway"}};

  /** "main st" -> "main street", so short street words match the names on the map. */
  static String expandAbbreviations(String place) {
    String[] words = place.trim().split(" +");
    StringBuilder sb = new StringBuilder();
    for (String w : words) {
      String low = w.toLowerCase(Locale.US).replace(".", "");
      String out = w;
      for (String[] a : ABBREVIATIONS) if (a[0].equals(low)) out = a[1];
      if (sb.length() > 0) sb.append(' ');
      sb.append(out);
    }
    return sb.toString();
  }

  /** True when the query ends in a street word ("main st", "hero way"), so streets come first. */
  static boolean looksLikeStreet(String place) {
    String last = expandAbbreviations(place).toLowerCase(Locale.US);
    last = last.substring(last.lastIndexOf(' ') + 1);
    for (String[] a : ABBREVIATIONS) if (a[1].equals(last)) return true;
    return last.equals("way");
  }

  private static final Object[][] CATEGORIES = {
      {"gas", new int[] {10}}, {"fuel", new int[] {10}}, {"gasstation", new int[] {10}},
      {"ev", new int[] {11}}, {"charging", new int[] {11}}, {"charger", new int[] {11}},
      {"food", new int[] {12, 13, 14}}, {"restaurant", new int[] {12}}, {"restaurants", new int[] {12}},
      {"fastfood", new int[] {13}}, {"coffee", new int[] {14}}, {"cafe", new int[] {14}},
      {"bar", new int[] {15}}, {"bars", new int[] {15}}, {"grocery", new int[] {16}},
      {"groceries", new int[] {16}}, {"supermarket", new int[] {16}}, {"convenience", new int[] {17}},
      {"store", new int[] {16, 17, 18, 19}}, {"shopping", new int[] {16, 17, 18, 19}},
      {"hardware", new int[] {19}}, {"pharmacy", new int[] {20}}, {"hospital", new int[] {21}},
      {"police", new int[] {22}}, {"firestation", new int[] {23}}, {"bank", new int[] {24}},
      {"atm", new int[] {24}}, {"postoffice", new int[] {25}}, {"hotel", new int[] {26}},
      {"motel", new int[] {26}}, {"park", new int[] {28}}, {"parks", new int[] {28}},
      {"school", new int[] {29}}, {"church", new int[] {30}}, {"parking", new int[] {31}},
      {"carwash", new int[] {32}}, {"mechanic", new int[] {32}}, {"carservice", new int[] {32}},
      {"movies", new int[] {33}}, {"cinema", new int[] {33}}, {"theater", new int[] {33}},
      {"airport", new int[] {34}}, {"library", new int[] {35}}};

  /** Place kinds meant by a category word ("gas", "food", "pharmacy"), or null for a name. */
  static int[] kindsFor(String place) {
    String q = normalize(place);
    for (Object[] c : CATEGORIES) if (c[0].equals(q)) return (int[]) c[1];
    return null;
  }

  static boolean contains(int[] kinds, int kind) {
    if (kinds == null) return false;
    for (int k : kinds) if (k == kind) return true;
    return false;
  }

  /** True when a town called candidate is the area typed (small typos allowed in longer names). */
  static boolean areaNameMatches(String typed, String candidate) {
    String t = normalize(typed), c = normalize(candidate);
    if (t.length() == 0 || c.length() == 0) return false;
    if (t.equals(c)) return true;
    if (t.length() < 5) return false;
    return distance(t, c) <= (t.length() <= 8 ? 1 : 2);
  }

  /** Typos allowed for a normalized query of this many characters. */
  static int allowedTypos(int length) {
    return length <= 3 ? 0 : length <= 6 ? 1 : length <= 10 ? 2 : 3;
  }

  /**
   * How well a normalized candidate name matches a normalized query, from 0 (no match) to 1
   * (exact): starts-with and contains first, then typos, then sounds-alike.
   */
  static double score(String q, String c) {
    return score(q, c, soundKey(q), soundKey(c));
  }

  private static final String[][] SOUND_RULES = {
      {"ph", "f"}, {"gh", "g"}, {"ck", "k"}, {"qu", "kw"}, {"q", "k"}, {"x", "ks"}, {"wh", "w"},
      {"kn", "n"}, {"wr", "r"}, {"dge", "j"}, {"ce", "se"}, {"ci", "si"}, {"cy", "sy"}, {"c", "k"},
      {"z", "s"}, {"v", "f"}};

  /** A rough "sounds like" key: alike-sounding letters merged, vowels after the first dropped. */
  static String soundKey(String normalized) {
    if (normalized.length() == 0) return "";
    String s = normalized;
    for (String[] r : SOUND_RULES) s = s.replace(r[0], r[1]);
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (i > 0 && "aeiouyhw".indexOf(ch) >= 0) continue;
      if (sb.length() > 0 && sb.charAt(sb.length() - 1) == ch) continue;
      sb.append(ch);
    }
    return sb.toString();
  }

  /**
   * How well a place called name fits what was typed: 0 when the name is it or starts with it as
   * whole words ("H-E-B", "H-E-B Pharmacy" for "heb"), 1 for any other close match (typos,
   * sounds-alike, "Hebron Church"), -1 when it doesn't fit.
   */
  static int matchTier(String place, String name) {
    if (name == null) return -1;
    String q = normalize(place);
    return tier(q, soundKey(q), new NameInfo(name));
  }

  /** A name prepared once for repeated matching: normalized, its sound key and its word ends. */
  static final class NameInfo {
    final String norm, sound;
    final int[] wordEnds; // lengths of norm after each word

    NameInfo(String name) {
      norm = normalize(name);
      sound = soundKey(norm);
      String low = name.toLowerCase(Locale.US);
      int[] ends = new int[8];
      int n = 0, len = 0;
      boolean inWord = false;
      for (int i = 0; i < low.length(); i++) {
        boolean ch = Character.isLetterOrDigit(low.charAt(i));
        if (ch) len++;
        if (inWord && !ch && n < ends.length) ends[n++] = len;
        inWord = ch;
      }
      if (inWord && n < ends.length) ends[n++] = len;
      wordEnds = java.util.Arrays.copyOf(ends, n);
    }
  }

  /** {@link #matchTier} for a prepared name and query (qNorm normalized, qSound its sound key). */
  static int tier(String qNorm, String qSound, NameInfo n) {
    if (qNorm.length() == 0) return -1;
    // Whole words anywhere in the name: "taco bell" in "Taco Bell Cantina", "heb" in "Hutto H-E-B".
    for (int w = -1; w < n.wordEnds.length; w++) {
      int start = w < 0 ? 0 : n.wordEnds[w];
      if (!n.norm.startsWith(qNorm, start)) continue;
      for (int e : n.wordEnds) if (e == start + qNorm.length()) return 0;
    }
    return score(qNorm, n.norm, qSound, n.sound) > 0 ? 1 : -1;
  }

  /** {@link #score} with sound keys worked out ahead. */
  static double score(String q, String c, String qSound, String cSound) {
    if (q.length() == 0 || c.length() == 0) return 0;
    if (c.equals(q)) return 1;
    if (c.startsWith(q)) return 0.95;
    if (c.contains(q)) return 0.85;
    int allowed = allowedTypos(q.length());
    if (allowed == 0) return 0;
    int best = prefixDistance(q, c, allowed);
    if (best <= allowed) return 0.8 - 0.15 * best;
    if (q.length() < 4 || qSound.length() < 3 || cSound.length() < qSound.length() - 1) return 0;
    if (cSound.startsWith(qSound)) return 0.55;
    if (qSound.length() < 6) return 0;
    return prefixDistance(qSound, cSound, 1) <= 1 ? 0.45 : 0;
  }

  /**
   * The smallest typo distance between q and the start of c (cut to q's length, give or take
   * allowed letters) or all of c, worked out in one pass.
   */
  static int prefixDistance(String q, String c, int allowed) {
    int n = q.length(), m = Math.min(c.length(), n + allowed);
    int[] prev2 = new int[m + 1], prev = new int[m + 1], cur = new int[m + 1];
    for (int j = 0; j <= m; j++) prev[j] = j;
    for (int i = 1; i <= n; i++) {
      cur[0] = i;
      char qa = q.charAt(i - 1);
      for (int j = 1; j <= m; j++) {
        char cb = c.charAt(j - 1);
        int v = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + (qa == cb ? 0 : 1));
        if (i > 1 && j > 1 && qa == c.charAt(j - 2) && q.charAt(i - 2) == cb) v = Math.min(v, prev2[j - 2] + 1);
        cur[j] = v;
      }
      int[] t = prev2;
      prev2 = prev;
      prev = cur;
      cur = t;
    }
    int best = Integer.MAX_VALUE;
    for (int j = Math.max(1, n - allowed); j <= m; j++) best = Math.min(best, prev[j]);
    return best;
  }

  /** Optimal string alignment distance: insertions, deletions, substitutions and adjacent swaps. */
  static int distance(String a, String b) {
    if (a.equals(b)) return 0;
    if (a.length() == 0) return b.length();
    if (b.length() == 0) return a.length();
    int[][] d = new int[a.length() + 1][b.length() + 1];
    for (int i = 0; i <= a.length(); i++) d[i][0] = i;
    for (int j = 0; j <= b.length(); j++) d[0][j] = j;
    for (int i = 1; i <= a.length(); i++) {
      for (int j = 1; j <= b.length(); j++) {
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        int v = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
        if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
          v = Math.min(v, d[i - 2][j - 2] + 1);
        }
        d[i][j] = v;
      }
    }
    return d[a.length()][b.length()];
  }
}
