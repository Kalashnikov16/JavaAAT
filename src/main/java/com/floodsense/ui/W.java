package com.floodsense.ui;

import com.floodsense.core.Demo;
import com.floodsense.core.Places;
import com.floodsense.core.Weather;
import java.awt.Color;
import java.awt.FileDialog;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JComponent;

/** Shared page widgets (components/ui.tsx, WeatherPanel, RiskMap, RiskExplanation). */
public final class W {
  private W() {}

  public static final Supplier<Color> SLATE600 = () -> Theme.ld("#475569", "#94a3b8");
  public static final Supplier<Color> SLATE500 = () -> Theme.ld("#64748b", "#94a3b8");
  public static final Supplier<Color> SLATE700 = () -> Theme.ld("#334155", "#cbd5e1");
  public static final Supplier<Color> SLATE800 = () -> Theme.ld("#1e293b", "#e2e8f0");
  public static final Supplier<Color> BLUE700 = () -> Theme.ld("#1d4ed8", "#8ab6ff");
  public static final Supplier<Color> BORDER = () -> Theme.ld("#e2e8f0", "#22324a");

  public static String f1(double d) {
    return String.format(Locale.ROOT, "%.1f", d);
  }

  public static String pad2(int n) {
    return n < 10 ? "0" + n : String.valueOf(n);
  }

  static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"));

  public static String time(long ms) {
    return TIME.format(Instant.ofEpochMilli(ms)).toLowerCase(Locale.ROOT);
  }

  public static String ago(long ts) {
    long minutes = Math.max(0, (Store.now - ts) / 60000);
    if (minutes < 1) return T.t("Just now");
    if (minutes < 60) return T.f("{n} min ago", "n", minutes);
    if (minutes < 1440) return T.f("{n} hr ago", "n", minutes / 60);
    return T.f("{n} days ago", "n", minutes / 1440);
  }

  public static String relative(long ts) {
    long minutes = Math.max(0, (System.currentTimeMillis() - ts) / 60000);
    if (minutes < 1) return T.t("just now");
    if (minutes < 60) return T.f("{n} min ago", "n", minutes);
    if (minutes < 1440) return T.f("{n} hr ago", "n", minutes / 60);
    long d = minutes / 1440;
    return d + (d == 1 ? " day ago" : " days ago");
  }

  // ---------- headers ----------

  public static JComponent pageHeader(String title, String sub, JComponent... actions) {
    Ui.Box left = Ui.col(4, Ui.text(title, Theme.heading(28, 800), Theme::heading).lh(1.2),
        Ui.text(sub, Theme.font(14, 400), SLATE600).lh(1.45));
    Ui.Box right = Ui.row(8, actions);
    return Ui.col(0, Ui.row(16, "end", "between", Ui.flex(left, 1), right), Ui.gap(24));
  }

  public static JComponent heading(String title, String sub, JComponent action) {
    Ui.Box left = Ui.col(4, Ui.text(title, Theme.heading(16, 800), SLATE800).lh(1.35));
    if (sub != null) left.add(Ui.text(sub, Theme.font(12, 400), SLATE600).lh(1.45));
    Ui.Box row = Ui.row(12, "start", "between", Ui.flex(left, 1));
    if (action != null) row.add(action);
    return Ui.col(0, row, Ui.gap(16));
  }

  /** Text link with an arrow icon (e.g. "View all →"). */
  public static Ui.Btn link(String label, String icon, Runnable r) {
    Ui.Btn b = new Ui.Btn(label, icon, Ui.Kind.LINK, r).iconRight();
    b.fontSize = 12;
    b.customText = BLUE700;
    return b;
  }

  public static JComponent metric(String icon, String label, String value, String foot, String color) {
    String fam = switch (color) {
      case "red" -> "rose";
      case "amber" -> "amber";
      case "green" -> "emerald";
      default -> "blue";
    };
    JComponent tile = Ui.iconTile(icon, 36, 18, () -> Theme.ld(Theme.tw(fam + "-50"), Theme.alpha(Theme.tw(fam + "-500"), 0.15)),
        () -> Theme.ld(Theme.tw(fam + "-700"), Theme.tw(fam + "-300")));
    Ui.Surface s = Ui.panel(0, Ui.row(8, "start", "between", Ui.flex(Ui.text(label, Theme.font(12, 600), SLATE600), 1), tile),
        Ui.gap(2), Ui.raw(value, Theme.heading(28, 800), SLATE800).lh(1.05), Ui.gap(8), Ui.text(foot, Theme.font(12, 400), SLATE600));
    s.pad(16, 20, 16, 20);
    return s;
  }

