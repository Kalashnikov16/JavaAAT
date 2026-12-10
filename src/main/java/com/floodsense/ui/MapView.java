package com.floodsense.ui;

import com.floodsense.core.Net;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Slippy map with OpenStreetMap tiles (the web app's Leaflet maps), markers, lines and circles. */
public class MapView extends JPanel implements Ui.HFW {
  public static final String TILE_URL = "https://tile.openstreetmap.org/%d/%d/%d.png";
  static final Path CACHE = Path.of(System.getProperty("user.home"), "Library", "Caches", "FloodSense", "tiles");
  static final ExecutorService LOADER = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "tiles");
    t.setDaemon(true);
    return t;
  });
  static final Map<String, BufferedImage> MEM = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
      return size() > 500;
    }
  });
  static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
  static final Set<MapView> LIVE = Collections.newSetFromMap(Collections.synchronizedMap(new java.util.WeakHashMap<>()));

  double lat = 12.97, lng = 77.62;
  int zoom = 11;
  int minZoom = 9, maxZoom = 18;
  int fixedHeight;
  public int radius = 16;
  public final List<Layer> layers = new ArrayList<>();
  Point dragFrom;
  double[] dragCentre;
  Object hoverItem;
  Point hoverAt;
  boolean userMoved;
  public Runnable onMoved;
  public java.util.function.BiConsumer<Double, Double> onMapClick;

  public interface Layer {
    void paint(Graphics2D g, MapView m);

    /** Return a hit object for the screen point, or null. */
    default Object hit(MapView m, Point p) {
      return null;
    }

    default void click(Object hit) {}

    default String tooltip(Object hit) {
      return null;
    }
  }

  public MapView(int height) {
    this.fixedHeight = height;
    setLayout(new Anchors());
    setOpaque(false);
    LIVE.add(this);
    MouseAdapter m = new MouseAdapter() {
      @Override
      public void mousePressed(MouseEvent e) {
        dragFrom = e.getPoint();
        dragCentre = new double[] {wx(lng), wy(lat)};
      }

      @Override
      public void mouseDragged(MouseEvent e) {
        if (dragFrom == null) return;
        double x = dragCentre[0] - (e.getX() - dragFrom.x), y = dragCentre[1] - (e.getY() - dragFrom.y);
        lng = toLng(x);
        lat = toLat(y);
        userMoved = true;
        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        repaint();
      }

      @Override
      public void mouseReleased(MouseEvent e) {
        boolean moved = dragFrom != null && dragFrom.distance(e.getPoint()) > 3;
        dragFrom = null;
        setCursor(Cursor.getDefaultCursor());
        if (moved && onMoved != null) onMoved.run();
        if (!moved && e.getButton() == MouseEvent.BUTTON1) {
          for (int i = layers.size() - 1; i >= 0; i--) {
            Object h = layers.get(i).hit(MapView.this, e.getPoint());
            if (h != null) {
              layers.get(i).click(h);
              return;
            }
          }
          if (e.getClickCount() == 2) zoomAt(e.getPoint(), 1);
          else if (onMapClick != null) {
            double[] ll = toLatLng(e.getX(), e.getY());
            onMapClick.accept(ll[0], ll[1]);
          }
        }
      }

      @Override
      public void mouseMoved(MouseEvent e) {
        Object found = null;
        for (int i = layers.size() - 1; i >= 0 && found == null; i--) {
          Object h = layers.get(i).hit(MapView.this, e.getPoint());
          if (h != null) found = new Object[] {layers.get(i), h};
        }
        hoverItem = found;
        hoverAt = e.getPoint();
        setCursor(Cursor.getPredefinedCursor(found != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        repaint();
      }

      @Override
      public void mouseExited(MouseEvent e) {
        hoverItem = null;
        repaint();
      }

      double wheel;

      @Override
      public void mouseWheelMoved(MouseWheelEvent e) {
        wheel += e.getPreciseWheelRotation();
        if (Math.abs(wheel) >= 3) {
          zoomAt(e.getPoint(), wheel < 0 ? 1 : -1);
          wheel = 0;
        }
      }
    };
    addMouseListener(m);
    addMouseMotionListener(m);
    addMouseWheelListener(m);
    // Zoom control (Leaflet-like) bottom-right.
    Ui.IconBtn plus = zoomBtn("Plus", () -> zoomAt(null, 1)), minus = zoomBtn("Minus", () -> zoomAt(null, -1));
    Ui.Box zc = Ui.col(0, plus, minus);
    zc.putClientProperty("anchor", "br");
    zc.putClientProperty("margin", new Insets(0, 0, 26, 12));
    add(zc);
  }

  Ui.IconBtn zoomBtn(String icon, Runnable r) {
    Ui.IconBtn b = new Ui.IconBtn(icon, 32, 16, r).radius(8);
    b.fill = () -> Theme.ld("#ffffff", "#16243a");
    b.stroke = () -> Theme.ld("#cfd8e3", "#2e405c");
    b.color = () -> Theme.ld("#334155", "#e2e8f0");
    b.hoverFill = () -> Theme.ld("#f4f4f4", "#1b2c46");
    return b;
  }

  /** Adds an overlay component at a corner: "tl", "tr", "bl", "br". */
  public MapView overlay(JComponent c, String anchor, int top, int left, int bottom, int right) {
    c.putClientProperty("anchor", anchor);
    c.putClientProperty("margin", new Insets(top, left, bottom, right));
    add(c, 0);
    return this;
  }

  static final class Anchors implements LayoutManager {
    @Override
    public void addLayoutComponent(String n, Component c) {}

    @Override
    public void removeLayoutComponent(Component c) {}

    @Override
    public Dimension preferredLayoutSize(java.awt.Container c) {
      return new Dimension(300, 300);
    }

    @Override
    public Dimension minimumLayoutSize(java.awt.Container c) {
      return new Dimension(0, 0);
    }

    @Override
    public void layoutContainer(java.awt.Container c) {
      for (Component k : c.getComponents()) {
        if (!(k instanceof JComponent j)) continue;
        String a = String.valueOf(j.getClientProperty("anchor"));
        Insets m = j.getClientProperty("margin") instanceof Insets i ? i : new Insets(10, 10, 10, 10);
        int w = Math.min(k.getPreferredSize().width, c.getWidth() - m.left - m.right);
        int h = Ui.h(k, w);
        int x = a.endsWith("r") ? c.getWidth() - m.right - w : m.left;
        int y = a.startsWith("b") ? c.getHeight() - m.bottom - h : m.top;
        k.setBounds(x, y, w, h);
      }
    }
  }

  @Override
  public int heightFor(int w) {
    return fixedHeight;
  }

  @Override
  public Dimension getPreferredSize() {
    return new Dimension(400, fixedHeight);
  }

  public void setHeight(int h) {
    fixedHeight = h;
    revalidate();
  }

  // ---------- projection ----------
  double scale() {
    return 256 * Math.pow(2, zoom);
  }

  double wx(double lon) {
    return (lon + 180) / 360 * scale();
  }

  double wy(double la) {
    double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, la))));
    return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * scale();
  }

  double toLng(double x) {
    return x / scale() * 360 - 180;
  }

  double toLat(double y) {
    double n = Math.PI - 2 * Math.PI * y / scale();
    return Math.toDegrees(Math.atan(Math.sinh(n)));
  }

  public Point2D.Double screen(double la, double lo) {
    return new Point2D.Double(wx(lo) - wx(lng) + getWidth() / 2.0, wy(la) - wy(lat) + getHeight() / 2.0);
  }

  public double[] toLatLng(int sx, int sy) {
    double x = wx(lng) + sx - getWidth() / 2.0, y = wy(lat) + sy - getHeight() / 2.0;
    return new double[] {toLat(y), toLng(x)};
  }

  public double metersPerPixel() {
    return 156543.03392 * Math.cos(Math.toRadians(lat)) / Math.pow(2, zoom);
  }

  public int zoom() {
    return zoom;
  }

  public boolean userMoved() {
    return userMoved;
  }

  public void setView(double la, double lo, int z) {
    lat = la;
    lng = lo;
    zoom = Math.max(minZoom, Math.min(maxZoom, z));
    repaint();
  }

  public void zoomAt(Point p, int delta) {
    int nz = Math.max(minZoom, Math.min(maxZoom, zoom + delta));
    if (nz == zoom) return;
    if (p != null) {
      double[] before = toLatLng(p.x, p.y);
      zoom = nz;
      Point2D.Double after = screen(before[0], before[1]);
      double cx = wx(lng) + (after.x - p.x), cy = wy(lat) + (after.y - p.y);
      lng = toLng(cx);
      lat = toLat(cy);
    } else zoom = nz;
    userMoved = true;
    repaint();
    if (onMoved != null) onMoved.run();
  }

  /** Fit all points (lat, lng pairs) with padding. Waits for a size if needed. */
  public void fit(List<double[]> pts, int pad, int maxZ) {
    if (pts.isEmpty()) return;
    if (getWidth() <= 0) {
      SwingUtilities.invokeLater(() -> {
        if (getWidth() > 0) fit(pts, pad, maxZ);
        else {
          double[] c = bounds(pts);
          setView((c[0] + c[1]) / 2, (c[2] + c[3]) / 2, Math.min(maxZ, 12));
        }
      });
      return;
    }
    double[] b = bounds(pts);
    int z = maxZ;
    for (; z > minZoom; z--) {
      zoom = z;
      double w = wx(b[3]) - wx(b[2]), h = wy(b[0]) - wy(b[1]);
      if (w <= getWidth() - 2 * pad && h <= getHeight() - 2 * pad) break;
    }
    zoom = z;
    double cx = (wx(b[2]) + wx(b[3])) / 2, cy = (wy(b[0]) + wy(b[1])) / 2;
    lng = toLng(cx);
    lat = toLat(cy);
    repaint();
  }

  static double[] bounds(List<double[]> pts) {
    double minLa = 90, maxLa = -90, minLo = 180, maxLo = -180;
    for (double[] p : pts) {
      minLa = Math.min(minLa, p[0]);
      maxLa = Math.max(maxLa, p[0]);
      minLo = Math.min(minLo, p[1]);
      maxLo = Math.max(maxLo, p[1]);
    }
    return new double[] {minLa, maxLa, minLo, maxLo};
  }

  // ---------- tiles ----------
  BufferedImage tile(int z, int x, int y) {
    int n = 1 << z;
    if (y < 0 || y >= n) return null;
    x = ((x % n) + n) % n;
    String key = z + "/" + x + "/" + y + (Theme.dark ? "d" : "");
    BufferedImage img = MEM.get(key);
    if (img != null) return img;
    if (PENDING.add(key)) {
      final int fx = x;
      final boolean dark = Theme.dark;
      LOADER.submit(() -> {
        try {
          Path file = CACHE.resolve(z + "/" + fx + "/" + y + ".png");
          byte[] bytes;
          if (Files.exists(file) && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < 14L * 86400000) {
            bytes = Files.readAllBytes(file);
          } else {
            bytes = Net.getBytes(String.format(TILE_URL, z, fx, y), 10000);
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
          }
          BufferedImage raw = ImageIO.read(new ByteArrayInputStream(bytes));
          if (raw != null) MEM.put(key, dark ? darken(raw) : toRgb(raw));
        } catch (Exception ignored) {
          // offline: tile stays blank
        } finally {
          PENDING.remove(key);
          SwingUtilities.invokeLater(() -> {
            synchronized (LIVE) {
              for (MapView m : LIVE) m.repaint();
            }
          });
        }
      });
    }
    return null;
  }

  static BufferedImage toRgb(BufferedImage src) {
    BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.drawImage(src, 0, 0, null);
    g.dispose();
    return out;
  }

  /** Dark map: invert lightness while keeping hues (CSS invert + hue-rotate(180deg)). */
  static BufferedImage darken(BufferedImage src) {
    BufferedImage out = toRgb(src);
    float[] hsb = new float[3];
    for (int y = 0; y < out.getHeight(); y++)
      for (int x = 0; x < out.getWidth(); x++) {
        int p = out.getRGB(x, y);
        Color.RGBtoHSB((p >> 16) & 255, (p >> 8) & 255, p & 255, hsb);
        float b = 1 - hsb[2] * (1 - hsb[1] * 0.5f);
        b = 0.08f + b * 0.82f;
        out.setRGB(x, y, Color.HSBtoRGB(hsb[0], hsb[1] * 0.6f, Math.max(0, Math.min(1, b))));
      }
    return out;
  }

  @Override
  protected void paintComponent(Graphics g0) {
    Graphics2D g = (Graphics2D) g0.create();
    Ui.antialias(g);
    int w = getWidth(), h = getHeight();
    Shape clip = new RoundRectangle2D.Double(0, 0, w, h, radius * 2, radius * 2);
    g.clip(clip);
    g.setColor(Theme.ld("#e8edf2", "#0d1626"));
    g.fillRect(0, 0, w, h);
    double ox = wx(lng) - w / 2.0, oy = wy(lat) - h / 2.0;
    int x0 = (int) Math.floor(ox / 256), y0 = (int) Math.floor(oy / 256);
    int x1 = (int) Math.floor((ox + w) / 256), y1 = (int) Math.floor((oy + h) / 256);
    for (int tx = x0; tx <= x1; tx++)
      for (int ty = y0; ty <= y1; ty++) {
        BufferedImage img = tile(zoom, tx, ty);
        int sx = (int) Math.round(tx * 256 - ox), sy = (int) Math.round(ty * 256 - oy);
        if (img != null) g.drawImage(img, sx, sy, 256, 256, null);
        else {
          // Use a scaled parent tile while loading.
          int pz = zoom - 1;
          BufferedImage parent = pz >= 0 ? MEM.get(pz + "/" + Math.floorMod(tx >> 1, 1 << pz) + "/" + (ty >> 1) + (Theme.dark ? "d" : "")) : null;
          if (parent != null) {
            int qx = (tx & 1) * 128, qy = (ty & 1) * 128;
            g.drawImage(parent, sx, sy, sx + 256, sy + 256, qx, qy, qx + 128, qy + 128, null);
          }
        }
      }
    for (Layer l : layers) l.paint(g, this);
    // Tooltip.
    if (hoverItem instanceof Object[] hv && hoverAt != null) {
      String tip = ((Layer) hv[0]).tooltip(hv[1]);
      if (tip != null) paintTip(g, tip, hoverAt.x, hoverAt.y - 14);
    }
    // Attribution.
    g.setFont(Theme.font(10, 400));
    FontMetrics fm = g.getFontMetrics();
    String attr = "© OpenStreetMap contributors";
    int aw = fm.stringWidth(attr) + 10;
    g.setColor(Theme.ld(new Color(255, 255, 255, 205), new Color(15, 23, 42, 205)));
    g.fillRect(w - aw, h - 16, aw, 16);
    g.setColor(Theme.ld("#334155", "#cbd5e1"));
    g.drawString(attr, w - aw + 5, h - 4);
    g.dispose();
  }

  @Override
  protected void paintChildren(Graphics g) {
    super.paintChildren(g);
  }

  @Override
  protected void paintBorder(Graphics g0) {
    Graphics2D g = (Graphics2D) g0.create();
    Ui.antialias(g);
    g.setColor(Theme.panelBorder());
    g.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, radius * 2, radius * 2));
    g.dispose();
  }

  static void paintTip(Graphics2D g, String tip, int x, int y) {
    String[] lines = tip.split("\n");
    g.setFont(Theme.font(12, 500));
    FontMetrics fm = g.getFontMetrics();
    int tw = 0;
    for (String l : lines) tw = Math.max(tw, fm.stringWidth(l));
    int th = lines.length * 17 + 10;
    int bx = x - tw / 2 - 9, by = y - th;
    g.setColor(new Color(0, 0, 0, 40));
    g.fill(new RoundRectangle2D.Double(bx, by + 2, tw + 18, th, 10, 10));
    g.setColor(Theme.ld("#ffffff", "#16243a"));
    g.fill(new RoundRectangle2D.Double(bx, by, tw + 18, th, 10, 10));
    g.setColor(Theme.text());
    for (int i = 0; i < lines.length; i++) {
      if (i == 0) g.setFont(Theme.font(12, 700));
      else g.setFont(Theme.font(12, 400));
      g.drawString(lines[i], bx + 9, by + 18 + i * 17);
    }
  }

  // =====================================================================
  // Layers
  // =====================================================================

  public static final class Marker {
    public double lat, lng;
    public Supplier<Color> fill;
    public Color ink = Color.WHITE;
    public String label;
    public int size = 44;
    public boolean selected, badge;
    public String tooltip;
    public Runnable onClick;
    public String icon;

    public Marker(double lat, double lng, Supplier<Color> fill, String label) {
      this.lat = lat;
      this.lng = lng;
      this.fill = fill;
      this.label = label;
    }
  }

  /** Round markers with a white border and centred label (the risk maps' score bubbles). */
  public static class Markers implements Layer {
    public final List<Marker> items = new ArrayList<>();

    @Override
    public void paint(Graphics2D g, MapView m) {
      for (Marker k : items) {
        Point2D.Double p = m.screen(k.lat, k.lng);
        double r = k.size / 2.0;
        g.setColor(new Color(15, 23, 42, 50));
        g.fill(new Ellipse2D.Double(p.x - r, p.y - r + 2, k.size, k.size));
        if (k.selected) {
          g.setColor(Theme.hex("#1e4ed8"));
          g.fill(new Ellipse2D.Double(p.x - r - 4, p.y - r - 4, k.size + 8, k.size + 8));
        }
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(p.x - r, p.y - r, k.size, k.size));
        g.setColor(k.fill.get());
        g.fill(new Ellipse2D.Double(p.x - r + 3, p.y - r + 3, k.size - 6, k.size - 6));
        if (k.icon != null) Icons.paint(g, k.icon, p.x - 8, p.y - 8, 16, k.ink, 2.4);
        if (k.label != null) {
          g.setFont(Theme.font(k.size >= 40 ? 13 : 11, 800));
          FontMetrics fm = g.getFontMetrics();
          g.setColor(k.ink);
          g.drawString(k.label, (float) (p.x - fm.stringWidth(k.label) / 2.0), (float) (p.y + (fm.getAscent() - fm.getDescent()) / 2.0));
        }
        if (k.badge) {
          double bx = p.x + r - 10, by = p.y - r - 4;
          g.setColor(Color.WHITE);
          g.fill(new Ellipse2D.Double(bx - 1, by - 1, 18, 18));
          g.setColor(Theme.hex("#7f1d1d"));
          g.fill(new Ellipse2D.Double(bx + 1, by + 1, 14, 14));
          g.setColor(Color.WHITE);
          g.setFont(Theme.font(10, 800));
          g.drawString("!", (float) (bx + 6.5), (float) (by + 12));
        }
      }
    }

    @Override
    public Object hit(MapView m, Point pt) {
      for (int i = items.size() - 1; i >= 0; i--) {
        Marker k = items.get(i);
        if (m.screen(k.lat, k.lng).distance(pt) <= k.size / 2.0 + 2) return k;
      }
      return null;
    }

    @Override
    public void click(Object hit) {
      if (((Marker) hit).onClick != null) ((Marker) hit).onClick.run();
    }

    @Override
    public String tooltip(Object hit) {
      return ((Marker) hit).tooltip;
    }
  }

  public static final class Line {
    public List<double[]> coords;
    public Supplier<Color> color;
    public float width;
    public boolean dashed;
    public float opacity = 1;
    public String tooltip;
    public Runnable onClick;

    public Line(List<double[]> coords, Supplier<Color> color, float width, boolean dashed) {
      this.coords = coords;
      this.color = color;
      this.width = width;
      this.dashed = dashed;
    }
  }

  public static class Lines implements Layer {
    public final List<Line> items = new ArrayList<>();

    Path2D path(MapView m, Line l) {
      Path2D.Double p = new Path2D.Double();
      boolean first = true;
      for (double[] c : l.coords) {
        Point2D.Double s = m.screen(c[0], c[1]);
        if (first) p.moveTo(s.x, s.y);
        else p.lineTo(s.x, s.y);
        first = false;
      }
      return p;
    }

    @Override
    public void paint(Graphics2D g, MapView m) {
      for (Line l : items) {
        if (l.coords.size() < 2) continue;
        Color c = l.color.get();
        g.setColor(l.opacity < 1 ? Theme.alpha(c, l.opacity) : c);
        g.setStroke(l.dashed ? new BasicStroke(l.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10, new float[] {l.width * 1.4f, l.width * 1.6f}, 0)
            : new BasicStroke(l.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path(m, l));
      }
      g.setStroke(new BasicStroke(1));
    }

    @Override
    public Object hit(MapView m, Point pt) {
      for (int i = items.size() - 1; i >= 0; i--) {
        Line l = items.get(i);
        if (l.tooltip == null && l.onClick == null) continue;
        Shape s = new BasicStroke(Math.max(10, l.width + 6)).createStrokedShape(path(m, l));
        if (s.contains(pt)) return l;
      }
      return null;
    }

    @Override
    public void click(Object hit) {
      if (((Line) hit).onClick != null) ((Line) hit).onClick.run();
    }

    @Override
    public String tooltip(Object hit) {
      return ((Line) hit).tooltip;
    }
  }

  public static final class Circle {
    public double lat, lng;
    public double radiusPx, radiusM;
    public Supplier<Color> fill, stroke;
    public float fillOpacity = 0.85f, strokeWidth = 1.5f;
    public String tooltip;
    public Runnable onClick;

    public Circle(double lat, double lng, double radiusPx, double radiusM, Supplier<Color> fill, Supplier<Color> stroke) {
      this.lat = lat;
      this.lng = lng;
      this.radiusPx = radiusPx;
      this.radiusM = radiusM;
      this.fill = fill;
      this.stroke = stroke;
    }

    double r(MapView m) {
      return radiusM > 0 ? radiusM / m.metersPerPixel() : radiusPx;
    }
  }

  public static class Circles implements Layer {
    public final List<Circle> items = new ArrayList<>();

    @Override
    public void paint(Graphics2D g, MapView m) {
      Rectangle view = new Rectangle(-50, -50, m.getWidth() + 100, m.getHeight() + 100);
      for (Circle c : items) {
        Point2D.Double p = m.screen(c.lat, c.lng);
        if (!view.contains(p)) continue;
        double r = c.r(m);
        Ellipse2D e = new Ellipse2D.Double(p.x - r, p.y - r, 2 * r, 2 * r);
        if (c.fill != null) {
          g.setColor(Theme.alpha(c.fill.get(), c.fillOpacity));
          g.fill(e);
        }
        if (c.stroke != null) {
          g.setColor(c.stroke.get());
          g.setStroke(new BasicStroke(c.strokeWidth));
          g.draw(e);
        }
      }
      g.setStroke(new BasicStroke(1));
    }

    @Override
    public Object hit(MapView m, Point pt) {
      for (int i = items.size() - 1; i >= 0; i--) {
        Circle c = items.get(i);
        if (c.tooltip == null && c.onClick == null) continue;
        if (m.screen(c.lat, c.lng).distance(pt) <= Math.max(6, c.r(m) + 2)) return c;
      }
      return null;
    }

    @Override
    public void click(Object hit) {
      if (((Circle) hit).onClick != null) ((Circle) hit).onClick.run();
    }

    @Override
    public String tooltip(Object hit) {
      return ((Circle) hit).tooltip;
    }
  }

  /** Small chip overlay ("Model · live rainfall"). */
  public static JComponent chip(String text, String icon) {
    Ui.Pill p = new Ui.Pill(T.t(text), () -> Theme.ld(new Color(255, 255, 255, 235), new Color(18, 30, 49, 235)), Theme::body)
        .stroke(Theme::panelBorder).size(12, 30).font(Theme.font(12, 600));
    if (icon != null) p.icon(icon);
    return p;
  }
}
