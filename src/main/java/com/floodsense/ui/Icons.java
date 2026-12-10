package com.floodsense.ui;

import com.floodsense.core.Json;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.Icon;

/** Lucide icons (same SVG geometry as lucide-react) drawn as vector strokes. */
public final class Icons {
  private Icons() {}

  private static Map<String, Object> markup;
  private static final Map<String, List<Shape>> SHAPES = new HashMap<>();

  private static synchronized List<Shape> shapes(String name) {
    if (markup == null) {
      try (InputStream in = Icons.class.getResourceAsStream("/com/floodsense/icons.json")) {
        markup = Json.obj(Json.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
      } catch (Exception e) {
        markup = new HashMap<>();
      }
    }
    return SHAPES.computeIfAbsent(name, n -> parse(String.valueOf(markup.getOrDefault(n, ""))));
  }

  private static final Pattern EL = Pattern.compile("<(path|circle|rect|line|polyline|polygon|ellipse)([^>]*)>");
  private static final Pattern AT = Pattern.compile("([a-z0-9-]+)=\"([^\"]*)\"");

  private static List<Shape> parse(String svg) {
    List<Shape> out = new ArrayList<>();
    Matcher m = EL.matcher(svg);
    while (m.find()) {
      Map<String, String> a = new HashMap<>();
      Matcher am = AT.matcher(m.group(2));
      while (am.find()) a.put(am.group(1), am.group(2));
      try {
        switch (m.group(1)) {
          case "path" -> out.add(path(a.get("d")));
          case "circle" -> {
            double cx = d(a, "cx"), cy = d(a, "cy"), r = d(a, "r");
            out.add(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
          }
          case "ellipse" -> {
            double cx = d(a, "cx"), cy = d(a, "cy"), rx = d(a, "rx"), ry = d(a, "ry");
            out.add(new Ellipse2D.Double(cx - rx, cy - ry, 2 * rx, 2 * ry));
          }
          case "rect" -> {
            double rx = a.containsKey("rx") ? d(a, "rx") : 0;
            out.add(new RoundRectangle2D.Double(d(a, "x"), d(a, "y"), d(a, "width"), d(a, "height"), rx * 2, (a.containsKey("ry") ? d(a, "ry") : rx) * 2));
          }
          case "line" -> out.add(new Line2D.Double(d(a, "x1"), d(a, "y1"), d(a, "x2"), d(a, "y2")));
          default -> {
            String[] p = a.get("points").trim().split("[\\s,]+");
            Path2D.Double path = new Path2D.Double();
            for (int i = 0; i + 1 < p.length; i += 2) {
              if (i == 0) path.moveTo(Double.parseDouble(p[i]), Double.parseDouble(p[i + 1]));
              else path.lineTo(Double.parseDouble(p[i]), Double.parseDouble(p[i + 1]));
            }
            if (m.group(1).equals("polygon")) path.closePath();
            out.add(path);
          }
        }
      } catch (Exception ignored) {
        // skip malformed element
      }
    }
    return out;
  }

  private static double d(Map<String, String> a, String k) {
    String v = a.get(k);
    return v == null ? 0 : Double.parseDouble(v);
  }

  private static final Pattern TOK = Pattern.compile("[a-zA-Z]|-?(?:\\d*\\.\\d+|\\d+\\.?)(?:e-?\\d+)?");

  static Path2D path(String d) {
    List<String> t = new ArrayList<>();
    Matcher m = TOK.matcher(d);
    while (m.find()) t.add(m.group());
    Path2D.Double p = new Path2D.Double();
    int i = 0;
    char cmd = 'M';
    double x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0;
    char prev = 0;
    while (i < t.size()) {
      String s = t.get(i);
      if (Character.isLetter(s.charAt(0))) {
        cmd = s.charAt(0);
        i++;
        if (cmd == 'Z' || cmd == 'z') {
          p.closePath();
          x = sx;
          y = sy;
          prev = cmd;
          continue;
        }
      }
      boolean rel = Character.isLowerCase(cmd);
      double ox = rel ? x : 0, oy = rel ? y : 0;
      switch (Character.toUpperCase(cmd)) {
        case 'M' -> {
          x = ox + n(t, i++);
          y = oy + n(t, i++);
          p.moveTo(x, y);
          sx = x;
          sy = y;
          cmd = rel ? 'l' : 'L';
        }
        case 'L' -> {
          x = ox + n(t, i++);
          y = oy + n(t, i++);
          p.lineTo(x, y);
        }
        case 'H' -> {
          x = ox + n(t, i++);
          p.lineTo(x, y);
        }
        case 'V' -> {
          y = oy + n(t, i++);
          p.lineTo(x, y);
        }
        case 'C' -> {
          double x1 = ox + n(t, i++), y1 = oy + n(t, i++);
          cx = ox + n(t, i++);
          cy = oy + n(t, i++);
          x = ox + n(t, i++);
          y = oy + n(t, i++);
          p.curveTo(x1, y1, cx, cy, x, y);
        }
        case 'S' -> {
          boolean sm = "CcSs".indexOf(prev) >= 0;
          double x1 = sm ? 2 * x - cx : x, y1 = sm ? 2 * y - cy : y;
          cx = ox + n(t, i++);
          cy = oy + n(t, i++);
          x = ox + n(t, i++);
          y = oy + n(t, i++);
          p.curveTo(x1, y1, cx, cy, x, y);
        }
        case 'Q' -> {
          cx = ox + n(t, i++);
          cy = oy + n(t, i++);
          x = ox + n(t, i++);
          y = oy + n(t, i++);
          p.quadTo(cx, cy, x, y);
        }
        case 'T' -> {
          boolean sm = "QqTt".indexOf(prev) >= 0;
          cx = sm ? 2 * x - cx : x;
          cy = sm ? 2 * y - cy : y;
          x = ox + n(t, i++);
          y = oy + n(t, i++);
          p.quadTo(cx, cy, x, y);
        }
        case 'A' -> {
          double rx = n(t, i++), ry = n(t, i++), rot = n(t, i++);
          boolean large = flag(t, i++), sweep = flag(t, i++);
          double ex = ox + n(t, i++), ey = oy + n(t, i++);
          arc(p, x, y, rx, ry, rot, large, sweep, ex, ey);
          x = ex;
          y = ey;
        }
        default -> i++;
      }
      prev = cmd;
    }
    return p;
  }

  private static double n(List<String> t, int i) {
    return Double.parseDouble(t.get(i));
  }

  private static boolean flag(List<String> t, int i) {
    return !t.get(i).equals("0");
  }

  /** SVG endpoint arc to cubic Béziers. */
  private static void arc(Path2D p, double x1, double y1, double rx, double ry, double angle, boolean large, boolean sweep, double x2, double y2) {
    if (rx == 0 || ry == 0) {
      p.lineTo(x2, y2);
      return;
    }
    double phi = Math.toRadians(angle), cos = Math.cos(phi), sin = Math.sin(phi);
    double dx = (x1 - x2) / 2, dy = (y1 - y2) / 2;
    double x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
    rx = Math.abs(rx);
    ry = Math.abs(ry);
    double lambda = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry);
    if (lambda > 1) {
      rx *= Math.sqrt(lambda);
      ry *= Math.sqrt(lambda);
    }
    double num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p;
    double den = rx * rx * y1p * y1p + ry * ry * x1p * x1p;
    double co = Math.sqrt(Math.max(0, num / den)) * (large == sweep ? -1 : 1);
    double cxp = co * rx * y1p / ry, cyp = -co * ry * x1p / rx;
    double cx = cos * cxp - sin * cyp + (x1 + x2) / 2, cy = sin * cxp + cos * cyp + (y1 + y2) / 2;
    double t1 = Math.atan2((y1p - cyp) / ry, (x1p - cxp) / rx);
    double t2 = Math.atan2((-y1p - cyp) / ry, (-x1p - cxp) / rx);
    double dt = t2 - t1;
    if (sweep && dt < 0) dt += 2 * Math.PI;
    else if (!sweep && dt > 0) dt -= 2 * Math.PI;
    int segs = (int) Math.ceil(Math.abs(dt) / (Math.PI / 2));
    double step = dt / segs, k = 4.0 / 3 * Math.tan(step / 4);
    for (int s = 0; s < segs; s++) {
      double a1 = t1 + s * step, a2 = a1 + step;
      double c1 = Math.cos(a1), s1 = Math.sin(a1), c2 = Math.cos(a2), s2 = Math.sin(a2);
      double[] q1 = {c1 - k * s1, s1 + k * c1}, q2 = {c2 + k * s2, s2 - k * c2}, e = {c2, s2};
      double[][] pts = {q1, q2, e};
      double[] o = new double[6];
      for (int j = 0; j < 3; j++) {
        double px = pts[j][0] * rx, py = pts[j][1] * ry;
        o[j * 2] = cos * px - sin * py + cx;
        o[j * 2 + 1] = sin * px + cos * py + cy;
      }
      p.curveTo(o[0], o[1], o[2], o[3], o[4], o[5]);
    }
  }

  /** Draws icon `name` in a size×size box at (x, y). */
  public static void paint(Graphics2D g0, String name, double x, double y, double size, Color color, double strokeWidth) {
    Graphics2D g = (Graphics2D) g0.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.translate(x, y);
    double sc = size / 24.0;
    g.scale(sc, sc);
    g.setColor(color);
    g.setStroke(new BasicStroke((float) strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    for (Shape s : shapes(name)) g.draw(s);
    g.dispose();
  }

  public static void fill(Graphics2D g0, String name, double x, double y, double size, Color color) {
    Graphics2D g = (Graphics2D) g0.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.translate(x, y);
    g.scale(size / 24.0, size / 24.0);
    g.setColor(color);
    for (Shape s : shapes(name)) g.fill(s);
    g.dispose();
  }

  /** A Swing Icon whose colour is resolved at paint time (follows the theme). */
  public static Icon icon(String name, int size, java.util.function.Supplier<Color> color) {
    return new Icon() {
      @Override
      public void paintIcon(Component c, Graphics g, int x, int y) {
        paint((Graphics2D) g, name, x, y, size, color.get(), 2);
      }

      @Override
      public int getIconWidth() {
        return size;
      }

      @Override
      public int getIconHeight() {
        return size;
      }
    };
  }

  static AffineTransform none() {
    return new AffineTransform();
  }
}