  /** RiskBadge with severity icon. */
  public static Ui.Pill risk(int score) {
    String s = Demo.severity(score);
    String icon = switch (s) {
      case "high" -> "TriangleAlert";
      case "watch" -> "Eye";
      default -> "CircleCheck";
    };
    return Ui.status(s, Demo.severityLabel(score)).icon(icon);
  }

  public static Ui.Select areaSelect(String value, Consumer<String> onChange, boolean all, String disabledId) {
    Ui.Select s = new Ui.Select(value, onChange);
    if (all) s.opt("all", "All locations");
    List<Demo.Area> other = new ArrayList<>();
    for (Demo.Area a : Demo.AREAS) {
      if (!a.simulation()) {
        other.add(a);
        continue;
      }
      if (a.id().equals(disabledId)) s.disabledOpt(a.id(), a.name());
      else s.opt(a.id(), a.name());
    }
    if (!other.isEmpty()) {
      s.group("Neighbourhood service only");
      for (Demo.Area a : other) s.disabledOpt(a.id(), a.name());
    }
    return s;
  }

  public static Ui.Pill sourceTag() {
    if (!Store.live()) return Ui.status("unknown", "Scenario");
    if (Store.liveSource().equals("open-meteo")) return Ui.status("low", "Live · Open-Meteo weather").dot();
    if (!Store.liveStatus.equals("ready")) return Ui.status("unknown", "Live data unavailable");
    if (Store.liveSample) return Ui.status("watch", "Sample data · not live readings");
    return Ui.status("low", "Live · neighbourhood service").dot();
  }

  public static JComponent scenarioControls(boolean compact) {
    if (Store.live()) {
      long areas = Store.liveAreas.stream().filter(a -> a.rainfall() != null).count();
      String src = Store.liveSource();
      String msg = src.equals("open-meteo")
          ? T.t("Each location uses Open-Meteo model rainfall for its own coordinates (current rate and the past 3 hours) plus approved community reports.")
          : src.equals("neighbourhood") ? areas > 0
              ? T.f("Open-Meteo is unavailable, so each location uses rainfall from its nearest neighbourhood-service area ({n} reporting) and approved community reports.", "n", areas)
              : T.t("No source returned rainfall, so scores use history and approved reports only.")
          : Store.weatherStatus.equals("loading") ? T.t("Loading live readings…") : T.t("Live weather is unavailable, so scores use history and your reports only.");
      long updated = src.equals("open-meteo") ? Store.weatherUpdated : Store.liveUpdated;
      if (updated > 0) msg += " " + T.f("Updated {time}.", "time", relative(updated));
      Ui.Surface s = new Ui.Surface(new Ui.Row(12, "center", "between"), Theme::subtle, BORDER, 12);
      s.pad(12, 16, 12, 16);
      s.add(Ui.flex(Ui.col(4, Ui.align(sourceTag(), "start"), Ui.raw(msg, Theme.font(14, 400), SLATE700).lh(1.5)), 1),
          Ui.row(8, Ui.secondary("Refresh", "RefreshCw", Store::refreshLive), Ui.secondary("Explore a scenario", null, () -> Store.setMode("simulation"))));
      return s;
    }
    Demo.Scenario sc = Store.userScenario;
    Ui.Segmented seg = new Ui.Segmented(String.valueOf((int) sc.rainfall()), v -> {
      Store.userScenario = new Demo.Scenario(Double.parseDouble(v), Store.userScenario.minute(), false);
      Store.changed();
    }).size(44, 12);
    seg.fill = true;
    for (int i = 0; i < Demo.SCENARIO_VALUES.length; i++) seg.item(String.valueOf((int) Demo.SCENARIO_VALUES[i]), Demo.SCENARIO_LABELS[i], null);
    String when = sc.minute() == 0 ? T.t("Now") : T.f("+{m} min", "m", sc.minute());
    Ui.Slider slider = new Ui.Slider(0, 60, 5, sc.minute(), v -> {
      Store.userScenario = new Demo.Scenario(Store.userScenario.rainfall(), v.intValue(), false);
      Store.changed();
    });
    slider.setPreferredSize(new java.awt.Dimension(200, 44));
    Ui.Box ticks = Ui.rowBetween(0, Ui.text("Now", Theme.font(12, 400), SLATE600), Ui.raw("+15", Theme.font(12, 400), SLATE600),
        Ui.raw("+30", Theme.font(12, 400), SLATE600), Ui.raw("+45", Theme.font(12, 400), SLATE600),
        Ui.raw(T.f("+{m} min", "m", 60), Theme.font(12, 400), SLATE600));
    return Ui.col(compact ? 12 : 16,
        Ui.col(8, Ui.text("Rainfall scenario", Theme.font(12, 700), SLATE700), seg),
        Ui.col(4, Ui.rowBetween(8, Ui.text("Forecast timeline", Theme.font(12, 700), SLATE700),
            Ui.raw(when + " · " + f1(Demo.rainfallAt(sc)) + " mm/h", Theme.font(12, 600), BLUE700)), slider, ticks));
  }

