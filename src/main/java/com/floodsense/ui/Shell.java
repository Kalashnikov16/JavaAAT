package com.floodsense.ui;

import com.floodsense.core.Weather;
import java.awt.BorderLayout;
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
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Window chrome: sidebar, header, prototype banner, alert banner, page area, footer, toast and modals (AppShell.tsx). */
public final class Shell {
  private Shell() {}

  /** A page of the app. Pages keep their own state and rebuild their view on demand. */
  public interface Page {
    String key();

    String icon();

    JComponent build();

    default void shown() {}
  }

  public static JFrame frame;
  static final Map<String, Page> PAGES = new LinkedHashMap<>();
  static Page current;
  static JPanel root, sidebar, header;
  static JScrollPane scroll;

  /** Scrolls the page to the bottom after the next layout (e.g. to reach a form). */
  static void scrollToBottom() {
    javax.swing.SwingUtilities.invokeLater(() -> javax.swing.SwingUtilities.invokeLater(() -> {
      javax.swing.JScrollBar b = scroll.getVerticalScrollBar();
      b.setValue(b.getMaximum());
    }));
  }
  static Ui.Page content;
  static JLayeredPane layers;
  static JComponent toastLayer, bellPanel;
  static final List<JComponent> MODALS = new ArrayList<>();
  static boolean rebuildQueued;
  static String alertDismissed = "";
  static boolean bannerHidden = Store.PREFS.getBoolean("bannerHidden", false);
  public static String themePref = Store.PREFS.get("theme", "system");
  public static String[] NAV = {"Overview", "My neighbourhood", "Risk explorer", "Navigator", "Route intelligence", "Community reports",
    "City operations", "Rewards"};

  public static void register(Page p) {
    PAGES.put(p.key(), p);
  }

  public static Page page(String key) {
    return PAGES.get(key);
  }

