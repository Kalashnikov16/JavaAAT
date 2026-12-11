package com.floodsense.ui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.border.AbstractBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

/**
 * Swing building blocks reproducing the web app's Tailwind design: height-for-width layouts
 * (so text wraps like CSS), panels, buttons, pills, fields, selects, sliders and segmented controls.
 */
public final class Ui {
  private Ui() {}

  // =====================================================================
  // Height-for-width layout
  // =====================================================================

  /** A component whose height depends on the width it is given (wrapping text, grids...). */
  public interface HFW {
    int heightFor(int width);
  }

  public static int h(Component c, int w) {
    if (!c.isVisible()) return 0;
    if (c instanceof HFW f) return f.heightFor(w);
    if (c instanceof Container k && k.getLayout() instanceof Lay l) {
      Insets in = k.getInsets();
      return l.heightFor(k, w - in.left - in.right) + in.top + in.bottom;
    }
    return c.getPreferredSize().height;
  }

  public static int w(Component c) {
    return c.isVisible() ? c.getPreferredSize().width : 0;
  }

  static void antialias(Graphics2D g) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
  }

  private static final Graphics2D MEASURE;
  static {
    MEASURE = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB).createGraphics();
    antialias(MEASURE);
  }

  /** Font metrics matching how text is painted (antialiased, fractional widths). */
  public static synchronized FontMetrics metrics(Font f) {
    return MEASURE.getFontMetrics(f);
  }

  /** Base for my layouts. */
  public abstract static class Lay implements LayoutManager {
    public abstract int heightFor(Container c, int innerWidth);

    public abstract int prefWidth(Container c);

    @Override
    public void addLayoutComponent(String name, Component comp) {}

    @Override
    public void removeLayoutComponent(Component comp) {}

    @Override
    public Dimension preferredLayoutSize(Container c) {
      Insets in = c.getInsets();
      int width = c.getWidth() > 0 ? c.getWidth() - in.left - in.right : prefWidth(c);
      if (c.getParent() instanceof JViewport v && v.getWidth() > 0) width = v.getWidth() - in.left - in.right;
      return new Dimension(prefWidth(c) + in.left + in.right, heightFor(c, width) + in.top + in.bottom);
    }

    @Override
    public Dimension minimumLayoutSize(Container c) {
      return new Dimension(0, 0);
    }

    static List<Component> kids(Container c) {
      List<Component> out = new ArrayList<>();
      for (Component k : c.getComponents()) if (k.isVisible()) out.add(k);
      return out;
    }
  }

  public static double flex(Component c) {
    Object v = c instanceof JComponent j ? j.getClientProperty("flex") : null;
    return v instanceof Number n ? n.doubleValue() : 0;
  }

  public static <C extends JComponent> C flex(C c, double f) {
    c.putClientProperty("flex", f);
    return c;
  }

  /** Fixed width for a child in a row (or a cap in a column). */
  public static <C extends JComponent> C width(C c, int w) {
    c.putClientProperty("fixedW", w);
    return c;
  }

  public static <C extends JComponent> C maxWidth(C c, int w) {
    c.putClientProperty("maxW", w);
    return c;
  }

  static int fixedW(Component c) {
    Object v = c instanceof JComponent j ? j.getClientProperty("fixedW") : null;
    return v instanceof Integer i ? i : -1;
  }

  static int maxW(Component c) {
    Object v = c instanceof JComponent j ? j.getClientProperty("maxW") : null;
    return v instanceof Integer i ? i : Integer.MAX_VALUE;
  }

  /** Horizontal alignment in a column: "stretch" (default), "start", "center", "end". */
  public static <C extends JComponent> C align(C c, String a) {
    c.putClientProperty("halign", a);
    return c;
  }

  static String halign(Component c) {
    Object v = c instanceof JComponent j ? j.getClientProperty("halign") : null;
    return v instanceof String s ? s : "stretch";
  }

  /** Vertical stack (flex-col with gap). */
  public static final class Col extends Lay {
    final int gap;

    public Col(int gap) {
      this.gap = gap;
    }

    int childW(Component k, int w) {
      String a = halign(k);
      int cw = Math.min(w, maxW(k));
      if (fixedW(k) >= 0) cw = Math.min(w, fixedW(k));
      else if (!a.equals("stretch")) cw = Math.min(cw, w(k));
      return cw;
    }

    @Override
    public int heightFor(Container c, int w) {
      int total = 0, n = 0;
      for (Component k : kids(c)) {
        total += h(k, childW(k, w));
        n++;
      }
      return total + Math.max(0, n - 1) * gap;
    }

    @Override
    public int prefWidth(Container c) {
      int m = 0;
      for (Component k : kids(c)) m = Math.max(m, fixedW(k) >= 0 ? fixedW(k) : Math.min(w(k), maxW(k)));
      return m;
    }

    @Override
    public void layoutContainer(Container c) {
      Insets in = c.getInsets();
      int w = c.getWidth() - in.left - in.right, y = in.top;
      for (Component k : kids(c)) {
        int cw = childW(k, w), ch = h(k, cw);
        int x = in.left + switch (halign(k)) {
          case "center" -> (w - cw) / 2;
          case "end" -> w - cw;
          default -> 0;
        };
        k.setBounds(x, y, cw, ch);
        y += ch + gap;
      }
    }
  }

  /** Horizontal row (flex with gap). Children with flex weight share the remaining width. */
  public static final class Row extends Lay {
    final int gap;
    final String valign; // "center", "start", "stretch", "end"
    final String justify; // "start", "between", "end", "center"

    public Row(int gap, String valign, String justify) {
      this.gap = gap;
      this.valign = valign;
      this.justify = justify;
    }

    int[] widths(List<Component> ks, int w) {
      int[] out = new int[ks.size()];
      int used = gap * Math.max(0, ks.size() - 1);
      double flexTotal = 0;
      for (int i = 0; i < ks.size(); i++) {
        Component k = ks.get(i);
        if (fixedW(k) >= 0) out[i] = fixedW(k);
        else if (flex(k) > 0) {
          flexTotal += flex(k);
          continue;
        } else out[i] = Math.min(w(k), maxW(k));
        used += out[i];
      }
      int free = Math.max(0, w - used);
      if (flexTotal > 0) {
        for (int i = 0; i < ks.size(); i++)
          if (fixedW(ks.get(i)) < 0 && flex(ks.get(i)) > 0) out[i] = (int) Math.min(maxW(ks.get(i)), free * flex(ks.get(i)) / flexTotal);
      } else if (used > w) {
        // Shrink the widest non-fixed child (CSS flex-shrink, roughly).
        int over = used - w;
        for (int i = 0; i < ks.size() && over > 0; i++) {
          if (fixedW(ks.get(i)) >= 0) continue;
          int take = Math.min(over, Math.max(0, out[i] - 40));
          out[i] -= take;
          over -= take;
        }
      }
      return out;
    }

    @Override
    public int heightFor(Container c, int w) {
      List<Component> ks = kids(c);
      int[] ws = widths(ks, w);
      int m = 0;
      for (int i = 0; i < ks.size(); i++) m = Math.max(m, h(ks.get(i), ws[i]));
      return m;
    }

    @Override
    public int prefWidth(Container c) {
      List<Component> ks = kids(c);
      int t = gap * Math.max(0, ks.size() - 1);
      for (Component k : ks) t += fixedW(k) >= 0 ? fixedW(k) : Math.min(w(k), maxW(k));
      return t;
    }

    @Override
    public void layoutContainer(Container c) {
      Insets in = c.getInsets();
      int w = c.getWidth() - in.left - in.right, hh = c.getHeight() - in.top - in.bottom;
      List<Component> ks = kids(c);
      int[] ws = widths(ks, w);
      int total = gap * Math.max(0, ks.size() - 1);
      for (int x : ws) total += x;
      int extra = Math.max(0, w - total), x = in.left, g = gap;
      boolean anyFlex = ks.stream().anyMatch(k -> flex(k) > 0);
      if (!anyFlex) {
        if (justify.equals("end")) x += extra;
        else if (justify.equals("center")) x += extra / 2;
        else if (justify.equals("between") && ks.size() > 1) g = gap + extra / (ks.size() - 1);
      }
      for (int i = 0; i < ks.size(); i++) {
        Component k = ks.get(i);
        int ch = valign.equals("stretch") ? hh : Math.min(hh, h(k, ws[i]));
        int y = in.top + switch (valign) {
          case "center" -> (hh - ch) / 2;
          case "end" -> hh - ch;
          default -> 0;
        };
        k.setBounds(x, y, ws[i], ch);
        x += ws[i] + g;
      }
    }
  }

  /** Responsive grid: number of columns chosen from the available width. */
  public static final class Grid extends Lay {
    final IntUnaryOperator cols;
    final int gapX, gapY;
    final boolean stretchRows;

    public Grid(IntUnaryOperator cols, int gapX, int gapY, boolean stretchRows) {
      this.cols = cols;
      this.gapX = gapX;
      this.gapY = gapY;
      this.stretchRows = stretchRows;
    }

    /** Column span via client property "span". */
    static int span(Component c, int n) {
      Object v = c instanceof JComponent j ? j.getClientProperty("span") : null;
      return Math.min(n, v instanceof Integer i ? i : 1);
    }

    List<int[]> place(List<Component> ks, int n) {
      List<int[]> out = new ArrayList<>(); // {row, col, span}
      int r = 0, col = 0;
      for (Component k : ks) {
        int s = span(k, n);
        if (col + s > n) {
          r++;
          col = 0;
        }
        out.add(new int[] {r, col, s});
        col += s;
      }
      return out;
    }

    @Override
    public int heightFor(Container c, int w) {
      List<Component> ks = kids(c);
      int n = Math.max(1, cols.applyAsInt(w));
      double cw = (w - gapX * (n - 1)) / (double) n;
      List<int[]> p = place(ks, n);
      int rows = p.isEmpty() ? 0 : p.get(p.size() - 1)[0] + 1;
      int[] rh = new int[rows];
      for (int i = 0; i < ks.size(); i++) {
        int s = p.get(i)[2];
        rh[p.get(i)[0]] = Math.max(rh[p.get(i)[0]], h(ks.get(i), (int) (cw * s + gapX * (s - 1))));
      }
      int t = gapY * Math.max(0, rows - 1);
      for (int x : rh) t += x;
      return t;
    }

    @Override
    public int prefWidth(Container c) {
      return 200;
    }

    @Override
    public void layoutContainer(Container c) {
      Insets in = c.getInsets();
      int w = c.getWidth() - in.left - in.right;
      List<Component> ks = kids(c);
      int n = Math.max(1, cols.applyAsInt(w));
      double cw = (w - gapX * (n - 1)) / (double) n;
      List<int[]> p = place(ks, n);
      int rows = p.isEmpty() ? 0 : p.get(p.size() - 1)[0] + 1;
      int[] rh = new int[rows];
      for (int i = 0; i < ks.size(); i++) {
        int s = p.get(i)[2];
        rh[p.get(i)[0]] = Math.max(rh[p.get(i)[0]], h(ks.get(i), (int) (cw * s + gapX * (s - 1))));
      }
      int[] ry = new int[rows];
      int y = in.top;
      for (int r = 0; r < rows; r++) {
        ry[r] = y;
        y += rh[r] + gapY;
      }
      for (int i = 0; i < ks.size(); i++) {
        int[] q = p.get(i);
        int x = in.left + (int) Math.round(q[1] * (cw + gapX));
        int width = (int) Math.round(cw * q[2] + gapX * (q[2] - 1));
        int height = stretchRows ? rh[q[0]] : h(ks.get(i), width);
        ks.get(i).setBounds(x, ry[q[0]], width, height);
      }
    }
  }

  /** Wrapping flow of preferred-size children (flex-wrap). */
  public static final class Flow extends Lay {
    final int gapX, gapY;

    public Flow(int gapX, int gapY) {
      this.gapX = gapX;
      this.gapY = gapY;
    }

    int run(Container c, int w, boolean apply) {
      Insets in = c.getInsets();
      int x = 0, y = 0, lineH = 0;
      for (Component k : kids(c)) {
        int kw = Math.min(w, w(k)), kh = h(k, kw);
        if (x > 0 && x + kw > w) {
          x = 0;
          y += lineH + gapY;
          lineH = 0;
        }
        if (apply) k.setBounds(in.left + x, in.top + y, kw, kh);
        x += kw + gapX;
        lineH = Math.max(lineH, kh);
      }
      return y + lineH;
    }

    @Override
    public int heightFor(Container c, int w) {
      return run(c, w, false);
    }

    @Override
    public int prefWidth(Container c) {
      int t = 0;
      for (Component k : kids(c)) t += w(k) + gapX;
      return Math.max(0, t - gapX);
    }

    @Override
    public void layoutContainer(Container c) {
      Insets in = c.getInsets();
      run(c, c.getWidth() - in.left - in.right, true);
    }
  }

  /** Overlay: children stacked on top of each other, all filling the box (first child on top). */
  public static final class Stack extends Lay {
    @Override
    public int heightFor(Container c, int w) {
      int m = 0;
      for (Component k : kids(c)) m = Math.max(m, h(k, w));
      return m;
    }

    @Override
    public int prefWidth(Container c) {
      int m = 0;
      for (Component k : kids(c)) m = Math.max(m, w(k));
      return m;
    }

    @Override
    public void layoutContainer(Container c) {
      Insets in = c.getInsets();
      for (Component k : kids(c)) k.setBounds(in.left, in.top, c.getWidth() - in.left - in.right, c.getHeight() - in.top - in.bottom);
    }
  }

  // =====================================================================
  // Boxes and surfaces
  // =====================================================================

  /** Transparent container with one of the layouts above. */
  public static class Box extends JPanel {
    public Box(LayoutManager l) {
      super(l);
      setOpaque(false);
    }

    public Box pad(int t, int l, int b, int r) {
      setBorder(BorderFactory.createEmptyBorder(t, l, b, r));
      return this;
    }

    public Box pad(int all) {
      return pad(all, all, all, all);
    }

    public Box add(Component... cs) {
      for (Component c : cs) if (c != null) super.add(c);
      return this;
    }

    /** Chainable add. */
    public Box with(Component... cs) {
      return add(cs);
    }

    /** add(a, b) with two components adds both (instead of treating b as a constraint). */
    @Override
    public void add(Component comp, Object constraints) {
      if (constraints instanceof Component c2) {
        if (comp != null) super.add(comp);
        super.add(c2);
      } else super.add(comp, constraints);
    }
  }

  public static Box col(int gap, Component... cs) {
    return new Box(new Col(gap)).add(cs);
  }

  public static Box row(int gap, Component... cs) {
    return new Box(new Row(gap, "center", "start")).add(cs);
  }

  public static Box rowTop(int gap, Component... cs) {
    return new Box(new Row(gap, "start", "start")).add(cs);
  }

  public static Box rowBetween(int gap, Component... cs) {
    return new Box(new Row(gap, "center", "between")).add(cs);
  }

  public static Box row(int gap, String valign, String justify, Component... cs) {
    return new Box(new Row(gap, valign, justify)).add(cs);
  }

  public static Box grid(IntUnaryOperator cols, int gap, Component... cs) {
    return new Box(new Grid(cols, gap, gap, true)).add(cs);
  }

  public static Box grid(IntUnaryOperator cols, int gapX, int gapY, Component... cs) {
    return new Box(new Grid(cols, gapX, gapY, true)).add(cs);
  }

  public static Box flow(int gap, Component... cs) {
    return new Box(new Flow(gap, gap)).add(cs);
  }

  public static <C extends JComponent> C span(C c, int n) {
    c.putClientProperty("span", n);
    return c;
  }

  /** Tailwind-like breakpoint helper: columns for widths ≥ the given thresholds. */
  public static IntUnaryOperator bp(int base, int... widthThenCols) {
    return w -> {
      int n = base;
      for (int i = 0; i + 1 < widthThenCols.length; i += 2) if (w >= widthThenCols[i]) n = widthThenCols[i + 1];
      return n;
    };
  }

  public static JComponent gap(int h) {
    JComponent b = new JComponent() {};
    b.setPreferredSize(new Dimension(0, h));
    return b;
  }

  public static JComponent hgap(int w) {
    JComponent b = new JComponent() {};
    b.setPreferredSize(new Dimension(w, 0));
    return b;
  }

  /** Painted rounded box: panel, tinted card, chip container. */
  public static class Surface extends Box {
    public Supplier<Color> fill, stroke;
    public int radius;
    public boolean shadow;
    public float strokeWidth = 1;
    public boolean dashed;

    public Surface(LayoutManager l, Supplier<Color> fill, Supplier<Color> stroke, int radius) {
      super(l);
      this.fill = fill;
      this.stroke = stroke;
      this.radius = radius;
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      int w = getWidth(), h = getHeight();
      if (shadow && !Theme.dark) {
        g.setColor(new Color(22, 42, 69, 7));
        for (int i = 1; i <= 4; i++) g.fill(new RoundRectangle2D.Double(-i + 1, i * 1.5, w + 2 * i - 2, h, radius * 2 + i, radius * 2 + i));
      }
      Color f = fill == null ? null : fill.get();
      if (f != null) {
        g.setColor(f);
        g.fill(new RoundRectangle2D.Double(0, 0, w, h, radius * 2, radius * 2));
      }
      Color s = stroke == null ? null : stroke.get();
      if (s != null) {
        g.setColor(s);
        g.setStroke(dashed ? new BasicStroke(strokeWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] {4, 3}, 0)
            : new BasicStroke(strokeWidth));
        double o = strokeWidth / 2.0;
        g.draw(new RoundRectangle2D.Double(o, o, w - 2 * o, h - 2 * o, radius * 2 - o, radius * 2 - o));
      }
      g.dispose();
    }

    @Override
    protected void paintChildren(Graphics g0) {
      if (Boolean.TRUE.equals(getClientProperty("clip"))) {
        Graphics2D g = (Graphics2D) g0.create();
        g.clip(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), radius * 2, radius * 2));
        super.paintChildren(g);
        g.dispose();
        Graphics2D g2 = (Graphics2D) g0.create();
        antialias(g2);
        Color s = stroke == null ? null : stroke.get();
        if (s != null) {
          g2.setColor(s);
          g2.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, radius * 2, radius * 2));
        }
        g2.dispose();
      } else super.paintChildren(g0);
    }

    @Override
    public Surface pad(int t, int l, int b, int r) {
      super.pad(t, l, b, r);
      return this;
    }

    @Override
    public Surface pad(int all) {
      super.pad(all);
      return this;
    }

    @Override
    public Surface add(Component... cs) {
      super.add(cs);
      return this;
    }
  }

  /** The web `.panel` (rounded 16, border, white, soft shadow) with `.panel-pad` (24). */
  public static Surface panel(Component... cs) {
    Surface s = new Surface(new Col(0), Theme::panel, Theme::panelBorder, 16);
    s.shadow = true;
    s.pad(24);
    return s.add(cs);
  }

  public static Surface panel(int gap, Component... cs) {
    Surface s = new Surface(new Col(gap), Theme::panel, Theme::panelBorder, 16);
    s.shadow = true;
    s.pad(24);
    return s.add(cs);
  }

  public static Surface card(Supplier<Color> fill, Supplier<Color> stroke, int radius, int pad, int gap, Component... cs) {
    return new Surface(new Col(gap), fill, stroke, radius).pad(pad).add(cs);
  }

  public static Surface tile(int gap, Component... cs) {
    return card(Theme::subtle, Theme::subtleBorder, 12, 16, gap, cs);
  }

  // =====================================================================
  // Text
  // =====================================================================

  public static class Text extends JComponent implements HFW {
    String text;
    Font font;
    Supplier<Color> color;
    double lineHeight = 1.45;
    int align = SwingConstants.LEFT;
    int maxLines = 0;
    boolean upper;
    private int cacheW = -1, cacheH;

    public Text(String text, Font font, Supplier<Color> color) {
      this.text = text == null ? "" : text;
      this.font = font;
      this.color = color;
      setOpaque(false);
    }

    public Text lh(double l) {
      lineHeight = l;
      cacheW = -1;
      return this;
    }

    public Text center() {
      align = SwingConstants.CENTER;
      return this;
    }

    public Text right() {
      align = SwingConstants.RIGHT;
      return this;
    }

    public Text lines(int n) {
      maxLines = n;
      cacheW = -1;
      return this;
    }

    public Text upper() {
      upper = true;
      text = text.toUpperCase();
      return this;
    }

    public void setText(String t) {
      String nt = t == null ? "" : upper ? t.toUpperCase() : t;
      if (nt.equals(text)) return;
      text = nt;
      cacheW = -1;
      revalidate();
      repaint();
    }

    public String getText() {
      return text;
    }

    public Text color(Supplier<Color> c) {
      color = c;
      repaint();
      return this;
    }

    int lineH() {
      return (int) Math.ceil(font.getSize2D() * lineHeight);
    }

    List<String> wrap(int w) {
      FontMetrics fm = metrics(font);
      List<String> out = new ArrayList<>();
      for (String para : text.split("\n", -1)) {
        String[] words = para.split(" ");
        StringBuilder line = new StringBuilder();
        boolean started = false;
        for (String word : words) {
          String tryLine = !started ? word : line + " " + word;
          boolean empty = !started;
          started = true;
          if (fm.stringWidth(tryLine) <= w || empty) {
            if (empty && fm.stringWidth(word) > w && w > 20) {
              // Break a very long word.
              String rest = word;
              while (fm.stringWidth(rest) > w && rest.length() > 1) {
                int k = rest.length() - 1;
                while (k > 1 && fm.stringWidth(rest.substring(0, k)) > w) k--;
                out.add(rest.substring(0, k));
                rest = rest.substring(k);
              }
              line = new StringBuilder(rest);
            } else line = new StringBuilder(tryLine);
          } else {
            out.add(line.toString());
            line = new StringBuilder(word);
          }
        }
        out.add(line.toString());
      }
      if (maxLines > 0 && out.size() > maxLines) {
        List<String> cut = new ArrayList<>(out.subList(0, maxLines));
        String last = cut.get(maxLines - 1);
        while (!last.isEmpty() && fm.stringWidth(last + "…") > w) last = last.substring(0, last.length() - 1);
        cut.set(maxLines - 1, last + "…");
        return cut;
      }
      return out;
    }

    @Override
    public int heightFor(int w) {
      if (text.isEmpty()) return 0;
      if (w == cacheW) return cacheH;
      cacheW = w;
      cacheH = wrap(Math.max(1, w)).size() * lineH();
      return cacheH;
    }

    @Override
    public Dimension getPreferredSize() {
      if (isPreferredSizeSet()) return super.getPreferredSize();
      FontMetrics fm = metrics(font);
      int m = 0;
      for (String l : text.split("\n")) m = Math.max(m, fm.stringWidth(l));
      m += 1;
      return new Dimension(m, heightFor(m));
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      g.setFont(font);
      g.setColor(color.get());
      FontMetrics fm = g.getFontMetrics();
      int lh = lineH(), y = 0;
      for (String line : wrap(Math.max(1, getWidth()))) {
        int x = switch (align) {
          case SwingConstants.CENTER -> (getWidth() - fm.stringWidth(line)) / 2;
          case SwingConstants.RIGHT -> getWidth() - fm.stringWidth(line);
          default -> 0;
        };
        int base = y + (lh - (fm.getAscent() + fm.getDescent())) / 2 + fm.getAscent();
        g.drawString(line, x, base);
        y += lh;
      }
      g.dispose();
    }
  }

  public static Text text(String s, Font f, Supplier<Color> c) {
    return new Text(T.t(s), f, c);
  }

  /** Untranslated (data) text. */
  public static Text raw(String s, Font f, Supplier<Color> c) {
    return new Text(s, f, c);
  }

  public static Text body(String s) {
    return text(s, Theme.font(14, 400), Theme::body).lh(1.6);
  }

  public static Text small(String s) {
    return text(s, Theme.font(12, 400), Theme::muted).lh(1.5);
  }

  public static Text muted(String s, float size) {
    return text(s, Theme.font(size, 400), Theme::muted).lh(1.5);
  }

  public static Text kicker(String s) {
    return text(s, Theme.tracked(10, 700, 0.17), Theme::kicker).upper().lh(1.4);
  }

  public static Text fieldLabel(String s) {
    return text(s, Theme.tracked(11, 700, 0.12), Theme::fieldLabel).upper().lh(1.4);
  }

  public static Text h2(String s, float size) {
    return text(s, Theme.heading(size, 800), Theme::heading).lh(1.25);
  }

  /** SectionHeading: kicker, title, optional description. */
  public static Box section(String kicker, String title, String desc) {
    Box b = col(4);
    if (kicker != null) b.add(kicker(kicker));
    b.add(h2(title, 18));
    if (desc != null) b.add(gap(2), text(desc, Theme.font(14, 400), Theme::muted).lh(1.5));
    return b;
  }

  // =====================================================================
  // Click handling
  // =====================================================================

  public static <C extends JComponent> C onClick(C c, Runnable r) {
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(MouseEvent e) {
        if (c.isEnabled() && e.getButton() == MouseEvent.BUTTON1) r.run();
      }
    });
    return c;
  }

  /** Repaints on hover; the component reads `hover` from client property "hover". */
  public static void hoverable(JComponent c) {
    c.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseEntered(MouseEvent e) {
        c.putClientProperty("hover", true);
        c.repaint();
      }

      @Override
      public void mouseExited(MouseEvent e) {
        c.putClientProperty("hover", false);
        c.repaint();
      }
    });
  }

  public static boolean hover(JComponent c) {
    return Boolean.TRUE.equals(c.getClientProperty("hover"));
  }

  // =====================================================================
  // Buttons
  // =====================================================================

  public enum Kind { PRIMARY, SECONDARY, GHOST, DANGER, DARK, SUBTLE, LINK }

  public static class Btn extends JComponent implements HFW {
    String label, icon;
    Kind kind;
    Runnable action;
    int height = 44;
    float fontSize = 14;
    boolean iconRight, pressed, fullWidth;
    public Supplier<Color> customFill, customText, customStroke;

    public Btn(String label, String icon, Kind kind, Runnable action) {
      this.label = label == null ? "" : T.t(label);
      this.icon = icon;
      this.kind = kind;
      this.action = action;
      setFocusable(true);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      hoverable(this);
      addMouseListener(new MouseAdapter() {
        @Override
        public void mousePressed(MouseEvent e) {
          pressed = true;
          repaint();
        }

        @Override
        public void mouseReleased(MouseEvent e) {
          pressed = false;
          repaint();
          if (isEnabled() && contains(e.getPoint()) && Btn.this.action != null) Btn.this.action.run();
        }
      });
      addKeyListener(new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
          if ((e.getKeyCode() == KeyEvent.VK_SPACE || e.getKeyCode() == KeyEvent.VK_ENTER) && isEnabled() && Btn.this.action != null)
            Btn.this.action.run();
        }
      });
      addFocusListener(new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
          repaint();
        }

        @Override
        public void focusLost(FocusEvent e) {
          repaint();
        }
      });
    }

    public Btn small() {
      height = 36;
      fontSize = 13;
      return this;
    }

    public Btn xs() {
      height = 30;
      fontSize = 12;
      return this;
    }

    public Btn h(int px) {
      height = px;
      return this;
    }

    public Btn iconRight() {
      iconRight = true;
      return this;
    }

    public Btn disabled(boolean d) {
      setEnabled(!d);
      setCursor(Cursor.getPredefinedCursor(d ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
      return this;
    }

    public void setLabel(String l) {
      label = T.t(l);
      revalidate();
      repaint();
    }

    Font font() {
      return Theme.font(fontSize, 600);
    }

    int padX() {
      return kind == Kind.LINK ? 0 : height <= 32 ? 10 : 16;
    }

    @Override
    public Dimension getPreferredSize() {
      FontMetrics fm = getFontMetrics(font());
      int w = padX() * 2 + (label.isEmpty() ? 0 : fm.stringWidth(label));
      if (icon != null) w += 16 + (label.isEmpty() ? 0 : 8);
      if (label.isEmpty() && icon != null) w = Math.max(w, height);
      return new Dimension(w, kind == Kind.LINK ? 22 : height);
    }

    @Override
    public int heightFor(int w) {
      return getPreferredSize().height;
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      boolean hov = hover(this) && isEnabled();
      Color fill, stroke = null, fg;
      switch (kind) {
        case PRIMARY -> {
          fill = hov ? Theme.primaryHover() : Theme.primary();
          fg = Color.WHITE;
        }
        case SECONDARY -> {
          fill = hov ? Theme.secondaryHover() : Theme.secondary();
          stroke = Theme.fieldBorder();
          fg = Theme.secondaryText();
        }
        case DANGER -> {
          fill = hov ? Theme.tw("rose-700") : Theme.tw("rose-600");
          fg = Color.WHITE;
        }
        case DARK -> {
          fill = hov ? Theme.tw("slate-800") : Theme.hex("#172942");
          fg = Color.WHITE;
        }
        case SUBTLE -> {
          fill = hov ? Theme.ld(Theme.tw("blue-100"), Theme.alpha(Theme.tw("blue-500"), 0.25))
              : Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15));
          fg = Theme.ld(Theme.tw("blue-700"), Theme.tw("blue-300"));
        }
        case LINK -> {
          fill = null;
          fg = hov ? Theme.ld(Theme.tw("blue-800"), Theme.tw("blue-200")) : Theme.link();
        }
        default -> {
          fill = hov ? Theme.ld(Theme.tw("slate-100"), Theme.hex("#1b2c46")) : null;
          fg = Theme.secondaryText();
        }
      }
      if (customFill != null) fill = customFill.get();
      if (customText != null) fg = customText.get();
      if (customStroke != null) stroke = customStroke.get();
      if (!isEnabled()) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
      int w = getWidth(), h = getHeight();
      double r = height <= 32 ? 16 : 24;
      if (fill != null) {
        g.setColor(fill);
        g.fill(new RoundRectangle2D.Double(0, 0, w, h, r, r));
      }
      if (stroke != null) {
        g.setColor(stroke);
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, r, r));
      }
      if (isFocusOwner() && kind != Kind.LINK) {
        g.setColor(Theme.alpha(Theme.focus(), 0.9));
        g.setStroke(new BasicStroke(2));
        g.draw(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, r, r));
      }
      g.setFont(font());
      FontMetrics fm = g.getFontMetrics();
      int tw = label.isEmpty() ? 0 : fm.stringWidth(label);
      int iw = icon == null ? 0 : 16 + (label.isEmpty() ? 0 : 8);
      int x = (w - tw - iw) / 2;
      if (kind == Kind.LINK) x = 0;
      int cy = h / 2;
      if (icon != null && !iconRight) {
        Icons.paint(g, icon, x, cy - 8, 16, fg, 2);
        x += iw;
      }
      g.setColor(fg);
      g.drawString(label, x, cy + (fm.getAscent() - fm.getDescent()) / 2);
      if (Boolean.TRUE.equals(getClientProperty("underline")))
        g.fillRect(x, cy + (fm.getAscent() - fm.getDescent()) / 2 + 2, tw, 1);
      if (icon != null && iconRight) Icons.paint(g, icon, x + tw + 8, cy - 8, 16, fg, 2);
      g.dispose();
    }
  }

  public static Btn btn(String label, String icon, Kind kind, Runnable action) {
    return new Btn(label, icon, kind, action);
  }

  public static Btn primary(String label, String icon, Runnable a) {
    return new Btn(label, icon, Kind.PRIMARY, a);
  }

  public static Btn secondary(String label, String icon, Runnable a) {
    return new Btn(label, icon, Kind.SECONDARY, a);
  }

  /** Square icon button (header bell, close, map zoom...). */
  public static class IconBtn extends JComponent {
    String icon;
    int size, iconSize;
    Runnable action;
    public Supplier<Color> color = Theme::secondaryText, fill = null, hoverFill = () -> Theme.ld("#f1f5f9", "#1b2c46"), stroke = null;
    int radius = 12;
    public String badge;

    public IconBtn(String icon, int size, int iconSize, Runnable action) {
      this.icon = icon;
      this.size = size;
      this.iconSize = iconSize;
      this.action = action;
      setPreferredSize(new Dimension(size, size));
      onClick(this, () -> {
        if (this.action != null) this.action.run();
      });
      hoverable(this);
    }

    public IconBtn radius(int r) {
      radius = r;
      return this;
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      Color f = hover(this) && hoverFill != null ? hoverFill.get() : fill == null ? null : fill.get();
      if (f != null) {
        g.setColor(f);
        g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), radius * 2, radius * 2));
      }
      if (stroke != null) {
        g.setColor(stroke.get());
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, radius * 2, radius * 2));
      }
      Icons.paint(g, icon, (getWidth() - iconSize) / 2.0, (getHeight() - iconSize) / 2.0, iconSize, color.get(), 2);
      if (badge != null) {
        g.setFont(Theme.font(10, 700));
        FontMetrics fm = g.getFontMetrics();
        int bw = Math.max(16, fm.stringWidth(badge) + 8);
        int bx = getWidth() - bw + 2, by = 2;
        g.setColor(Theme.tw("rose-600"));
        g.fill(new RoundRectangle2D.Double(bx, by, bw, 16, 16, 16));
        g.setColor(Color.WHITE);
        g.drawString(badge, bx + (bw - fm.stringWidth(badge)) / 2, by + 12);
      }
      g.dispose();
    }
  }

  // =====================================================================
  // Pills and badges
  // =====================================================================

  public static class Pill extends JComponent implements HFW {
    String text, icon;
    Supplier<Color> bg, fg, stroke;
    Font font;
    boolean dot;
    int padX = 10, height = 24, arc = -1;

    /** Corner radius in px (default: fully rounded). */
    public Pill rounded(int r) {
      arc = r * 2;
      return this;
    }

    public Pill(String text, Supplier<Color> bg, Supplier<Color> fg) {
      this.text = text;
      this.bg = bg;
      this.fg = fg;
      this.font = Theme.font(11, 700);
    }

    public Pill icon(String i) {
      icon = i;
      return this;
    }

    public Pill dot() {
      dot = true;
      return this;
    }

    public Pill stroke(Supplier<Color> s) {
      stroke = s;
      return this;
    }

    public Pill font(Font f) {
      font = f;
      return this;
    }

    public Pill size(int padX, int height) {
      this.padX = padX;
      this.height = height;
      return this;
    }

    @Override
    public Dimension getPreferredSize() {
      FontMetrics fm = getFontMetrics(font);
      int w = padX * 2 + fm.stringWidth(text) + (icon != null ? 17 : 0) + (dot ? 11 : 0);
      return new Dimension(w, height);
    }

    @Override
    public int heightFor(int w) {
      return height;
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      int w = getWidth(), h = getHeight();
      Color bgc = bg.get();
      if (bgc != null) {
        g.setColor(bgc);
        g.fill(new RoundRectangle2D.Double(0, 0, w, h, arc < 0 ? h : arc, arc < 0 ? h : arc));
      }
      if (stroke != null) {
        g.setColor(stroke.get());
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, arc < 0 ? h : arc, arc < 0 ? h : arc));
      }
      g.setFont(font);
      FontMetrics fm = g.getFontMetrics();
      int x = padX;
      Color c = fg.get();
      if (dot) {
        g.setColor(c);
        g.fillOval(x, h / 2 - 3, 6, 6);
        x += 11;
      }
      if (icon != null) {
        Icons.paint(g, icon, x, h / 2.0 - 6.5, 13, c, 2.4);
        x += 17;
      }
      g.setColor(c);
      g.drawString(text, x, h / 2 + (fm.getAscent() - fm.getDescent()) / 2);
      g.dispose();
    }
  }

  public static Pill pill(String text, Supplier<Color> bg, Supplier<Color> fg) {
    return new Pill(T.t(text), bg, fg);
  }

  /** status-pill for low / watch / high / unknown. */
  public static Pill status(String severity, String text) {
    return new Pill(T.t(text), () -> Theme.status(severity)[0], () -> Theme.status(severity)[1]);
  }

  /** RiskBadge: severity pill with a dot and the label. */
  public static Pill risk(int score) {
    String s = com.floodsense.core.Demo.severity(score);
    return status(s, com.floodsense.core.Demo.severityLabel(score)).dot();
  }

  /** DepthBadge (blue-scale by water depth). */
  public static Pill depth(int cm) {
    Supplier<Color> bg = cm >= 40 ? () -> Theme.tw("blue-900") : cm >= 20 ? () -> Theme.ld(Theme.tw("blue-200"), Theme.tw("blue-800"))
        : () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.18));
    Supplier<Color> fg = cm >= 40 ? () -> Color.WHITE : cm >= 20 ? () -> Theme.ld(Theme.tw("blue-950"), Theme.tw("blue-50"))
        : () -> Theme.ld(Theme.tw("blue-900"), Theme.tw("blue-200"));
    return new Pill(cm + " cm", bg, fg).font(Theme.font(12, 700)).size(8, 22).rounded(6);
  }

  // =====================================================================
  // Inputs
  // =====================================================================

  /** Rounded field border (`.field`), with focus colour. */
  public static class FieldBorder extends AbstractBorder {
    final int padY, padX, radius;

    public FieldBorder(int padY, int padX, int radius) {
      this.padY = padY;
      this.padX = padX;
      this.radius = radius;
    }

    @Override
    public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      boolean focus = c.isFocusOwner() || (c instanceof JComponent j && Boolean.TRUE.equals(j.getClientProperty("focusWithin")));
      boolean invalid = c instanceof JComponent j && Boolean.TRUE.equals(j.getClientProperty("invalid"));
      g.setColor(invalid ? Theme.tw("rose-400") : focus ? Theme.tw("blue-500") : Theme.fieldBorder());
      g.draw(new RoundRectangle2D.Double(x + 0.5, y + 0.5, w - 1, h - 1, radius * 2, radius * 2));
      g.dispose();
    }

    @Override
    public Insets getBorderInsets(Component c) {
      return new Insets(padY, padX, padY, padX);
    }

    @Override
    public Insets getBorderInsets(Component c, Insets i) {
      i.set(padY, padX, padY, padX);
      return i;
    }
  }

  static void paintFieldBg(JComponent c, Graphics g0, int radius) {
    Graphics2D g = (Graphics2D) g0.create();
    antialias(g);
    g.setColor(c.isEnabled() ? Theme.field() : Theme.subtle());
    g.fill(new RoundRectangle2D.Double(0, 0, c.getWidth(), c.getHeight(), radius * 2, radius * 2));
    g.dispose();
  }

  public static class Field extends JTextField implements HFW {
    String placeholder;
    String leadingIcon;

    public Field(String value, String placeholder) {
      super(value == null ? "" : value);
      this.placeholder = placeholder == null ? null : T.t(placeholder);
      setOpaque(false);
      setBorder(new FieldBorder(11, 14, 12));
      setFont(Theme.font(14, 400));
      setForeground(Theme.fieldText());
      setCaretColor(Theme.fieldText());
      setSelectionColor(Theme.alpha(Theme.tw("blue-400"), 0.35));
      addFocusListener(new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
          repaint();
        }

        @Override
        public void focusLost(FocusEvent e) {
          repaint();
        }
      });
    }

    public Field icon(String name) {
      leadingIcon = name;
      setBorder(new FieldBorder(11, 14, 12) {
        @Override
        public Insets getBorderInsets(Component c) {
          return new Insets(11, 40, 11, 14);
        }

        @Override
        public Insets getBorderInsets(Component c, Insets i) {
          i.set(11, 40, 11, 14);
          return i;
        }
      });
      return this;
    }

    public Field onChange(Consumer<String> c) {
      getDocument().addDocumentListener(new DocumentListener() {
        @Override
        public void insertUpdate(DocumentEvent e) {
          c.accept(getText());
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
          c.accept(getText());
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
          c.accept(getText());
        }
      });
      return this;
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(160, 44);
    }

    @Override
    public int heightFor(int w) {
      return 44;
    }

    @Override
    protected void paintComponent(Graphics g) {
      setForeground(Theme.fieldText());
      setCaretColor(Theme.fieldText());
      paintFieldBg(this, g, 12);
      super.paintComponent(g);
      Graphics2D g2 = (Graphics2D) g.create();
      antialias(g2);
      if (leadingIcon != null) Icons.paint(g2, leadingIcon, 14, getHeight() / 2.0 - 8, 16, Theme.muted(), 2);
      if (getText().isEmpty() && placeholder != null) {
        g2.setFont(getFont());
        g2.setColor(Theme.ld("#94a3b8", "#64748b"));
        Insets in = getInsets();
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(placeholder, in.left, getHeight() / 2 + (fm.getAscent() - fm.getDescent()) / 2);
      }
      g2.dispose();
    }
  }

  /** Multi-line text area styled as `.field`. */
  public static class Area extends JTextArea implements HFW {
    String placeholder;
    int rows;

    public Area(String value, String placeholder, int rows) {
      super(value == null ? "" : value);
      this.placeholder = placeholder == null ? null : T.t(placeholder);
      this.rows = rows;
      setLineWrap(true);
      setWrapStyleWord(true);
      setOpaque(false);
      setBorder(new FieldBorder(11, 14, 12));
      setFont(Theme.font(14, 400));
      addFocusListener(new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
          repaint();
        }

        @Override
        public void focusLost(FocusEvent e) {
          repaint();
        }
      });
    }

    @Override
    public int heightFor(int w) {
      return rows * 20 + 22;
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(200, heightFor(200));
    }

    @Override
    protected void paintComponent(Graphics g) {
      setForeground(Theme.fieldText());
      setCaretColor(Theme.fieldText());
      paintFieldBg(this, g, 12);
      super.paintComponent(g);
      if (getText().isEmpty() && placeholder != null) {
        Graphics2D g2 = (Graphics2D) g.create();
        antialias(g2);
        g2.setFont(getFont());
        g2.setColor(Theme.ld("#94a3b8", "#64748b"));
        Insets in = getInsets();
        g2.drawString(placeholder, in.left, in.top + g2.getFontMetrics().getAscent());
        g2.dispose();
      }
    }
  }

  public static void limit(JTextComponent c, int max) {
    ((javax.swing.text.AbstractDocument) c.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
      @Override
      public void insertString(FilterBypass fb, int off, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
        replace(fb, off, 0, s, a);
      }

      @Override
      public void replace(FilterBypass fb, int off, int len, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
        int room = max - (fb.getDocument().getLength() - len);
        if (s == null) s = "";
        if (s.length() > room) s = s.substring(0, Math.max(0, room));
        super.replace(fb, off, len, s, a);
      }
    });
  }

  /** Labelled form field (field-label + control + optional hint). */
  public static Box labelled(String label, JComponent control, String hint) {
    Box b = col(8, fieldLabel(label), control);
    if (hint != null) b.add(small(hint));
    return b;
  }

  /** A select styled as `.field` with a chevron and a native popup menu. */
  public static class Select extends JComponent implements HFW {
    public record Opt(String value, String label, boolean enabled, boolean header) {}

    final List<Opt> opts = new ArrayList<>();
    String value;
    Consumer<String> onChange;
    String leadingIcon;
    int height = 44;
    float fontSize = 14;

    public Select(String value, Consumer<String> onChange) {
      this.value = value;
      this.onChange = onChange;
      setBorder(new FieldBorder(0, 14, 12));
      setFocusable(true);
      onClick(this, this::open);
      addKeyListener(new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
          if (e.getKeyCode() == KeyEvent.VK_SPACE || e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_DOWN) open();
        }
      });
      addFocusListener(new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
          repaint();
        }

        @Override
        public void focusLost(FocusEvent e) {
          repaint();
        }
      });
    }

    public Select opt(String value, String label) {
      opts.add(new Opt(value, T.t(label), true, false));
      return this;
    }

    public Select rawOpt(String value, String label) {
      opts.add(new Opt(value, label, true, false));
      return this;
    }

    public Select disabledOpt(String value, String label) {
      opts.add(new Opt(value, T.t(label), false, false));
      return this;
    }

    public Select group(String label) {
      opts.add(new Opt(null, T.t(label), false, true));
      return this;
    }

    public Select icon(String i) {
      leadingIcon = i;
      return this;
    }

    public Select compact() {
      height = 36;
      fontSize = 13;
      return this;
    }

    public String value() {
      return value;
    }

    public void setValue(String v) {
      value = v;
      repaint();
    }

    void open() {
      if (!isEnabled()) return;
      requestFocusInWindow();
      open(this);
    }

    /** Shows the options under {@code anchor}, which must be on screen (a popup cannot attach to a hidden component). */
    void open(Component anchor) {
      if (!isEnabled() || !anchor.isShowing()) return;
      JPopupMenu menu = new JPopupMenu();
      for (Opt o : opts) {
        String text = (o.header() ? "" : (o.value() != null && o.value().equals(value) ? "✓ " : "   ")) + o.label();
        JMenuItem it = new JMenuItem(text);
        Font f = o.header() ? Theme.font(12, 700) : Theme.font(13, 400);
        // Labels such as "ಕನ್ನಡ" or "हिन्दी" need a font with those scripts, whatever the current UI language.
        if (f.canDisplayUpTo(text) != -1) f = new Font(Font.DIALOG, f.getStyle(), f.getSize());
        it.setFont(f);
        it.setEnabled(o.enabled());
        if (o.enabled())
          it.addActionListener(e -> {
            value = o.value();
            repaint();
            if (onChange != null) onChange.accept(o.value());
          });
        menu.add(it);
      }
      menu.setPreferredSize(new Dimension(Math.max(anchor.getWidth(), menu.getPreferredSize().width), menu.getPreferredSize().height));
      menu.show(anchor, 0, anchor.getHeight() + 2);
    }

    String current() {
      for (Opt o : opts) if (!o.header() && o.value() != null && o.value().equals(value)) return o.label();
      return "";
    }

    @Override
    public Dimension getPreferredSize() {
      FontMetrics fm = getFontMetrics(Theme.font(fontSize, 400));
      int m = 0;
      for (Opt o : opts) m = Math.max(m, fm.stringWidth(o.label()));
      return new Dimension(m + 14 + 36 + (leadingIcon != null ? 26 : 0), height);
    }

    @Override
    public int heightFor(int w) {
      return height;
    }

    @Override
    protected void paintComponent(Graphics g0) {
      paintFieldBg(this, g0, 12);
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      g.setFont(Theme.font(fontSize, 400));
      FontMetrics fm = g.getFontMetrics();
      int x = 14;
      if (leadingIcon != null) {
        Icons.paint(g, leadingIcon, x, getHeight() / 2.0 - 8, 16, Theme.muted(), 2);
        x += 26;
      }
      g.setColor(isEnabled() ? Theme.fieldText() : Theme.muted());
      String s = current();
      int room = getWidth() - x - 34;
      while (fm.stringWidth(s) > room && s.length() > 2) s = s.substring(0, s.length() - 2) + "…";
      g.drawString(s, x, getHeight() / 2 + (fm.getAscent() - fm.getDescent()) / 2);
      Icons.paint(g, "ChevronDown", getWidth() - 30, getHeight() / 2.0 - 8, 16, Theme.muted(), 2);
      g.dispose();
    }
  }

  /** Checkbox with a wrapping label. */
  public static class Check extends JComponent implements HFW {
    boolean on;
    final Text label;
    Consumer<Boolean> onChange;

    public Check(String label, boolean on, Consumer<Boolean> onChange) {
      this.on = on;
      this.onChange = onChange;
      this.label = text(label, Theme.font(14, 500), Theme::body).lh(1.45);
      setLayout(null);
      add(this.label);
      setFocusable(true);
      onClick(this, this::toggle);
      addKeyListener(new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
          if (e.getKeyCode() == KeyEvent.VK_SPACE) toggle();
        }
      });
    }

    void toggle() {
      on = !on;
      repaint();
      if (onChange != null) onChange.accept(on);
    }

    public boolean value() {
      return on;
    }

    @Override
    public int heightFor(int w) {
      return Math.max(20, label.heightFor(w - 28));
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(label.getPreferredSize().width + 28, heightFor(label.getPreferredSize().width + 28));
    }

    @Override
    public void doLayout() {
      label.setBounds(28, 0, getWidth() - 28, label.heightFor(getWidth() - 28));
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      g.setColor(on ? Theme.primary() : Theme.field());
      g.fill(new RoundRectangle2D.Double(0, 2, 17, 17, 8, 8));
      g.setColor(on ? Theme.primary() : Theme.ld("#94a3b8", "#475569"));
      g.draw(new RoundRectangle2D.Double(0.5, 2.5, 16, 16, 8, 8));
      if (on) Icons.paint(g, "Check", 2, 4, 13, Color.WHITE, 3.2);
      g.dispose();
    }
  }

  /** Range slider (accent colour). */
  public static class Slider extends JComponent {
    double min, max, step, value;
    Consumer<Double> onChange;

    public Slider(double min, double max, double step, double value, Consumer<Double> onChange) {
      this.min = min;
      this.max = max;
      this.step = step;
      this.value = value;
      this.onChange = onChange;
      setPreferredSize(new Dimension(200, 22));
      setFocusable(true);
      MouseAdapter m = new MouseAdapter() {
        @Override
        public void mousePressed(MouseEvent e) {
          requestFocusInWindow();
          set(e.getX());
        }

        @Override
        public void mouseDragged(MouseEvent e) {
          set(e.getX());
        }
      };
      addMouseListener(m);
      addMouseMotionListener(m);
      addKeyListener(new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
          if (e.getKeyCode() == KeyEvent.VK_RIGHT || e.getKeyCode() == KeyEvent.VK_UP) setValue(Slider.this.value + step, true);
          if (e.getKeyCode() == KeyEvent.VK_LEFT || e.getKeyCode() == KeyEvent.VK_DOWN) setValue(Slider.this.value - step, true);
        }
      });
    }

    void set(int x) {
      double t = Math.max(0, Math.min(1, (x - 8) / (double) Math.max(1, getWidth() - 16)));
      setValue(min + t * (max - min), true);
    }

    public void setValue(double v, boolean notify) {
      v = Math.max(min, Math.min(max, Math.round((v - min) / step) * step + min));
      if (v == value) return;
      value = v;
      repaint();
      if (notify && onChange != null) onChange.accept(v);
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      int w = getWidth(), cy = getHeight() / 2;
      double t = (value - min) / (max - min);
      g.setColor(Theme.ld("#e2e8f0", "#2e405c"));
      g.fill(new RoundRectangle2D.Double(8, cy - 3, w - 16, 6, 6, 6));
      g.setColor(Theme.primary());
      g.fill(new RoundRectangle2D.Double(8, cy - 3, (w - 16) * t, 6, 6, 6));
      double x = 8 + (w - 16) * t;
      g.setColor(Theme.primary());
      g.fillOval((int) x - 8, cy - 8, 16, 16);
      g.setColor(Color.WHITE);
      g.fillOval((int) x - 5, cy - 5, 10, 10);
      g.dispose();
    }
  }

  /** Segmented control (bg slate-100, active white pill). */
  public static class Segmented extends JComponent implements HFW {
    final List<String[]> items = new ArrayList<>(); // value, label, icon
    String value;
    Consumer<String> onChange;
    int height = 40;
    float fontSize = 13;
    public boolean fill;
    public Supplier<Color> activeText = () -> Theme.ld(Theme.tw("blue-800"), Theme.tw("blue-200"));

    public Segmented(String value, Consumer<String> onChange) {
      this.value = value;
      this.onChange = onChange;
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      addMouseListener(new MouseAdapter() {
        @Override
        public void mouseClicked(MouseEvent e) {
          int i = indexAt(e.getX());
          if (i >= 0 && isEnabled()) {
            Segmented.this.value = items.get(i)[0];
            repaint();
            if (Segmented.this.onChange != null) Segmented.this.onChange.accept(Segmented.this.value);
          }
        }
      });
    }

    public Segmented item(String value, String label, String icon) {
      items.add(new String[] {value, T.t(label), icon});
      return this;
    }

    public Segmented size(int h, float f) {
      height = h;
      fontSize = f;
      return this;
    }

    int[] widths(int total) {
      FontMetrics fm = getFontMetrics(Theme.font(fontSize, 600));
      int[] ws = new int[items.size()];
      int sum = 0;
      for (int i = 0; i < ws.length; i++) {
        ws[i] = fm.stringWidth(items.get(i)[1]) + 24 + (items.get(i)[2] != null ? 20 : 0);
        sum += ws[i];
      }
      if (fill && total > 0 && sum < total - 8) {
        int each = (total - 8) / ws.length;
        java.util.Arrays.fill(ws, each);
      }
      return ws;
    }

    int indexAt(int x) {
      int[] ws = widths(getWidth());
      int cx = 4;
      for (int i = 0; i < ws.length; i++) {
        if (x >= cx && x < cx + ws[i]) return i;
        cx += ws[i];
      }
      return -1;
    }

    @Override
    public Dimension getPreferredSize() {
      int s = 8;
      for (int w : widths(0)) s += w;
      return new Dimension(s, height);
    }

    @Override
    public int heightFor(int w) {
      return height;
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      int h = getHeight();
      boolean side = Boolean.TRUE.equals(getClientProperty("sidebar"));
      g.setColor(side ? new Color(255, 255, 255, 15) : Theme.ld("#f1f5f9", "#0f1a2b"));
      g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), h, 24, 24));
      if (side) {
        g.setColor(new Color(255, 255, 255, 25));
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, h - 1, 24, 24));
      }
      int[] ws = widths(getWidth());
      int x = 4;
      g.setFont(Theme.font(fontSize, 600));
      FontMetrics fm = g.getFontMetrics();
      for (int i = 0; i < ws.length; i++) {
        String[] it = items.get(i);
        boolean on = it[0].equals(value);
        if (on && side) {
          g.setColor(Theme.hex("#263c5d"));
          g.fill(new RoundRectangle2D.Double(x, 4, ws[i], h - 8, 16, 16));
        } else if (on) {
          g.setColor(Theme.ld(new Color(15, 23, 42, 18), new Color(0, 0, 0, 60)));
          g.fill(new RoundRectangle2D.Double(x, 5, ws[i], h - 8, 18, 18));
          g.setColor(Theme.ld("#ffffff", "#1e3050"));
          g.fill(new RoundRectangle2D.Double(x, 4, ws[i], h - 8, 18, 18));
        }
        Color fg = on ? activeText.get() : side ? Theme.hex("#b4c3d6") : Theme.ld("#64748b", "#94a3b8");
        int tw = fm.stringWidth(it[1]) + (it[2] != null ? 20 : 0);
        int tx = x + (ws[i] - tw) / 2;
        if (it[2] != null) {
          Icons.paint(g, it[2], tx, h / 2.0 - 7, 14, fg, 2);
          tx += 20;
        }
        g.setColor(fg);
        g.drawString(it[1], tx, h / 2 + (fm.getAscent() - fm.getDescent()) / 2);
        x += ws[i];
      }
      g.dispose();
    }
  }

  /** Horizontal progress bar. */
  public static class Bar extends JComponent {
    double fraction;
    Supplier<Color> color, trackC;
    int thickness;

    public Bar(double fraction, Supplier<Color> color, int thickness) {
      this.fraction = fraction;
      this.color = color;
      this.thickness = thickness;
      this.trackC = Theme::track;
      setPreferredSize(new Dimension(100, thickness));
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      antialias(g);
      int h = getHeight();
      g.setColor(trackC.get());
      g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), h, h, h));
      g.setColor(color.get());
      double f = Math.max(0, Math.min(1, fraction));
      if (f > 0) g.fill(new RoundRectangle2D.Double(0, 0, Math.max(h, getWidth() * f), h, h, h));
      g.dispose();
    }
  }

  public static JComponent divider() {
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(Theme.divider());
        g.fillRect(0, 0, getWidth(), 1);
      }
    };
    c.setPreferredSize(new Dimension(10, 1));
    return c;
  }

  /** Painted icon as a component. */
  public static JComponent icon(String name, int size, Supplier<Color> color) {
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(Graphics g) {
        Icons.paint((Graphics2D) g, name, (getWidth() - size) / 2.0, (getHeight() - size) / 2.0, size, color.get(), 2);
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    return c;
  }

  /** Icon inside a rounded tinted square (metric tiles, list rows). */
  public static JComponent iconTile(String name, int box, int size, Supplier<Color> bg, Supplier<Color> fg) {
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        antialias(g);
        g.setColor(bg.get());
        g.fill(new RoundRectangle2D.Double(0, 0, box, box, 20, 20));
        Icons.paint(g, name, (box - size) / 2.0, (box - size) / 2.0, size, fg.get(), 2);
        g.dispose();
      }
    };
    c.setPreferredSize(new Dimension(box, box));
    return c;
  }

  /** A filled coloured dot. */
  public static JComponent dot(int size, Supplier<Color> color) {
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        antialias(g);
        g.setColor(color.get());
        g.fillOval((getWidth() - size) / 2, (getHeight() - size) / 2, size, size);
        g.dispose();
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    return c;
  }

  // =====================================================================
  // Scrollable page
  // =====================================================================

  /** Scroll view that tracks the viewport width so content wraps like a web page. */
  public static class Page extends Box implements Scrollable {
    public Page(LayoutManager l) {
      super(l);
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
      return 24;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
      return r.height - 48;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
      return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
      return getParent() instanceof JViewport v && v.getHeight() > getPreferredSize().height;
    }
  }

  /** Centres content up to a max width (like `mx-auto max-w-[1510px]`). */
  public static final class Centered extends Lay {
    final int max;

    public Centered(int max) {
      this.max = max;
    }

    @Override
    public int heightFor(Container c, int w) {
      int m = 0;
      for (Component k : kids(c)) m = Math.max(m, h(k, Math.min(max, w)));
      return m;
    }

    @Override
    public int prefWidth(Container c) {
      return max;
    }

    @Override
    public void layoutContainer(Container c) {
      Insets in = c.getInsets();
      int w = c.getWidth() - in.left - in.right, cw = Math.min(max, w);
      for (Component k : kids(c)) k.setBounds(in.left + (w - cw) / 2, in.top, cw, h(k, cw));
    }
  }
}