  // ---------- risk explanation ----------

  public static JComponent explanation(String zone) {
    Demo.Breakdown b = Store.breakdown(zone);
    Supplier<Color> ink = () -> Theme.ld(Theme.tw("blue-900"), Theme.tw("blue-200"));
    Ui.Surface s = new Ui.Surface(new Ui.Col(12), () -> Theme.ld(new Color(239, 246, 255, 102), Theme.alpha(Theme.tw("blue-500"), 0.08)),
        () -> Theme.ld(Theme.tw("blue-200"), Theme.alpha(Theme.tw("blue-400"), 0.3)), 12);
    s.pad(12, 16, 16, 16);
    s.add(Ui.row(8, Ui.icon("HelpCircle", 16, ink), Ui.text("Why this score?", Theme.font(14, 700), ink)));
    for (Demo.Factor f : b.factors()) {
      Ui.Bar bar = new Ui.Bar(Math.min(100, f.value()) / 100, () -> Theme.tw("blue-500"), 6);
      bar.trackC = () -> Theme.ld("#e2e8f0", "#2e405c");
      s.add(Ui.col(4, Ui.rowBetween(12, Ui.flex(Ui.text(f.label(), Theme.font(12, 400), SLATE700), 1),
          Ui.raw("+" + f1(f.value()), Theme.font(12, 600), Theme::text)), bar));
    }
    String sum = b.raw() > 100 ? T.f("sum {n}, capped at 100", "n", f1(b.raw())) : T.f("sum {n}, rounded", "n", f1(b.raw()));
    JComponent line = Ui.divider();
    s.add(line, Ui.rowBetween(12, Ui.row(4, Ui.text("Score", Theme.font(14, 400), SLATE700), Ui.raw("(" + sum + ")", Theme.font(12, 400), SLATE700)),
        Ui.raw(b.total() + "/100", Theme.font(14, 700), Theme::text)));
    s.add(Ui.col(8, Ui.text("Low under 35 · Watch 35–64 · High 65 or more", Theme.font(12, 400), SLATE600),
        Ui.text("Illustrative weights and sample assumptions. Not a probability or a validated forecast.", Theme.font(12, 400), SLATE600).lh(1.65)));
    return s;
  }

  // ---------- gauge ----------

