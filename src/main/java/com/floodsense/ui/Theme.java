package com.floodsense.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.font.TextAttribute;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Design tokens from the web app's Tailwind config and globals.css, for light and dark themes. */
public final class Theme {
  private Theme() {}

  public static boolean dark;

  // ---------- Tailwind palette ----------
  private static final Map<String, Color> TW = new HashMap<>();

  static {
    String[][] fam = {
      {"slate", "f8fafc f1f5f9 e2e8f0 cbd5e1 94a3b8 64748b 475569 334155 1e293b 0f172a 020617"},
      {"blue", "eff6ff dbeafe bfdbfe 93c5fd 60a5fa 3b82f6 2563eb 1d4ed8 1e40af 1e3a8a 172554"},
      {"emerald", "ecfdf5 d1fae5 a7f3d0 6ee7b7 34d399 10b981 059669 047857 065f46 064e3b 022c22"},
      {"amber", "fffbeb fef3c7 fde68a fcd34d fbbf24 f59e0b d97706 b45309 92400e 78350f 451a03"},
      {"rose", "fff1f2 ffe4e6 fecdd3 fda4af fb7185 f43f5e e11d48 be123c 9f1239 881337 4c0519"},
      {"orange", "fff7ed ffedd5 fed7aa fdba74 fb923c f97316 ea580c c2410c 9a3412 7c2d12 431407"},
      {"sky", "f0f9ff e0f2fe bae6fd 7dd3fc 38bdf8 0ea5e9 0284c7 0369a1 075985 0c4a6e 082f49"},
      {"indigo", "eef2ff e0e7ff c7d2fe a5b4fc 818cf8 6366f1 4f46e5 4338ca 3730a3 312e81 1e1b4b"},
      {"yellow", "fefce8 fef9c3 fef08a fde047 facc15 eab308 ca8a04 a16207 854d0e 713f12 422006"},
      {"red", "fef2f2 fee2e2 fecaca fca5a5 f87171 ef4444 dc2626 b91c1c 991b1b 7f1d1d 450a0a"},
      {"green", "f0fdf4 dcfce7 bbf7d0 86efac 4ade80 22c55e 16a34a 15803d 166534 14532d 052e16"},
      {"violet", "f5f3ff ede9fe ddd6fe c4b5fd a78bfa 8b5cf6 7c3aed 6d28d9 5b21b6 4c1d95 2e1065"},
    };
    int[] steps = {50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 950};
    for (String[] f : fam) {
      String[] v = f[1].split(" ");
      for (int i = 0; i < v.length; i++) TW.put(f[0] + "-" + steps[i], hex(v[i]));
    }
  }

  public static Color tw(String name) {
    Color c = TW.get(name);
    if (c == null) throw new IllegalArgumentException(name);
    return c;
  }

  public static Color hex(String h) {
    h = h.startsWith("#") ? h.substring(1) : h;
    if (h.length() == 8) return new Color(Integer.parseInt(h.substring(0, 6), 16) | (Integer.parseInt(h.substring(6), 16) << 24), true);
    return new Color(Integer.parseInt(h, 16));
  }