  public static void open(JFrame f) {
    frame = f;
    applyTheme();
    T.lang = Store.PREFS.get("lang", "en");
    Theme.setLanguage(T.lang);
    root = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(Theme.bg());
        g.fillRect(0, 0, getWidth(), getHeight());
      }
    };
    sidebar = new JPanel(new BorderLayout());
    sidebar.setPreferredSize(new Dimension(255, 100));
    root.add(sidebar, BorderLayout.WEST);
    JPanel main = new JPanel(new BorderLayout());
    main.setOpaque(false);
    header = new JPanel(new BorderLayout());
    header.setOpaque(false);
    main.add(header, BorderLayout.NORTH);
    content = new Ui.Page(new Ui.Centered(1510 + 72));
    scroll = new JScrollPane(content, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.setBorder(null);
    scroll.setOpaque(false);
    scroll.getViewport().setOpaque(false);
    scroll.getVerticalScrollBar().setUnitIncrement(24);
    main.add(scroll, BorderLayout.CENTER);
    root.add(main, BorderLayout.CENTER);
    f.setContentPane(root);
    layers = f.getLayeredPane();
    toastLayer = new JPanel(null);
    toastLayer.setOpaque(false);
    f.getRootPane().addComponentListener(new ComponentAdapter() {
      @Override
      public void componentResized(ComponentEvent e) {
        placeOverlays();
      }
    });
    f.getRootPane().registerKeyboardAction(e -> closeTopModal(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    Store.listen(Shell::queueRebuild);
    new Timer(60000, e -> {
      if (themePref.equals("system") && Theme.dark != systemDark()) applyThemeAndRefresh();
    }).start();
  }

  public static void navigate(String key) {
    Page p = PAGES.get(key);
    if (p == null) return;
    boolean changed = current != p;
    current = p;
    closeBell();
    rebuild();
    if (changed) {
      SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
      p.shown();
    }
  }

  public static void queueRebuild() {
    if (rebuildQueued) return;
    rebuildQueued = true;
    SwingUtilities.invokeLater(() -> {
      rebuildQueued = false;
      rebuild();
    });
  }

  /** Rebuilds the sidebar, header and the current page from state, keeping scroll position and focus where possible. */
  public static void rebuild() {
    if (frame == null || current == null) return;
    int y = scroll.getVerticalScrollBar().getValue();
    Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
    sidebar.removeAll();
    sidebar.add(buildSidebar());
    header.removeAll();
    header.add(buildHeader());
    content.removeAll();
    Ui.Box inner = Ui.col(0).pad(32, 36, 28, 36);
    JComponent banner = alertBanner();
    if (banner != null) inner.add(banner, Ui.gap(20));
    inner.add(current.build());
    inner.add(Ui.gap(40), footer());
    inner.add(Ui.gap(80));
    content.add(inner);
    root.revalidate();
    root.repaint();
    placeOverlays();
    SwingUtilities.invokeLater(() -> {
      scroll.getVerticalScrollBar().setValue(y);
      if (focus != null && focus.isShowing() && !focus.isFocusOwner()) focus.requestFocusInWindow();
    });
    frame.setTitle(current.key().equals("Overview") ? "FloodSense | " + T.t("Urban Flood Intelligence") : T.t(current.key()) + " · FloodSense");
  }

  // =====================================================================
  // Theme
  // =====================================================================

  static boolean systemDark() {
    try {
      Process p = new ProcessBuilder("defaults", "read", "-g", "AppleInterfaceStyle").redirectErrorStream(true).start();
      String out = new String(p.getInputStream().readAllBytes()).trim();
      p.waitFor();
      return out.equalsIgnoreCase("Dark");
    } catch (Exception e) {
      return false;
    }
  }

  static void applyTheme() {
    Theme.dark = switch (themePref) {
      case "dark" -> true;
      case "light" -> false;
      default -> systemDark();
    };
    if (frame != null) frame.getRootPane().putClientProperty("apple.awt.windowAppearance", Theme.dark ? "NSAppearanceNameDarkAqua" : "NSAppearanceNameAqua");
  }

  static void applyThemeAndRefresh() {
    applyTheme();
    rebuild();
    for (JComponent m : MODALS) m.repaint();
  }

  public static void setTheme(String pref) {
    themePref = pref;
    Store.PREFS.put("theme", pref);
    applyThemeAndRefresh();
  }

  public static void setLanguage(String lang) {
    T.lang = lang;
    Store.PREFS.put("lang", lang);
    Theme.setLanguage(lang);
    rebuild();
  }

  // =====================================================================
  // Sidebar
  // =====================================================================

  static final Color SIDE_TEXT = Theme.hex("#b4c3d6"), SIDE_SUB = Theme.hex("#a9bbd2");

  static JComponent buildSidebar() {
    JPanel side = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(Theme.sidebar());
        g.fillRect(0, 0, getWidth(), getHeight());
      }
    };
    // Logo.
    JComponent logo = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        g.setColor(Theme.alpha(Theme.tw("blue-500"), 0.15));
        g.fill(new RoundRectangle2D.Double(24, 16, 40, 40, 24, 24));
        Icons.paint(g, "Droplets", 32, 24, 24, Theme.tw("sky-300"), 2.4);
        g.setFont(Theme.heading(21, 800));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Color.WHITE);
        g.drawString("flood", 76, 38);
        int fw = fm.stringWidth("flood");
        g.setFont(Theme.font(21, 400).deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING, -0.02f)));
        g.setColor(SIDE_SUB);
        g.drawString("sense", 76 + fw, 38);
        g.setFont(Theme.tracked(10, 600, 0.17));
        g.drawString(T.t("URBAN INTELLIGENCE"), 77, 53);
        g.setColor(new Color(255, 255, 255, 25));
        g.fillRect(0, 71, getWidth(), 1);
        g.dispose();
      }
    };
    logo.setPreferredSize(new Dimension(255, 72));
    side.add(logo, BorderLayout.NORTH);

    Ui.Box nav = Ui.col(4).pad(24, 16, 0, 16);
    for (String key : NAV) {
      Page p = PAGES.get(key);
      if (p == null) continue;
      String badge = key.equals("Community reports") ? String.valueOf(Store.reports.size()) : null;
      nav.add(navItem(key, p.icon(), current == p, badge, () -> navigate(key), 13, 600, 18));
    }
    SideBody body = new SideBody();
    body.add(nav, BorderLayout.NORTH);

    Ui.Box bottom = Ui.col(0).pad(24, 16, 24, 16);
    bottom.add(sideLabel("Appearance"), Ui.gap(6));
    Ui.Segmented theme = new Ui.Segmented(themePref, Shell::setTheme).item("system", "System", "Monitor").item("light", "Light", "Sun")
        .item("dark", "Dark", "Moon").size(40, 12);
    theme.fill = true;
    theme.activeText = () -> Color.WHITE;
    sideSegmented(theme);
    bottom.add(theme, Ui.gap(16));
    bottom.add(sideLabel("Language"), Ui.gap(6));
    Ui.Select lang = new Ui.Select(T.lang, Shell::setLanguage).rawOpt("en", "English").rawOpt("kn", "ಕನ್ನಡ").rawOpt("hi", "हिन्दी");
    lang.setBorder(BorderFactory.createEmptyBorder());
    JComponent langBox = darkSelect(lang);
    bottom.add(langBox, Ui.gap(16));
    boolean live = Store.live();
    Ui.Surface status = Ui.card(() -> new Color(255, 255, 255, 11), () -> new Color(255, 255, 255, 25), 12, 16, 4,
        Ui.row(8, Ui.dot(8, () -> live ? Theme.tw("emerald-400") : Theme.tw("sky-400")),
            Ui.text(live ? "Live observations" : "Simulation", Theme.font(12, 600), () -> Color.WHITE)),
        Ui.col(0, Ui.text(live ? "Provider rainfall and community reports · no active sensors" : "What-if rainfall scenarios · no active sensors",
            Theme.font(12, 400), () -> SIDE_TEXT).lh(1.65)).pad(0, 16, 0, 0));
    bottom.add(status, Ui.gap(16));
    bottom.add(navItem("About this prototype", "Info", current != null && current.key().equals("About this prototype"), null,
        () -> navigate("About this prototype"), 12, 400, 16));
    bottom.add(Ui.gap(12));
    JComponent foot = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        g.setColor(new Color(255, 255, 255, 25));
        g.fillRect(0, 0, getWidth(), 1);
        g.setFont(Theme.font(12, 400));
        g.setColor(SIDE_SUB);
        g.drawString("FloodSense", 0, 30);
        String v = "v1.1 · " + T.t("Demo");
        g.drawString(v, getWidth() - g.getFontMetrics().stringWidth(v), 30);
        g.dispose();
      }
    };
    foot.setPreferredSize(new Dimension(200, 36));
    bottom.add(foot);
    body.add(bottom, BorderLayout.SOUTH);
    JScrollPane sp = new JScrollPane(body, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    sp.setBorder(BorderFactory.createEmptyBorder());
    sp.setOpaque(false);
    sp.getViewport().setOpaque(false);
    sp.getVerticalScrollBar().setUnitIncrement(16);
    sp.getVerticalScrollBar().setPreferredSize(new Dimension(0, 0));
    sp.getVerticalScrollBar().setOpaque(false);
    side.add(sp, BorderLayout.CENTER);
    return side;
  }

  /** Sidebar body: nav at the top, settings at the bottom; scrolls when the window is too short (overflow-y-auto). */
  static final class SideBody extends JPanel implements javax.swing.Scrollable {
    SideBody() {
      super(new BorderLayout());
      setOpaque(false);
    }

    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) {
      return 16;
    }

    public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) {
      return r.height;
    }

    public boolean getScrollableTracksViewportWidth() {
      return true;
    }

    public boolean getScrollableTracksViewportHeight() {
      return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
  }

  static JComponent sideLabel(String s) {
    return Ui.col(0, Ui.text(s, Theme.tracked(11, 600, 0.14), () -> SIDE_SUB).upper()).pad(0, 4, 0, 4);
  }

  static void sideSegmented(Ui.Segmented s) {
    // Paint the theme switch in sidebar colours.
    s.putClientProperty("sidebar", true);
  }

  static JComponent darkSelect(Ui.Select s) {
    JComponent wrap = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        g.setColor(new Color(255, 255, 255, 15));
        g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 24, 24));
        g.setColor(new Color(255, 255, 255, 25));
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 24, 24));
        g.setFont(Theme.font(12, 600));
        g.setColor(Color.WHITE);
        String cur = s.current();
        if (g.getFont().canDisplayUpTo(cur) != -1) g.setFont(new Font(Font.DIALOG, Font.BOLD, 12));
        g.drawString(cur, 12, getHeight() / 2 + 4);
        Icons.paint(g, "ChevronDown", getWidth() - 28, getHeight() / 2.0 - 7, 14, Color.WHITE, 2);
        g.dispose();
      }
    };
    wrap.setPreferredSize(new Dimension(200, 44));
    // The select itself is never shown; its menu opens under this visible box.
    Ui.onClick(wrap, () -> s.open(wrap));
    wrap.setLayout(null);
    return wrap;
  }

  static JComponent navItem(String label, String icon, boolean active, String badge, Runnable go, float size, int weight, int iconSize) {
    String text = T.t(label);
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        boolean hov = Ui.hover(this);
        if (active || hov) {
          g.setColor(active ? Theme.hex("#263c5d") : new Color(255, 255, 255, 13));
          g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 24, 24));
        }
        Color fg = active || hov ? Color.WHITE : SIDE_TEXT;
        Icons.paint(g, icon, 12, (getHeight() - iconSize) / 2.0, iconSize, fg, 2);
        g.setFont(Theme.font(size, weight));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(fg);
        g.drawString(text, 12 + iconSize + (iconSize >= 18 ? 12 : 8), getHeight() / 2 + (fm.getAscent() - fm.getDescent()) / 2);
        if (badge != null) {
          g.setFont(Theme.font(12, 400));
          fm = g.getFontMetrics();
          int bw = fm.stringWidth(badge) + 12;
          g.setColor(new Color(255, 255, 255, 25));
          g.fill(new RoundRectangle2D.Double(getWidth() - 12 - bw, getHeight() / 2.0 - 10, bw, 20, 12, 12));
          g.setColor(fg);
          g.drawString(badge, getWidth() - 12 - bw + 6, getHeight() / 2 + 4);
        }
        g.dispose();
      }
    };
    c.setPreferredSize(new Dimension(223, 44));
    Ui.hoverable(c);
    Ui.onClick(c, go);
    return c;
  }

  // =====================================================================
  // Header
  // =====================================================================

  static Ui.IconBtn bell;

  static JComponent buildHeader() {
    Ui.Box box = Ui.col(0);
    List<Weather.Alert> active = new ArrayList<>();
    for (Weather.Alert a : Store.alerts()) if (Weather.rank(a.level()) >= Weather.rank("advisory")) active.add(a);
    boolean serious = active.stream().anyMatch(a -> Weather.rank(a.level()) >= Weather.rank("watch"));
    bell = new Ui.IconBtn("Bell", 40, 18, Shell::toggleBell).radius(20);
    bell.fill = serious ? () -> Theme.ld(Theme.tw("orange-50"), Theme.alpha(Theme.tw("orange-500"), 0.15)) : Theme::panel;
    bell.stroke = serious ? () -> Theme.ld(Theme.tw("orange-200"), Theme.alpha(Theme.tw("orange-400"), 0.4)) : () -> Theme.ld("#e2e8f0", "#2e405c");
    bell.color = serious ? () -> Theme.ld(Theme.tw("orange-800"), Theme.tw("orange-200")) : () -> Theme.ld("#334155", "#cbd5e1");
    bell.hoverFill = null;
    if (!active.isEmpty()) bell.badge = String.valueOf(active.size());
    JComponent modeSwitch = modeSwitch();
    JComponent bar = new Ui.Box(new Ui.Row(12, "center", "between")) {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(Theme.ld("#ffffff", "#0e1829"));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(Theme.headerBorder());
        g.fillRect(0, getHeight() - 1, getWidth(), 1);
      }
    }.with(Ui.text(current == null ? "FloodSense" : current.key(), Theme.font(14, 700), () -> Theme.ld("#32435c", "#cbd5e1")),
        Ui.row(12, Ui.text("Bengaluru, India", Theme.font(12, 400), () -> Theme.ld("#475569", "#94a3b8")), bell, modeSwitch))
        .pad(0, 36, 1, 36);
    bar.setPreferredSize(new Dimension(100, 64));
    box.add(bar);
    if (!bannerHidden) {
      Ui.Box banner = new Ui.Box(new Ui.Row(8, "center", "start")) {
        @Override
        protected void paintComponent(Graphics g) {
          g.setColor(Theme.ld("#edf5ff", "#10223d"));
          g.fillRect(0, 0, getWidth(), getHeight());
          g.setColor(Theme.ld("#d9e7f9", "#1d3354"));
          g.fillRect(0, getHeight() - 1, getWidth(), 1);
        }
      };
      Supplier<Color> ink = () -> Theme.ld("#24496f", "#bcd3f0");
      Ui.Text msg = Ui.text("Prototype: scores, forecasts and dispatch are simulated. Not an emergency warning service.", Theme.font(12, 400), ink);
      Ui.Btn about = Ui.btn("About this prototype", null, Ui.Kind.LINK, () -> navigate("About this prototype"));
      about.customText = ink;
      Ui.Btn x = Ui.btn("", "X", Ui.Kind.GHOST, () -> {
        bannerHidden = true;
        Store.PREFS.putBoolean("bannerHidden", true);
        rebuild();
      });
      x.customText = ink;
      x.customFill = () -> Ui.hover(x) ? new Color(255, 255, 255, 150) : null;
      banner.add(Ui.icon("Info", 15, ink), Ui.flex(Ui.col(0, msg).pad(8, 0, 8, 0), 1), about, x).pad(0, 36, 0, 36);
      underline(about);
      box.add(banner);
    }
    return box;
  }

  static void underline(Ui.Btn b) {
    b.putClientProperty("underline", true);
  }

  static JComponent modeSwitch() {
    String[][] opts = {{"live", T.t("Live")}, {"simulation", T.t("Simulation")}};
    JComponent c = new JComponent() {
      int[] widths(FontMetrics fm) {
        return new int[] {fm.stringWidth(opts[0][1]) + 24 + 12, fm.stringWidth(opts[1][1]) + 24};
      }

      @Override
      public Dimension getPreferredSize() {
        int[] w = widths(getFontMetrics(Theme.font(12, 700)));
        return new Dimension(w[0] + w[1] + 8, 44);
      }

      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        g.setFont(Theme.font(12, 700));
        FontMetrics fm = g.getFontMetrics();
        int[] w = widths(fm);
        g.setColor(Theme.ld("#f1f5f9", "#16243a"));
        g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 24, 24));
        int x = 4;
        for (int i = 0; i < 2; i++) {
          boolean on = Store.mode.equals(opts[i][0]);
          if (on) {
            g.setColor(new Color(15, 23, 42, 20));
            g.fill(new RoundRectangle2D.Double(x, 5, w[i], 36, 16, 16));
            g.setColor(Theme.ld("#ffffff", "#24395a"));
            g.fill(new RoundRectangle2D.Double(x, 4, w[i], 36, 16, 16));
          }
          int tx = x + 12;
          if (i == 0) {
            g.setColor(on ? Theme.tw("emerald-500") : Theme.tw("slate-400"));
            g.fillOval(tx, 19, 6, 6);
            tx += 12;
          }
          g.setColor(on ? Theme.ld(Theme.tw("blue-800"), Theme.tw("blue-200")) : Theme.ld("#475569", "#94a3b8"));
          g.drawString(opts[i][1], tx, 22 + (fm.getAscent() - fm.getDescent()) / 2);
          x += w[i];
        }
        g.dispose();
      }
    };
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(MouseEvent e) {
        FontMetrics fm = c.getFontMetrics(Theme.font(12, 700));
        int first = fm.stringWidth(opts[0][1]) + 36 + 4;
        Store.setMode(e.getX() < first ? "live" : "simulation");
      }
    });
    return c;
  }

  // =====================================================================
  // Alerts: banner and bell
  // =====================================================================

  static JComponent alertBanner() {
    List<Weather.Alert> serious = new ArrayList<>();
    for (Weather.Alert a : Store.alerts()) if (Weather.rank(a.level()) >= Weather.rank("watch")) serious.add(a);
    if (serious.isEmpty()) return null;
    StringBuilder sig = new StringBuilder();
    for (Weather.Alert a : serious) sig.append(a.id()).append(':').append(a.level()).append(',');
    if (sig.toString().equals(alertDismissed)) return null;
    Weather.Alert top = serious.get(0);
    Supplier<Color>[] st = styles(top.level());
    String place = top.title().split(" · ")[1];
    StringBuilder head = new StringBuilder(T.t(Weather.label(top.level())));
    if (serious.size() > 1) {
      head.append(" · ");
      for (int i = 0; i < serious.size(); i++) head.append(i > 0 ? ", " : "").append(T.t(serious.get(i).title().split(" · ")[1]));
    } else head.append(" · ").append(T.t(place));
    StringBuilder reasons = new StringBuilder(serious.size() > 1 ? T.t(place) + ": " : "");
    for (int i = 0; i < top.reasons().size(); i++) reasons.append(i > 0 ? " · " : "").append(T.t(top.reasons().get(i)));
    Ui.Surface s = new Ui.Surface(new Ui.Row(12, "start", "start"), st[0], st[1], 12);
    s.pad(12, 16, 12, 12);
    String signature = sig.toString();
    Ui.Btn x = Ui.btn("", "X", Ui.Kind.GHOST, () -> {
      alertDismissed = signature;
      rebuild();
    });
    x.customText = st[2];
    x.customFill = () -> Ui.hover(x) ? new Color(255, 255, 255, 120) : null;
    x.h(36);
    s.add(Ui.col(0, Ui.gap(2), Ui.icon("TriangleAlert", 19, st[2])),
        Ui.flex(Ui.col(4, Ui.raw(head.toString(), Theme.font(13, 800), st[2]), Ui.raw(reasons.toString(), Theme.font(12, 400), st[2]),
            Ui.text(top.advice(), Theme.font(12, 400), st[2]),
            Ui.row(16, Ui.row(4, Ui.icon("Phone", 12, st[2]), Ui.raw("BBMP 1533", Theme.font(12, 600), st[2])),
                Ui.row(4, Ui.icon("Phone", 12, st[2]), Ui.raw(T.t("Emergency") + " 112", Theme.font(12, 600), st[2])))), 1),
        x);
    return s;
  }

  @SuppressWarnings("unchecked")
  public static Supplier<Color>[] styles(String level) {
    return new Supplier[] {() -> Theme.alertStyle(level)[0], () -> Theme.alertStyle(level)[1], () -> Theme.alertStyle(level)[2],
      () -> Theme.alertStyle(level)[3]};
  }

  static void toggleBell() {
    if (bellPanel != null) {
      closeBell();
      return;
    }
    List<Weather.Alert> active = new ArrayList<>();
    for (Weather.Alert a : Store.alerts()) if (Weather.rank(a.level()) >= Weather.rank("advisory")) active.add(a);
    Ui.Surface p = new Ui.Surface(new Ui.Col(8), Theme::panel, () -> Theme.ld("#e2e8f0", "#2e405c"), 16);
    p.shadow = true;
    p.pad(16);
    Ui.IconBtn close = new Ui.IconBtn("X", 36, 16, Shell::closeBell);
    p.add(Ui.rowBetween(8, Ui.text("Weather alerts", Theme.font(14, 800), Theme::text), close));
    if (active.isEmpty()) {
      p.add(Ui.card(() -> Theme.ld(Theme.tw("emerald-50"), Theme.alpha(Theme.tw("emerald-500"), 0.12)), null, 12, 12, 0,
          Ui.text("No rain alerts for monitored locations right now.", Theme.font(12, 400), () -> Theme.ld(Theme.tw("emerald-800"), Theme.tw("emerald-200")))));
    } else
      for (Weather.Alert a : active) {
        Supplier<Color>[] st = styles(a.level());
        StringBuilder r = new StringBuilder();
        for (int i = 0; i < a.reasons().size(); i++) r.append(i > 0 ? " · " : "").append(T.t(a.reasons().get(i)));
        p.add(Ui.card(st[0], st[1], 12, 12, 4, Ui.text(a.title(), Theme.font(12, 700), st[2]), Ui.raw(r.toString(), Theme.font(12, 400), st[2]),
            Ui.text(a.advice(), Theme.font(12, 400), st[2])));
      }
    String rt = Store.realtime;
    p.add(Ui.gap(4), Ui.rowTop(8, Ui.col(0, Ui.gap(5), Ui.dot(8, () -> rt.equals("connected") ? Theme.tw("emerald-600") : Theme.tw("amber-500"))),
        Ui.flex(Ui.text(rt.equals("connected") ? "Live alert channel connected: the server pushes level changes instantly."
            : "Live alert channel reconnecting; this page checks the weather every 10 minutes.", Theme.font(12, 400), Theme::muted), 1)));
    p.add(Ui.gap(4), Ui.divider(), Ui.gap(4));
    boolean on = Store.PREFS.getBoolean("desktopAlerts", false);
    p.add(Ui.secondary(on ? "Turn off desktop alerts" : "Enable desktop alerts", null, () -> {
      Store.PREFS.putBoolean("desktopAlerts", !on);
      Store.notify(on ? "Desktop alerts turned off." : "Desktop alerts are on.");
      closeBell();
    }).small());
    p.add(Ui.text("Notifies you once when a location reaches watch level or higher, while this app is open.", Theme.font(12, 400), Theme::muted).lh(1.6));
    p.add(Ui.text("Not an official warning: follow IMD, KSNDMC and BBMP advisories.", Theme.font(12, 400), Theme::muted).lh(1.6));
    bellPanel = p;
    layers.add(p, JLayeredPane.POPUP_LAYER);
    placeOverlays();
    // Click outside closes.
    SwingUtilities.invokeLater(() -> {
      if (bellPanel == null) return;
      java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(OUTSIDE, java.awt.AWTEvent.MOUSE_EVENT_MASK);
    });
  }

  static final java.awt.event.AWTEventListener OUTSIDE = ev -> {
    if (ev.getID() != MouseEvent.MOUSE_PRESSED || bellPanel == null) return;
    MouseEvent me = (MouseEvent) ev;
    Component c = me.getComponent();
    if (c != null && (SwingUtilities.isDescendingFrom(c, bellPanel) || c == bell)) return;
    SwingUtilities.invokeLater(Shell::closeBell);
  };

  static void closeBell() {
    if (bellPanel == null) return;
    layers.remove(bellPanel);
    bellPanel = null;
    java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(OUTSIDE);
    layers.repaint();
  }

  // =====================================================================
  // Footer, toast, modals
  // =====================================================================

  static JComponent footer() {
    Ui.Box f = new Ui.Box(new Ui.Flow(8, 8)) {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(Theme.ld("#e2e8f0", "#22324a"));
        g.fillRect(0, 0, getWidth(), 1);
      }
    };
    f.setLayout(new Ui.Row(8, "center", "between"));
    f.add(Ui.raw("© 2026 FloodSense · " + T.t("Urban flood intelligence concept"), Theme.font(12, 400), () -> Theme.ld("#475569", "#94a3b8")),
        Ui.text("SDG 11 · Sustainable Cities / SDG 13 · Climate Action", Theme.font(12, 400), () -> Theme.ld("#475569", "#94a3b8")));
    f.pad(20, 0, 0, 0);
    return f;
  }

  static void placeOverlays() {
    if (layers == null) return;
    int w = layers.getWidth(), h = layers.getHeight();
    if (bellPanel != null) {
      int pw = 360;
      Point p = bell != null && bell.isShowing() ? SwingUtilities.convertPoint(bell, 0, 0, layers) : new Point(w - 200, 20);
      int x = Math.max(8, Math.min(w - pw - 8, p.x + bell.getWidth() - pw));
      int ph = Math.min(h - p.y - 60, Ui.h(bellPanel, pw));
      bellPanel.setBounds(x, p.y + 46, pw, ph);
      bellPanel.revalidate();
    }
    for (JComponent m : MODALS) m.setBounds(0, 0, w, h);
    renderToast();
  }

  static JComponent toastView;

  static void renderToast() {
    if (toastView != null) layers.remove(toastView);
    toastView = null;
    Store.Toast t = Store.toast;
    if (t != null) {
      Ui.Surface s = new Ui.Surface(new Ui.Row(12, "center", "start"), () -> Theme.hex("#172942"), null, 12);
      s.pad(8, 16, 8, 8);
      s.add(Ui.maxWidth(Ui.raw(T.t(t.message()), Theme.font(14, 600), () -> Color.WHITE), 340));
      if (t.action() != null) {
        Ui.Btn a = Ui.btn(t.actionLabel(), null, Ui.Kind.GHOST, () -> {
          t.action().run();
          Store.dismissToast();
        });
        a.customText = () -> Theme.tw("sky-300");
        a.customFill = () -> Ui.hover(a) ? new Color(255, 255, 255, 25) : null;
        s.add(a);
      }
      Ui.Btn x = Ui.btn("", "X", Ui.Kind.GHOST, Store::dismissToast);
      x.customText = () -> Color.WHITE;
      x.customFill = () -> Ui.hover(x) ? new Color(255, 255, 255, 25) : null;
      s.add(x);
      int pw = Math.min(448, s.getPreferredSize().width);
      int ph = Ui.h(s, pw);
      s.setBounds(255 + 24, layers.getHeight() - ph - 24, pw, ph);
      s.doLayout();
      toastView = s;
      layers.add(s, Integer.valueOf(JLayeredPane.POPUP_LAYER + 10));
      s.validate();
    }
    layers.repaint();
  }

  /** Handle to an open dialog. */
  public static final class Modal {
    JComponent overlay;
    public Runnable onClose;

    public void close() {
      if (onClose != null) {
        Runnable r = onClose;
        onClose = null;
        r.run();
      }
      layers.remove(overlay);
      MODALS.remove(overlay);
      layers.repaint();
    }
  }

  static void closeTopModal() {
    if (bellPanel != null) {
      closeBell();
      return;
    }
    if (!MODALS.isEmpty()) {
      JComponent top = MODALS.get(MODALS.size() - 1);
      Object m = top.getClientProperty("modal");
      if (m instanceof Modal md) md.close();
    }
  }

  /** Opens a `sheet-dialog`: kicker, title, optional sub-title, close button and body. */
  public static Modal modal(String kicker, String title, String sub, JComponent body, int width) {
    Modal m = new Modal();
    Ui.Surface sheet = new Ui.Surface(new Ui.Col(0), Theme::panel, Theme::panelBorder, 20);
    sheet.shadow = true;
    sheet.pad(24);
    Ui.Box head = Ui.col(4);
    if (kicker != null) head.add(Ui.kicker(kicker));
    head.add(Ui.text(title, Theme.heading(22, 800), Theme::heading).lh(1.25));
    if (sub != null) head.add(Ui.text(sub, Theme.font(14, 400), () -> Theme.ld("#475569", "#94a3b8")));
    Ui.IconBtn x = new Ui.IconBtn("X", 44, 18, m::close);
    sheet.add(Ui.row(16, "start", "start", Ui.flex(head, 1), x), Ui.gap(20), body);
    Ui.Box scrollBody = new Ui.Page(new Ui.Col(0));
    scrollBody.add(sheet);
    JScrollPane sp = new JScrollPane(scrollBody, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    sp.setBorder(null);
    sp.setOpaque(false);
    sp.getViewport().setOpaque(false);
    JPanel overlay = new JPanel(null) {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(new Color(2, 6, 23, 140));
        g.fillRect(0, 0, getWidth(), getHeight());
      }

      @Override
      public boolean isOpaque() {
        return false;
      }

      @Override
      public void doLayout() {
        int w = Math.min(width, getWidth() - 32);
        int h = Math.min(getHeight() - 48, Ui.h(sheet, w - (sp.getVerticalScrollBar().isVisible() ? 0 : 0)) + 2);
        sp.setBounds((getWidth() - w) / 2, Math.max(24, (getHeight() - h) / 2), w, h);
        sp.doLayout();
      }
    };
    overlay.add(sp);
    overlay.addMouseListener(new MouseAdapter() {});
    overlay.putClientProperty("modal", m);
    m.overlay = overlay;
    MODALS.add(overlay);
    layers.add(overlay, Integer.valueOf(JLayeredPane.MODAL_LAYER + MODALS.size()));
    overlay.setBounds(0, 0, layers.getWidth(), layers.getHeight());
    overlay.validate();
    overlay.repaint();
    SwingUtilities.invokeLater(() -> focusFirst(sheet));
    return m;
  }

  static void focusFirst(Container c) {
    for (Component k : c.getComponents()) {
      if (k instanceof javax.swing.text.JTextComponent || k instanceof Ui.Select) {
        k.requestFocusInWindow();
        return;
      }
      if (k instanceof Container kk) {
        focusFirst(kk);
      }
    }
  }

  /** Simple confirm dialog. */
  public static void confirm(String title, String message, String ok, Runnable onOk) {
    Modal[] m = new Modal[1];
    Ui.Box body = Ui.col(20, Ui.text(message, Theme.font(14, 400), Theme::body).lh(1.6),
        Ui.row(8, "center", "end", Ui.secondary("Cancel", null, () -> m[0].close()), Ui.btn(ok, null, Ui.Kind.DANGER, () -> {
          m[0].close();
          onOk.run();
        })));
    m[0] = modal(null, title, null, body, 440);
  }

  static Rectangle bounds() {
    return layers.getBounds();
  }

  static Insets none() {
    return new Insets(0, 0, 0, 0);
  }
}