  public static JComponent gauge(int score, int size) {
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        g.setColor(Theme.track());
        g.fill(new Ellipse2D.Double(0, 0, size, size));
        g.setColor(Theme.severity(Demo.severity(score)));
        g.fill(new Arc2D.Double(0, 0, size, size, 90, -360 * score / 100.0, Arc2D.PIE));
        double inner = size * 82.0 / 105;
        g.setColor(Theme.panel());
        g.fill(new Ellipse2D.Double((size - inner) / 2, (size - inner) / 2, inner, inner));
        g.setFont(Theme.heading(30, 800));
        String n = String.valueOf(score);
        g.setColor(Theme.text());
        int w = g.getFontMetrics().stringWidth(n);
        g.drawString(n, (size - w) / 2, size / 2 + 6);
        g.setFont(Theme.font(12, 400));
        String of = T.t("of 100");
        g.setColor(SLATE600.get());
        g.drawString(of, (size - g.getFontMetrics().stringWidth(of)) / 2, size / 2 + 24);
        g.dispose();
      }
    };
    c.setPreferredSize(new java.awt.Dimension(size, size));
    return c;
  }

  // ---------- weather panel ----------

  static JComponent stat(String icon, String label, String value, String sub) {
    Ui.Surface s = Ui.card(Theme::panel, BORDER, 12, 12, 0,
        Ui.row(6, Ui.icon(icon, 14, () -> Theme.ld(Theme.tw("blue-600"), Theme.tw("blue-400"))), Ui.text(label, Theme.font(12, 600), SLATE500)),
        Ui.gap(6), Ui.raw(value, Theme.heading(20, 800), SLATE800).lh(1.25));
    if (sub != null) s.add(Ui.gap(2), Ui.raw(sub, Theme.font(12, 400), SLATE500));
    return s;
  }

  public static JComponent weatherNow(String place, Weather.LocationWeather w, Weather.Alert alert) {
    Ui.Box head = Ui.rowBetween(8, Ui.col(2, Ui.raw(T.t(place) + " · " + T.t(w.condition()), Theme.font(14, 800), SLATE800),
        Ui.raw(T.f("Model data for {time} IST", "time", time(w.observedAt())), Theme.font(12, 400), SLATE500)));
    if (alert != null) {
      Supplier<Color>[] st = Shell.styles(alert.level());
      head.add(Ui.pill(Weather.label(alert.level()), st[0], st[2]).stroke(st[1]).font(Theme.font(12, 700)).size(10, 26));
    }
    String next = T.f("Next 6 h: {mm} mm", "mm", f1(w.next6hMm())) + (w.next6hProbability() != null ? " · " + T.f("{p}% chance", "p", w.next6hProbability()) : "");
    String wind = (w.gustKmph() != null ? T.f("Gusts {kmh} km/h", "kmh", w.gustKmph()) + " · " : "") + T.f("{h}% humidity", "h", w.humidity());
    Ui.Box stats = Ui.grid(Ui.bp(2, 560, 4), 8,
        stat("Thermometer", T.t("Temperature"), f1(w.tempC()) + "°C", T.f("Feels like {temp}°C", "temp", f1(w.feelsLikeC()))),
        stat("CloudRain", T.t("Rain now"), f1(w.rateMmHr()) + " mm/hr", T.f("{mm} mm in past 3 h", "mm", f1(w.past3hMm()))),
        stat("Umbrella", T.t("Past 24 hours"), f1(w.past24hMm()) + " mm", next),
        stat("Wind", T.t("Wind · humidity"), w.windKmph() + " km/h", wind));
    Ui.Box box = Ui.col(16, head, stats);
    if (!w.hourly().isEmpty()) {
      double peak = 0.5;
      for (Weather.Hour h : w.hourly()) peak = Math.max(peak, h.mm());
      Ui.Box bars = Ui.grid(n -> 6, 6, 0);
      for (Weather.Hour h : w.hourly()) {
        double frac = Math.max(0.03, h.mm() / peak);
        JComponent bar = new JComponent() {
          @Override
          protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Ui.antialias(g);
            g.setColor(Theme.subtle());
            g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 12, 12));
            g.setColor(h.mm() >= 15 ? Theme.tw("orange-500") : h.mm() >= 7.5 ? Theme.tw("amber-400") : Theme.tw("blue-400"));
            double hh = getHeight() * frac;
            g.fill(new RoundRectangle2D.Double(0, getHeight() - hh, getWidth(), hh, 12, 12));
            g.dispose();
          }
        };
        bar.setPreferredSize(new java.awt.Dimension(40, 56));
        bars.add(Ui.col(4, bar, Ui.align(Ui.raw(f1(h.mm()), Theme.font(12, 700), SLATE700), "center"),
            Ui.align(Ui.raw(time(h.time()).replace(":00", ""), Theme.font(12, 400), SLATE500), "center")));
      }
      box.add(Ui.col(8, Ui.text("Rain outlook (mm per hour)", Theme.font(12, 600), SLATE500), bars));
    }
    return box;
  }

  public static JComponent weatherPanel(String selected, Consumer<String> onSelect) {
    String status = Store.weatherStatus;
    Supplier<Color> dotC = () -> status.equals("ready") ? Theme.tw("emerald-500") : status.equals("loading") ? Theme.tw("slate-300") : Theme.tw("rose-500");
    String sub = status.equals("loading") ? T.t("Fetching current conditions…")
        : status.equals("ready") ? T.t("Open-Meteo model data · refreshes every 10 min")
            + (Store.weatherUpdated > 0 ? " · " + T.f("updated {time}", "time", time(Store.weatherUpdated)) : "")
        : T.t("Live weather is unavailable right now.");
    Ui.Btn refresh = Ui.secondary("Refresh", "RefreshCw", Store::loadWeather).small();
    Ui.Surface p = Ui.panel(0);
    p.add(Ui.row(12, "start", "between", Ui.flex(Ui.col(4, Ui.row(8, Ui.dot(10, dotC), Ui.text("Live weather", Theme.heading(16, 800), SLATE800)),
        Ui.raw(sub, Theme.font(12, 400), SLATE500)), 1), refresh), Ui.gap(16));
    if (!Store.weatherError.isEmpty()) {
      p.add(Ui.card(() -> Theme.ld(Theme.tw("amber-50"), Theme.alpha(Theme.tw("amber-500"), 0.12)),
          () -> Theme.ld(Theme.tw("amber-200"), Theme.alpha(Theme.tw("amber-400"), 0.3)), 12, 12, 0,
          Ui.raw(T.t(Store.weatherError) + " " + T.t(status.equals("ready") ? "Showing the last successful update."
              : "Live risk scores use the nearest neighbourhood-service reading until weather returns."), Theme.font(12, 400),
              () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-200")))), Ui.gap(16));
    }
    Weather.LocationWeather cur = Store.weather.get(selected);
    Demo.Zone sz = Demo.zone(selected);
    if (cur != null) p.add(weatherNow(sz == null ? selected : sz.name(), cur, Store.alertMap.get(selected)));
    if (!Store.weather.isEmpty()) {
      p.add(Ui.gap(20), weatherTable(selected, onSelect));
    }
    p.add(Ui.gap(16), Ui.row(4, "start", "start", Ui.col(0, Ui.gap(3), Ui.icon("Droplets", 11, SLATE500)), Ui.flex(Ui.raw(
        T.t("Weather data by") + " Open-Meteo.com " + T.t("(CC BY 4.0). Model estimates for each location, not rain-gauge readings. For official warnings see IMD Bengaluru and KSNDMC."),
        Theme.font(12, 400), SLATE500).lh(1.35), 1)));
    return p;
  }

  static JComponent weatherTable(String selected, Consumer<String> onSelect) {
    String[] heads = {"Location", "Now", "Temp", "Rain now", "24 h", "Next 6 h", "Alert"};
    double[] widths = {1.3, 1.3, 0.7, 0.9, 0.8, 0.8, 1.1};
    Ui.Box table = Ui.col(0);
    Ui.Box hr = Ui.row(0);
    for (int i = 0; i < heads.length; i++) hr.add(Ui.flex(Ui.col(0, Ui.text(heads[i], Theme.font(12, 600), SLATE500)).pad(8, 8, 8, 8), widths[i]));
    table.add(hr);
    for (Demo.Zone z : Demo.ZONES) {
      Weather.LocationWeather w = Store.weather.get(z.id());
      if (w == null) continue;
      Weather.Alert a = Store.alertMap.get(z.id());
      String lvl = a == null ? "none" : a.level();
      boolean sel = z.id().equals(selected);
      Ui.Box row = new Ui.Box(new Ui.Row(0, "center", "start")) {
        @Override
        protected void paintComponent(Graphics g) {
          if (sel || Ui.hover(this)) {
            g.setColor(Theme.ld(sel && !Ui.hover(this) ? new Color(239, 246, 255, 153) : Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.1)));
            g.fillRect(0, 0, getWidth(), getHeight());
          }
          g.setColor(Theme.ld("#f1f5f9", "#1f2e45"));
          g.fillRect(0, 0, getWidth(), 1);
        }
      };
      Ui.hoverable(row);
      Ui.onClick(row, () -> onSelect.accept(z.id()));
      Object[] cells = {Ui.text(z.name(), Theme.font(12, 700), Theme::text), Ui.text(w.condition(), Theme.font(12, 400), SLATE600),
        Ui.raw(f1(w.tempC()) + "°", Theme.font(12, 400), Theme::text), Ui.raw(f1(w.rateMmHr()) + " mm/hr", Theme.font(12, 400), Theme::text),
        Ui.raw(f1(w.past24hMm()) + " mm", Theme.font(12, 400), Theme::text), Ui.raw(f1(w.next6hMm()) + " mm", Theme.font(12, 400), Theme::text),
        Ui.row(6, Ui.dot(8, () -> Theme.alertStyle(lvl)[3]), Ui.text(Weather.label(lvl), Theme.font(12, 400), Theme::text))};
      for (int i = 0; i < cells.length; i++) row.add(Ui.flex(Ui.col(0, (JComponent) cells[i]).pad(10, 8, 10, 8), widths[i]));
      table.add(row);
    }
    return table;
  }

  // ---------- risk map ----------

  /** Per-page map state (BBMP toggles survive rebuilds). */
  public static final class RiskMap {
    public final MapView map;
    final Map<String, Boolean> visible = new HashMap<>();
    boolean panelOpen;
    public final MapView.Markers markers = new MapView.Markers();
    public final MapView.Lines lines = new MapView.Lines();
    final MapView.Circles bbmp = new MapView.Circles();
    boolean framed;
    String fitKey;

    public RiskMap(int height, boolean bbmpOn) {
      map = new MapView(height);
      map.radius = 0;
      map.setView(12.972, 77.615, 11);
      for (Places.BbmpLayer l : Places.BBMP_LAYERS) visible.put(l.id(), bbmpOn);
      map.layers.add(bbmp);
      map.layers.add(lines);
      map.layers.add(markers);
    }

    /** Refreshes overlays. `route` = {usualCoords, saferCoords} or null. */
    public JComponent view(String selected, Consumer<String> onSelect, List<double[]> usual, List<double[]> safer, boolean chips) {
      map.removeAll();
      // Re-add zoom control (removed above).
      Ui.IconBtn plus = map.zoomBtn("Plus", () -> map.zoomAt(null, 1)), minus = map.zoomBtn("Minus", () -> map.zoomAt(null, -1));
      map.overlay(Ui.col(0, plus, minus), "br", 0, 0, 26, 12);
      markers.items.clear();
      for (Demo.Zone z : Demo.ZONES) {
        int n = Store.risk(z.id());
        String lvl = Demo.severity(n);
        MapView.Marker m = new MapView.Marker(z.lat(), z.lng(), () -> Theme.severity(lvl), String.valueOf(n));
        m.ink = lvl.equals("watch") ? Theme.hex("#1f2937") : Color.WHITE;
        m.selected = z.id().equals(selected);
        m.size = m.selected ? 48 : 44;
        m.badge = lvl.equals("high");
        m.tooltip = T.t(z.name()) + " · " + n + "/100";
        if (onSelect != null) m.onClick = () -> onSelect.accept(z.id());
        markers.items.add(m);
      }
      // keep the selected marker on top
      markers.items.sort((a, b) -> Boolean.compare(a.selected, b.selected));
      lines.items.clear();
      if (usual != null && usual.size() > 1) {
        MapView.Line l = new MapView.Line(usual, () -> Theme.hex("#8999ac"), 7, true);
        l.opacity = 0.8f;
        lines.items.add(l);
      }
      if (safer != null && !safer.isEmpty()) {
        MapView.Line l = new MapView.Line(safer, () -> Theme.hex("#2563eb"), 5, false);
        l.opacity = 0.95f;
        lines.items.add(l);
        List<double[]> all = new ArrayList<>(safer);
        if (usual != null) all.addAll(usual);
        String key = all.size() + ":" + java.util.Arrays.toString(all.get(0)) + java.util.Arrays.toString(all.get(all.size() - 1));
        if (!key.equals(fitKey)) {
          fitKey = key;
          map.fit(all, 50, 14);
        }
      }
      bbmp.items.clear();
      Map<String, List<Places.BbmpPoint>> data = Places.bbmp();
      for (Places.BbmpLayer l : Places.BBMP_LAYERS) {
        if (!visible.get(l.id())) continue;
        for (Places.BbmpPoint p : data.get(l.id())) {
          MapView.Circle c = new MapView.Circle(p.lat(), p.lng(), 4, 0, () -> Theme.hex(l.color()), () -> new Color(255, 255, 255, 178));
          c.fillOpacity = 0.55f;
          c.strokeWidth = 1;
          c.tooltip = p.name() + "\n" + T.t(l.label()) + (p.ward() != null ? " · " + T.t("Ward") + " " + p.ward() : "");
          bbmp.items.add(c);
        }
      }
      map.overlay(chipLabel(Store.live() ? "Model · live rainfall" : "Model · rainfall scenario"), "tl", 12, 12, 0, 0);
      map.overlay(bbmpPanel(), "tr", 12, 0, 0, 12);
      map.overlay(legend(), "bl", 0, 12, 12, 0);
      map.revalidate();
      map.repaint();
      Ui.Box out = Ui.col(0, map);
      if (chips) {
        Ui.Box chipRow = new Ui.Box(new Ui.Flow(8, 8)) {
          @Override
          protected void paintComponent(Graphics g) {
            g.setColor(Theme.panel());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Theme.ld("#f1f5f9", "#1f2e45"));
            g.fillRect(0, 0, getWidth(), 1);
          }
        };
        chipRow.setOpaque(false);
        chipRow.pad(12);
        for (Demo.Zone z : Demo.ZONES) {
          boolean sel = z.id().equals(selected);
          Ui.Btn b = new Ui.Btn(null, null, Ui.Kind.SECONDARY, onSelect == null ? null : () -> onSelect.accept(z.id()));
          b.label = T.t(z.name()) + " · " + Store.risk(z.id()) + "/100";
          b.fontSize = 12;
          if (sel) {
            b.customFill = () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15));
            b.customStroke = () -> Theme.ld(Theme.tw("blue-300"), Theme.alpha(Theme.tw("blue-400"), 0.5));
            b.customText = () -> Theme.ld(Theme.tw("blue-800"), Theme.tw("blue-200"));
          } else {
            b.customStroke = BORDER;
            b.customText = SLATE700;
          }
          b.h(44);
          chipRow.add(b);
        }
        out.add(chipRow);
      }
      return out;
    }

    JComponent chipLabel(String text) {
      return new Ui.Pill(T.t(text), () -> Theme.ld(new Color(255, 255, 255, 242), new Color(18, 30, 49, 242)), SLATE700)
          .stroke(() -> Theme.ld(new Color(255, 255, 255, 230), new Color(46, 64, 92))).size(10, 30).font(Theme.font(12, 600));
    }

    JComponent bbmpPanel() {
      long on = visible.values().stream().filter(b -> b).count();
      String title = on > 0 ? T.f("BBMP layers · {n} on", "n", on) : T.t("BBMP layers · off");
      Ui.Surface s = new Ui.Surface(new Ui.Col(6), () -> Theme.ld(new Color(255, 255, 255, 242), new Color(18, 30, 49, 242)),
          () -> Theme.ld(new Color(255, 255, 255, 230), new Color(46, 64, 92)), 8);
      Ui.Box head = Ui.row(6, Ui.raw(title, Theme.font(12, 600), SLATE700), Ui.icon(panelOpen ? "ChevronUp" : "ChevronDown", 14, SLATE500));
      head.setPreferredSize(new java.awt.Dimension(head.getPreferredSize().width, 32));
      Ui.onClick(head, () -> {
        panelOpen = !panelOpen;
        Shell.queueRebuild();
      });
      s.pad(6, 12, panelOpen ? 12 : 6, 12);
      s.add(head);
      if (panelOpen) {
        Ui.width(s, 224);
        for (Places.BbmpLayer l : Places.BBMP_LAYERS) {
          Ui.Check c = new Ui.Check("", visible.get(l.id()), v -> {
            visible.put(l.id(), v);
            Shell.queueRebuild();
          });
          s.add(Ui.row(8, c, Ui.dot(10, () -> Theme.hex(l.color())), Ui.flex(Ui.text(l.label(), Theme.font(12, 400), SLATE700), 1),
              Ui.raw(String.valueOf(Places.bbmp().get(l.id()).size()), Theme.font(12, 400), SLATE600)));
        }
        s.add(Ui.text("Reference locations, not current flooding. Export date and licence unverified.", Theme.font(12, 400), SLATE600).lh(1.35));
      }
      return s;
    }

    JComponent legend() {
      Ui.Surface s = new Ui.Surface(new Ui.Flow(12, 4), () -> Theme.ld(new Color(255, 255, 255, 242), new Color(18, 30, 49, 242)), null, 8);
      s.pad(8, 12, 8, 12);
      s.add(Ui.row(4, Ui.dot(10, () -> Theme.severity("low")), Ui.text("Low", Theme.font(12, 400), SLATE700)),
          Ui.row(4, Ui.dot(10, () -> Theme.severity("watch")), Ui.text("Watch", Theme.font(12, 400), SLATE700)),
          Ui.row(4, Ui.dot(10, () -> Theme.severity("high")), Ui.raw(T.t("High") + " !", Theme.font(12, 400), SLATE700)));
      for (Places.BbmpLayer l : Places.BBMP_LAYERS)
        if (visible.get(l.id()))
          s.add(Ui.row(4, Ui.dot(7, () -> Theme.alpha(Theme.hex(l.color()), 0.7)),
              Ui.raw(T.f("BBMP · {layer}", "layer", T.t(l.label())), Theme.font(12, 400), SLATE700)));
      return s;
    }
  }

  // ---------- snapshot export ----------

  public static void exportSnapshot() {
    String[] header = {"Area", "Latitude", "Longitude", "Risk score", "Severity", "Community reports", "Blocked drain", "Data mode",
      "Rainfall (mm/h)", "Rainfall source", "Minutes ahead", "Rain now (mm/h, Open-Meteo)", "Rain past 24h (mm)", "Temperature (C)", "Weather alert"};
    StringBuilder csv = new StringBuilder();
    csv.append(row((Object[]) header));
    List<Store.Report> reps = Store.scoreReports();
    for (Demo.Area a : Demo.AREAS) {
      if (!a.simulation()) continue;
      Demo.Zone z = Demo.zone(a.id());
      int r = Store.risk(z.id());
      Demo.LiveRain lr = Store.liveRainFor(z.id());
      Weather.LocationWeather w = Store.weather.get(z.id());
      Weather.Alert al = Store.alertMap.get(z.id());
      Store.ZoneRain zr = Store.liveRain.get(z.id());
      String src = Store.live() ? lr != null ? "Open-Meteo" : zr != null && !zr.from().isEmpty() ? zr.source() + " · " + zr.from() : "unavailable" : "scenario";
      csv.append(row(a.name(), z.lat(), z.lng(), r, Demo.severityLabel(r), reps.stream().filter(x -> x.zone().equals(z.id())).count(),
          reps.stream().anyMatch(x -> x.zone().equals(z.id()) && x.blocked()), Store.mode,
          f1(lr != null ? lr.rateMmHr() : Demo.rainfallAt(Store.scenarioFor(z.id()))), src, Store.scenarioFor(z.id()).minute(),
          w == null ? "" : w.rateMmHr(), w == null ? "" : w.past24hMm(), w == null ? "" : w.tempC(), al == null ? "" : al.title().split(" · ")[0]));
    }
    FileDialog fd = new FileDialog(Shell.frame, T.t("Export snapshot"), FileDialog.SAVE);
    fd.setDirectory(System.getProperty("user.home") + "/Downloads");
    fd.setFile("floodsense-snapshot.csv");
    fd.setVisible(true);
    if (fd.getFile() == null) return;
    try {
      Files.writeString(new File(fd.getDirectory(), fd.getFile()).toPath(), csv.toString(), StandardCharsets.UTF_8);
      Store.notify(T.f("Snapshot exported as {file}.", "file", fd.getFile()));
    } catch (Exception e) {
      Store.notify("The snapshot could not be saved.");
    }
  }

  static String row(Object... cells) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < cells.length; i++) b.append(i > 0 ? "," : "").append('"').append(String.valueOf(cells[i]).replace("\"", "\"\"")).append('"');
    return b.append('\n').toString();
  }

  // ---------- table ----------

  /** A data table: header row (slate-50) and bordered rows. Cells are components; `selected` rows are tinted. */
  public static JComponent table(String[] heads, double[] widths, List<JComponent[]> rows, java.util.function.IntPredicate selected,
      java.util.function.IntConsumer onClick, int padX) {
    Ui.Box t = Ui.col(0);
    Ui.Box hr = new Ui.Box(new Ui.Row(0, "center", "start")) {
      @Override
      protected void paintComponent(Graphics g) {
        g.setColor(Theme.subtle());
        g.fillRect(0, 0, getWidth(), getHeight());
      }
    };
    for (int i = 0; i < heads.length; i++) hr.add(Ui.flex(Ui.col(0, Ui.text(heads[i], Theme.font(12, 600), SLATE600)).pad(12, padX, 12, padX), widths[i]));
    t.add(hr);
    for (int r = 0; r < rows.size(); r++) {
      final int idx = r;
      boolean sel = selected != null && selected.test(r);
      Ui.Box row = new Ui.Box(new Ui.Row(0, "center", "start")) {
        @Override
        protected void paintComponent(Graphics g) {
          if (sel) {
            g.setColor(Theme.ld(new Color(239, 246, 255, 153), Theme.alpha(Theme.tw("blue-500"), 0.1)));
            g.fillRect(0, 0, getWidth(), getHeight());
          }
          g.setColor(Theme.ld("#f1f5f9", "#1f2e45"));
          g.fillRect(0, 0, getWidth(), 1);
        }
      };
      if (onClick != null) Ui.onClick(row, () -> onClick.accept(idx));
      JComponent[] cells = rows.get(r);
      for (int i = 0; i < cells.length; i++) row.add(Ui.flex(Ui.col(0, cells[i]).pad(10, padX, 10, padX), widths[i]));
      t.add(row);
    }
    return t;
  }

  /** Opens a link in the default browser. */
  public static void openUrl(String url) {
    try {
      java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
    } catch (Exception e) {
      Store.notify(T.t("Could not open the link."));
    }
  }

  /** Copies text to the clipboard (desktop stand-in for tel: links). */
  public static void copy(String text, String message) {
    java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
    Store.notify(message);
  }
}