  public static Color alpha(Color c, double a) {
    return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(a * 255));
  }

  /** Pick light or dark. */
  public static Color ld(String light, String darkHex) {
    return hex(dark ? darkHex : light);
  }

  public static Color ld(Color light, Color darkC) {
    return dark ? darkC : light;
  }

  // ---------- semantic tokens ----------
  public static Color bg() { return ld("#f6f8fb", "#0b1424"); }
  public static Color text() { return ld("#142239", "#e2e8f0"); }
  public static Color heading() { return ld("#15253a", "#f1f5f9"); }
  public static Color panel() { return ld("#ffffff", "#121e31"); }
  public static Color panelBorder() { return ld("#e7edf5", "#22324a"); }
  public static Color muted() { return ld("#78869a", "#94a3b8"); }
  public static Color body() { return ld("#435169", "#cbd5e1"); }
  public static Color field() { return ld("#ffffff", "#0f1a2b"); }
  public static Color fieldBorder() { return ld("#dfe7f0", "#2e405c"); }
  public static Color fieldText() { return ld("#334155", "#e2e8f0"); }
  public static Color fieldLabel() { return ld("#475569", "#a9b8cc"); }
  public static Color primary() { return ld("#215de5", "#2f6bf0"); }
  public static Color primaryHover() { return ld("#154bc3", "#3d78f5"); }
  public static Color secondary() { return ld("#ffffff", "#16243a"); }
  public static Color secondaryHover() { return ld("#f8fafc", "#1b2c46"); }
  public static Color secondaryText() { return ld("#435169", "#cbd5e1"); }
  public static Color kicker() { return ld("#2563eb", "#8ab6ff"); }
  public static Color subtle() { return ld("#f8fafc", "#0f1a2b"); }
  public static Color subtleBorder() { return ld("#edf2f7", "#22324a"); }
  public static Color divider() { return ld("#eef2f7", "#1f2e45"); }
  public static Color header() { return ld("#fffffff2", "#0e1829f2"); }
  public static Color headerBorder() { return ld("#e8edf4", "#1f2e45"); }
  public static Color focus() { return hex("#93b6fb"); }
  public static Color link() { return ld("#1d4ed8", "#8ab6ff"); }
  public static Color track() { return ld("#edf2f7", "#22324a"); }
  public static Color sidebar() { return hex("#101d30"); }

  /** status-pill colours: [background, text]. */
  public static Color[] status(String s) {
    return switch (s) {
      case "low" -> new Color[] {ld("#ecfdf5", "#0b3b2e"), ld("#047857", "#6ee7b7")};
      case "watch" -> new Color[] {ld("#fffbeb", "#3d2a07"), ld("#b45309", "#fcd34d")};
      case "high" -> new Color[] {ld("#fff1f2", "#3f1020"), ld("#be123c", "#fda4af")};
      default -> new Color[] {ld("#f1f5f9", "#1e293b"), ld("#334155", "#cbd5e1")};
    };
  }

  public static Color severity(String s) {
    return switch (s) {
      case "low" -> hex("#047857");
      case "watch" -> hex("#f59e0b");
      case "high" -> hex("#e11d48");
      default -> hex("#64748b");
    };
  }

  /** Alert level styles: [bg, border, text, dot]. */
  public static Color[] alertStyle(String level) {
    String f = switch (level) {
      case "advisory" -> "sky";
      case "watch" -> "amber";
      case "warning" -> "orange";
      case "severe" -> "rose";
      default -> "emerald";
    };
    if (dark)
      return new Color[] {alpha(tw(f + "-500"), 0.12), alpha(tw(f + "-400"), 0.3), tw(f + "-200"), tw(f + "-500")};
    return new Color[] {tw(f + "-50"), tw(f + "-200"), tw(f + "-900"), tw(f + "-500")};
  }

  // ---------- fonts ----------
  private static final Set<String> FAMILIES = new HashSet<>();
  private static final Map<String, Font> LOADED = new HashMap<>();
  private static final Map<String, Font> CACHE = new HashMap<>();
  /** Family used for Kannada / Hindi text, or null for English. */
  public static String scriptFamily;

  static {
    for (String f : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) FAMILIES.add(f);
    for (String n : new String[] {"DMSans-Regular", "DMSans-Medium", "DMSans-SemiBold", "DMSans-Bold", "Manrope-Bold", "Manrope-ExtraBold"}) {
      try (InputStream in = Theme.class.getResourceAsStream("/com/floodsense/fonts/" + n + ".ttf")) {
        if (in != null) LOADED.put(n, Font.createFont(Font.TRUETYPE_FONT, in));
      } catch (Exception ignored) {
        // optional bundled fonts
      }
    }
  }

  /** Body font. weight: 400, 500, 600, 700, 800. */
  public static Font font(float size, int weight) {
    return make(false, size, weight, 0);
  }

  public static Font heading(float size, int weight) {
    return make(true, size, weight, 0);
  }

  /** Uppercase label font with tracking in em. */
  public static Font tracked(float size, int weight, double trackingEm) {
    return make(false, size, weight, trackingEm);
  }

  private static Font make(boolean head, float size, int weight, double tracking) {
    String key = head + ":" + size + ":" + weight + ":" + tracking + ":" + scriptFamily;
    Font f = CACHE.get(key);
    if (f != null) return f;
    Font base;
    if (scriptFamily != null) {
      // Kannada and Devanagari need a font with those glyphs.
      base = new Font(FAMILIES.contains(scriptFamily) ? scriptFamily : Font.SANS_SERIF, weight >= 600 ? Font.BOLD : Font.PLAIN, 1);
    } else if (head) {
      String n = weight >= 800 ? "Manrope-ExtraBold" : "Manrope-Bold";
      base = LOADED.containsKey(n) ? LOADED.get(n)
          : new Font(weight >= 800 ? "AvenirNext-Bold" : weight >= 700 ? "AvenirNext-DemiBold" : "AvenirNext-Medium", Font.PLAIN, 1);
    } else {
      String n = weight >= 700 ? "DMSans-Bold" : weight >= 600 ? "DMSans-SemiBold" : weight >= 500 ? "DMSans-Medium" : "DMSans-Regular";
      base = LOADED.containsKey(n) ? LOADED.get(n)
          : new Font(weight >= 700 ? "HelveticaNeue-Bold" : weight >= 500 ? "HelveticaNeue-Medium" : "HelveticaNeue", Font.PLAIN, 1);
    }
    Map<TextAttribute, Object> attrs = new HashMap<>();
    attrs.put(TextAttribute.SIZE, size);
    if (tracking != 0) attrs.put(TextAttribute.TRACKING, (float) tracking);
    if (head && scriptFamily == null) attrs.put(TextAttribute.TRACKING, -0.02f);
    f = base.deriveFont(attrs);
    CACHE.put(key, f);
    return f;
  }

  public static void setLanguage(String lang) {
    scriptFamily = switch (lang) {
      case "kn" -> pick("Kannada Sangam MN", "Kannada MN", "Noto Sans Kannada");
      case "hi" -> pick("Kohinoor Devanagari", "Devanagari Sangam MN", "ITF Devanagari");
      default -> null;
    };
    CACHE.clear();
  }

  private static String pick(String... names) {
    for (String n : names) if (FAMILIES.contains(n)) return n;
    return Font.SANS_SERIF;
  }
}
