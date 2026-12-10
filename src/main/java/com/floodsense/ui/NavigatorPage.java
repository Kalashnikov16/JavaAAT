package com.floodsense.ui;

import com.floodsense.core.Demo;
import com.floodsense.core.Json;
import com.floodsense.core.Nav;
import com.floodsense.core.Places;
import com.floodsense.core.Weather;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.Timer;

/** Flood-aware navigator (components/views/NavigatorView.tsx + NavigatorMap.tsx). */
public final class NavigatorPage implements Shell.Page {
  static final int CHECK_EVERY_MS = 2 * 60000;
  static final long WEATHER_TTL_MS = 10 * 60000;
  static final double OFF_ROUTE_M = 80;
  static final List<Nav.Place> QUICK = new ArrayList<>();
  static {
    for (Places.Neighbourhood n : Places.NEIGHBOURHOODS) QUICK.add(new Nav.Place(n.name(), n.lat(), n.lng(), "Bengaluru"));
  }

  record SimRain(Nav.LatLng centre, double radiusKm, Nav.Rain cell, int depthCm) {}

  record Offer(Nav.Assessment current, Nav.Assessment next, Nav.Route route, Nav.Route currentRoute) {}

  record Cell(long at, Nav.Rain rain) {}

  record Plan(List<Nav.Route> list, Map<String, Nav.Assessment> scored) {}

  Nav.Place from = quick("Koramangala"), to = quick("Whitefield");
  List<Nav.Route> routes = new ArrayList<>();
  Map<String, Nav.Assessment> assessments = new LinkedHashMap<>();
  String activeId, status = "", alertKey = "";
  boolean busy, navigating, simDrive, reportsLive;
  Nav.LatLng position;
  volatile SimRain simRain;
  Offer offer;
  Long checkedAt;
  volatile List<Nav.Hazard> hazards = List.of();
  volatile List<Nav.ReportPoint> reports = List.of();
  final Map<String, Cell> cells = new ConcurrentHashMap<>();
  final Set<String> declined = new HashSet<>();
  int offFor;
  final PlaceField fromField = new PlaceField("From", true, p -> {
    from = p;
    Shell.rebuild();
  }), toField = new PlaceField("To", false, p -> {
    to = p;
    Shell.rebuild();
  });
  final MapView map = new MapView(560);
  final MapView.Lines lines = new MapView.Lines();
  final MapView.Circles spots = new MapView.Circles();
  final MapView.Markers pins = new MapView.Markers();
  final Timer checkTimer = new Timer(CHECK_EVERY_MS, e -> recheck("timer"));
  final Timer driveTimer = new Timer(1000, e -> driveTick());
  String fitKey = "";

  static Nav.Place quick(String name) {
    for (Nav.Place p : QUICK) if (p.name().equals(name)) return p;
    return null;
  }

  public NavigatorPage() {
    map.radius = 12;
    map.setView(12.95, 77.65, 12);
    map.layers.add(lines);
    map.layers.add(spots);
    map.layers.add(pins);
    fromField.set(from);
    toField.set(to);
    Thread t = new Thread(() -> {
      List<Nav.Hazard> h = new ArrayList<>();
      for (var e : Places.bbmp().entrySet()) for (Places.BbmpPoint p : e.getValue()) h.add(new Nav.Hazard(p.lat(), p.lng(), e.getKey(), p.name()));
      hazards = h;
    }, "bbmp-load");
    t.setDaemon(true);
    t.start();
  }

  @Override
  public String key() {
    return "Navigator";
  }

  @Override
  public String icon() {
    return "Navigation";
  }

  // ---------- data ----------

  void loadReports() {
    try {
      List<Nav.ReportPoint> out = new ArrayList<>();
      for (Object o : Json.arr(Json.get(Api.get("/hazards"), "data"))) {
        Double depth = Json.num(Json.get(o, "depthCm"));
        if (!"FLOODING".equals(Json.get(o, "reportType")) && (depth == null || depth <= 0)) continue;
        out.add(new Nav.ReportPoint(Json.num(Json.get(o, "lat")), Json.num(Json.get(o, "lng")), depth == null ? 0 : depth.intValue(),
            String.valueOf(Json.get(o, "streetName")), false));
      }
      reports = out;
      reportsLive = true;
    } catch (Exception e) {
      reportsLive = false;
    }
  }

  void loadRain(List<Nav.Route> list, boolean force) {
    Set<String> keys = new HashSet<>();
    for (Nav.Route r : list) for (Nav.LatLng p : Nav.sample(r.coords(), 1500)) keys.add(Nav.cellKey(p));
    long now = System.currentTimeMillis();
    List<String> stale = new ArrayList<>();
    for (String k : keys) if (force || !cells.containsKey(k) || now - cells.get(k).at() > WEATHER_TTL_MS) stale.add(k);
    for (int i = 0; i < stale.size(); i += 40) {
      List<Weather.Point> pts = new ArrayList<>();
      for (String k : stale.subList(i, Math.min(stale.size(), i + 40))) {
        Nav.LatLng c = Nav.cellCentre(k);
        pts.add(new Weather.Point(k, c.lat(), c.lng()));
      }
      try {
        Map<String, Weather.LocationWeather> data = Weather.fetch(pts);
        for (var e : data.entrySet()) cells.put(e.getKey(), new Cell(now, new Nav.Rain(e.getValue().rateMmHr(), e.getValue().past3hMm())));
      } catch (Exception ignored) {
        // keep older readings
      }
    }
  }

  Nav.Rain rainAt(Nav.LatLng p) {
    Cell c = cells.get(Nav.cellKey(p));
    Nav.Rain base = c == null ? null : c.rain();
    SimRain sim = simRain;
    if (sim != null && Demo.distanceKm(p.lat(), p.lng(), sim.centre().lat(), sim.centre().lng()) <= sim.radiusKm())
      return new Nav.Rain(Math.max(base == null ? 0 : base.rateMmHr(), sim.cell().rateMmHr()), Math.max(base == null ? 0 : base.past3hMm(), sim.cell().past3hMm()));
    return base;
  }

  Map<String, Nav.Assessment> assessAll(List<Nav.Route> list, Nav.LatLng origin) {
    SimRain sim = simRain;
    List<Nav.ReportPoint> reps = new ArrayList<>(reports);
    if (sim != null) reps.add(new Nav.ReportPoint(sim.centre().lat(), sim.centre().lng(), sim.depthCm(), "Simulated cloudburst", true));
    Map<String, Nav.Assessment> out = new LinkedHashMap<>();
    for (Nav.Route r : list) {
      Nav.Route ahead = r;
      if (origin != null) {
        List<double[]> coords = Nav.remaining(r.coords(), origin);
        ahead = new Nav.Route(r.id(), coords, r.km(), r.minutes() * (Nav.lengthKm(coords) / Math.max(r.km(), 0.1)), r.steps(), r.via());
      }
      out.put(r.id(), Nav.assess(ahead, this::rainAt, hazards, reps));
    }
    return out;
  }

  static List<Nav.Assessment> of(List<Nav.Route> list, Map<String, Nav.Assessment> s) {
    List<Nav.Assessment> a = new ArrayList<>();
    for (Nav.Route r : list) a.add(s.get(r.id()));
    return a;
  }

  /** Candidate routes (OSRM alternatives plus detours around deep water), scored. Runs off the UI thread. */
  Plan plan(Nav.LatLng start, Nav.LatLng end, String prefix) throws Exception {
    List<Nav.Route> list = Nav.fetchRoutes(List.of(start, end), true, prefix + "a");
    if (list.isEmpty()) throw new IllegalStateException("No road route found between these places.");
    loadRain(list, false);
    loadReports();
    Map<String, Nav.Assessment> scored = assessAll(list, null);
    Nav.Route best = list.get(Nav.best(of(list, scored)));
    Nav.Hotspot worst = null;
    for (Nav.Hotspot h : scored.get(best.id()).hotspots()) if (h.depthCm >= 15) {
      worst = h;
      break;
    }
    if (worst != null) {
      List<Nav.Route> all = new ArrayList<>(list);
      List<Nav.LatLng> vias = Nav.detourPoints(new Nav.LatLng(worst.lat, worst.lng), best.coords(), 1.5);
      for (int i = 0; i < vias.size(); i++) {
        try {
          all.addAll(Nav.fetchRoutes(List.of(start, vias.get(i), end), false, prefix + "d" + i));
        } catch (Exception ignored) {
          // detour unavailable
        }
      }
      list = Nav.dedupe(all);
      if (list.size() > 5) list = new ArrayList<>(list.subList(0, 5));
      loadRain(list, false);
      scored = assessAll(list, null);
    }
    return new Plan(list, scored);
  }

  static String prefix(String p) {
    return p + (System.currentTimeMillis() % 10000);
  }

  void findRoutes() {
    if (from == null || to == null) return;
    busy = true;
    status = "Finding routes and checking water along them…";
    offer = null;
    declined.clear();
    Shell.rebuild();
    Nav.LatLng a = new Nav.LatLng(from.lat(), from.lng()), b = new Nav.LatLng(to.lat(), to.lng());
    Api.async(() -> plan(a, b, prefix("p")), p -> {
      routes = p.list();
      assessments = p.scored();
      activeId = routes.get(Nav.best(of(routes, assessments))).id();
      checkedAt = System.currentTimeMillis();
      status = "";
      busy = false;
      checkTimer.restart();
      fitKey = "";
      Shell.rebuild();
    }, e -> {
      status = e.getMessage() == null ? "Routing unavailable. Try again." : e.getMessage();
      busy = false;
      Shell.rebuild();
    });
  }

  Nav.Route active() {
    for (Nav.Route r : routes) if (r.id().equals(activeId)) return r;
    return null;
  }

  /** Refresh rain and reports, re-score, and offer a reroute if one is clearly better. */
  void recheck(String reason) {
    Nav.Route current = active();
    if (current == null || to == null) return;
    List<Nav.Route> list = new ArrayList<>(routes);
    Nav.LatLng origin = navigating ? position : null;
    Nav.LatLng start = origin != null ? origin : from == null ? null : new Nav.LatLng(from.lat(), from.lng());
    Nav.LatLng end = new Nav.LatLng(to.lat(), to.lng());
    Api.async(() -> {
      loadRain(list, reason.equals("manual"));
      loadReports();
      Map<String, Nav.Assessment> scored = assessAll(list, origin);
      List<Nav.Route> candidates = list;
      if (start != null && scored.get(current.id()).maxDepthCm() >= 15) {
        try {
          Plan fresh = plan(start, end, prefix("n"));
          List<Nav.Route> all = new ArrayList<>();
          all.add(current);
          all.addAll(fresh.list());
          candidates = Nav.dedupe(all);
          if (candidates.size() > 5) candidates = new ArrayList<>(candidates.subList(0, 5));
          scored = assessAll(candidates, origin);
        } catch (Exception ignored) {
          // keep existing candidates
        }
      }
      return new Plan(candidates, scored);
    }, p -> {
      if (Shell.current != this && reason.equals("timer") && !navigating) {
        assessments = p.scored();
        return;
      }
      assessments = p.scored();
      if (p.list() != list) routes = p.list();
      checkedAt = System.currentTimeMillis();
      Nav.Route best = p.list().get(Nav.best(of(p.list(), p.scored())));
      Nav.Assessment cur = p.scored().get(current.id());
      if (cur != null && Nav.shouldReroute(cur, p.scored().get(best.id())) && !declined.contains(best.id()) && offer == null) {
        offer = new Offer(cur, p.scored().get(best.id()), best, current);
        showOffer();
      }
      Shell.queueRebuild();
    }, e -> {});
  }

  void driveTick() {
    Nav.Route r = active();
    if (!navigating || !simDrive || r == null) return;
    Nav.LatLng pos = position != null ? position : new Nav.LatLng(r.coords().get(0)[0], r.coords().get(0)[1]);
    List<Nav.LatLng> ahead = Nav.sample(Nav.remaining(r.coords(), pos), 120);
    position = ahead.size() > 1 ? ahead.get(1) : ahead.get(0);
    if (ahead.size() <= 2) {
      stopNav();
      Store.notify(T.t("You have arrived."));
      return;
    }
    offRouteCheck();
    if (Shell.current == this) Shell.queueRebuild();
  }

  void offRouteCheck() {
    Nav.Route r = active();
    if (!navigating || position == null || to == null || r == null) return;
    if (Nav.distanceToRoute(position, r.coords()).meters() > OFF_ROUTE_M) offFor++;
    else offFor = 0;
    if (offFor >= 2 && !busy) {
      offFor = 0;
      Store.notify(T.t("Off route. Rerouting…"));
      busy = true;
      Nav.LatLng p0 = position, end = new Nav.LatLng(to.lat(), to.lng());
      Api.async(() -> plan(p0, end, prefix("o")), p -> {
        routes = p.list();
        assessments = p.scored();
        activeId = routes.get(Nav.best(of(routes, assessments))).id();
        busy = false;
        Shell.queueRebuild();
      }, e -> {
        busy = false;
        Store.notify(T.t("Rerouting unavailable. The previous route is still shown."));
      });
    }
  }

  void stopNav() {
    navigating = false;
    simDrive = false;
    position = null;
    driveTimer.stop();
    Shell.queueRebuild();
  }

  void simulateRainAhead() {
    Nav.Route a = active();
    if (a == null) return;
    List<double[]> ahead = position != null ? Nav.remaining(a.coords(), position) : a.coords();
    List<Nav.LatLng> pts = Nav.sample(ahead, 250);
    Nav.LatLng centre = null;
    outer:
    for (Nav.LatLng p : pts)
      for (Nav.Hazard h : hazards)
        if (h.kind().equals("flood-prone") && Demo.distanceKm(p.lat(), p.lng(), h.lat(), h.lng()) < 0.15) {
          centre = p;
          break outer;
        }
    if (centre == null) centre = pts.get((int) Math.floor(pts.size() * 0.45));
    simRain = new SimRain(centre, 1.6, new Nav.Rain(45, 60), 45);
    Store.notify(T.t("Simulated cloudburst added on your route. Checking for a drier route…"));
    recheck("rain");
    Shell.rebuild();
  }

  static String sourceLabel(String s) {
    return s.equals("report") ? "Resident report" : s.equals("simulated") ? "Simulated" : "Estimate";
  }

  static Color depthColour(int cm) {
    return Theme.hex(Nav.depthColour(cm));
  }

  // ---------- UI ----------

  @Override
  public JComponent build() {
    String ak = "";
    for (Weather.Alert a : Store.alerts()) ak += a.id() + ":" + a.level() + ",";
    if (!ak.equals(alertKey)) {
      boolean first = alertKey.isEmpty() && checkedAt == null;
      alertKey = ak;
      if (!first && !routes.isEmpty()) recheck("alert");
    }
    map.setHeight(Shell.frame.getWidth() >= 1024 ? 560 : 420);
    Nav.Route active = active();
    Nav.Assessment activeA = active == null ? null : assessments.get(active.id());
    Ui.Box page = Ui.col(0);
    page.add(W.pageHeader("Navigator", "Flood-aware directions. Routes are re-checked against live rain and confirmed reports while you drive."));
    if (navigating && active != null) page.add(navBar(active, activeA), Ui.gap(16));

    Ui.Box left = Ui.col(16);
    Ui.Btn swap = Ui.secondary("Swap", "ArrowDownUp", () -> {
      Nav.Place f = from;
      from = to;
      to = f;
      fromField.set(from);
      toField.set(to);
      Shell.rebuild();
    }).small();
    Ui.Btn find = Ui.primary("Find flood-aware routes", busy ? "Loader2" : "Navigation", this::findRoutes).disabled(from == null || to == null || busy);
    Ui.Surface search = Ui.panel(12, fromField.view(), Ui.align(swap, "start"), toField.view(), find);
    if (!status.isEmpty()) search.add(Ui.text(status, Theme.font(14, 400), W.SLATE600));
    left.add(search);

    if (!routes.isEmpty()) {
      Ui.Surface rp = Ui.panel(0);
      Ui.Btn re = Ui.secondary("Re-check now", "RefreshCw", () -> recheck("manual")).small().disabled(busy);
      rp.add(Ui.rowBetween(8, Ui.text("Routes", Theme.heading(16, 800), Theme::text), re));
      StringBuilder note = new StringBuilder();
      if (checkedAt != null) note.append(T.f("Checked {time}. Re-checked every 2 minutes and whenever a weather alert changes.", "time", W.time(checkedAt))).append(' ');
      if (!reportsLive) note.append(T.t("Resident reports unavailable; water is estimated from rainfall only.")).append(' ');
      boolean anyUnknown = false;
      for (Nav.Route r : routes) if (assessments.get(r.id()) != null && !assessments.get(r.id()).fullyCovered()) anyUnknown = true;
      if (anyUnknown) note.append(T.t("Weather data is missing for some stretches, so water there is unknown and those routes are not recommended over routes with known conditions."));
      rp.add(Ui.gap(4), Ui.raw(note.toString().trim(), Theme.font(12, 400), W.SLATE600).lh(1.5), Ui.gap(12));
      String recommended = null;
      List<Nav.Route> scoredRoutes = new ArrayList<>();
      for (Nav.Route r : routes) if (assessments.get(r.id()) != null) scoredRoutes.add(r);
      if (!scoredRoutes.isEmpty()) recommended = scoredRoutes.get(Nav.best(of(scoredRoutes, assessments))).id();
      Ui.Box list = Ui.col(8);
      for (int i = 0; i < routes.size(); i++) list.add(routeCard(routes.get(i), i, recommended));
      rp.add(list);
      if (active != null && !navigating) {
        rp.add(Ui.gap(16), Ui.flow(8, Ui.primary("Start navigation", "Navigation", () -> {
          simDrive = false;
          navigating = true;
          Store.notify(T.t("Location unavailable. Use the simulated drive to try navigation."));
          Shell.rebuild();
        }), Ui.secondary("Simulate drive", "Play", () -> {
          position = new Nav.LatLng(active.coords().get(0)[0], active.coords().get(0)[1]);
          simDrive = true;
          navigating = true;
          driveTimer.restart();
          Shell.rebuild();
        })));
      }
      left.add(rp);
    }
    if (active != null) {
      Ui.Box btns = Ui.flow(8, Ui.secondary("Simulate heavy rain on my route", null, this::simulateRainAhead));
      if (simRain != null) btns.add(Ui.secondary("Clear simulated rain", null, () -> {
        simRain = null;
        recheck("rain");
        Shell.rebuild();
      }));
      left.add(Ui.panel(0, Ui.row(8, Ui.icon("CloudRain", 17, W.BLUE700), Ui.text("Try rerouting", Theme.heading(16, 800), Theme::text)), Ui.gap(4),
          Ui.text("Add a simulated cloudburst on the road ahead to see how the navigator reacts. It changes only this page.", Theme.font(12, 400), W.SLATE600).lh(1.5),
          Ui.gap(12), btns));
    }
    if (activeA != null && !activeA.hotspots().isEmpty()) {
      Ui.Box l = Ui.col(0);
      int n = 0;
      for (Nav.Hotspot h : activeA.hotspots()) {
        if (n++ >= 6) break;
        if (n > 1) l.add(Ui.divider());
        l.add(Ui.col(0, Ui.rowBetween(12, Ui.flex(Ui.col(2, Ui.raw(h.label == null || h.label.isEmpty() ? T.t("Unnamed road") : h.label, Theme.font(14, 400), Theme::text),
            Ui.raw(T.t(sourceLabel(h.source)) + " · " + T.f("rain {mm} mm/hr", "mm", W.f1(h.rainMmHr)), Theme.font(12, 400), W.SLATE600)), 1),
            Ui.raw(h.depthCm + " cm", Theme.font(14, 700), () -> depthColour(h.depthCm)))).pad(8, 0, 8, 0));
      }
      left.add(Ui.panel(0, Ui.text("Water on this route", Theme.heading(16, 800), Theme::text), Ui.gap(8), l));
    }

    Ui.Box right = Ui.col(12, mapView(active), Ui.text(
        "Roads from the public OSRM router and places from OpenStreetMap Nominatim. Water depths are estimates from Open-Meteo rainfall and BBMP flood-prone reference points, or depths reported by residents and confirmed by a moderator. Always follow official advice and never drive into flood water.",
        Theme.font(12, 400), W.SLATE600).lh(1.65));
    Ui.Box two = new Ui.Box(new Fixed(400, 20, 950));
    two.add(left, right);
    page.add(two);
    return page;
  }

  JComponent navBar(Nav.Route active, Nav.Assessment a) {
    Nav.Step next = null;
    if (position == null) next = active.steps().isEmpty() ? null : active.steps().get(0);
    else {
      int here = Nav.distanceToRoute(position, active.coords()).index();
      for (Nav.Step s : active.steps()) if (Nav.distanceToRoute(s.location(), active.coords()).index() > here + 1) {
        next = s;
        break;
      }
      if (next == null && !active.steps().isEmpty()) next = active.steps().get(active.steps().size() - 1);
    }
    double remainingKm = position != null ? Nav.lengthKm(Nav.remaining(active.coords(), position)) : active.km();
    long eta = Math.round(active.minutes() * (remainingKm / Math.max(active.km(), 0.1)));
    boolean water = a != null && a.hotspots().stream().anyMatch(h -> h.depthCm >= 10);
    String line = T.f("{km} km · about {m} min left", "km", W.f1(remainingKm), "m", eta) + " · " + (water ? T.f("water ahead: up to {cm} cm", "cm", a.maxDepthCm())
        : a != null && !a.fullyCovered() ? T.t("water conditions ahead unknown") : T.t("no significant water ahead"));
    String title = (next != null ? T.t(next.instruction()) : T.t("Follow the highlighted route")) + (next != null && next.name() != null && !next.name().isEmpty() ? " · " + next.name() : "");
    Ui.Btn end = Ui.secondary("End", "Square", this::stopNav);
    end.customFill = () -> Color.WHITE;
    end.customText = () -> Theme.tw("blue-800");
    end.customStroke = () -> Color.WHITE;
    Ui.Surface bar = Ui.card(() -> Theme.tw("blue-700"), null, 16, 16, 0, Ui.row(16, Ui.icon("Navigation", 28, () -> Color.WHITE),
        Ui.flex(Ui.col(2, Ui.raw(title, Theme.heading(18, 800), () -> Color.WHITE), Ui.raw(line, Theme.font(14, 400), () -> Theme.tw("blue-100"))), 1), end));
    bar.shadow = true;
    return bar;
  }

  JComponent routeCard(Nav.Route r, int i, String recommended) {
    Nav.Assessment a = assessments.get(r.id());
    boolean sel = r.id().equals(activeId);
    Ui.Box head = Ui.rowBetween(8, Ui.flex(Ui.raw(T.f("Route {n}", "n", i + 1) + " · " + Math.round(r.minutes()) + " " + T.t("min") + " · " + W.f1(r.km()) + " km",
        Theme.font(14, 700), Theme::text), 1));
    if (r.id().equals(recommended) && a != null && a.fullyCovered()) head.add(Ui.status("low", "Recommended"));
    Ui.Surface c = Ui.card(sel ? () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15)) : () -> null,
        sel ? () -> Theme.tw("blue-600") : W.BORDER, 12, 12, 0, head);
    if (a != null) {
      Ui.Box info = Ui.flow(8);
      Color dc = a.maxDepthCm() >= 10 ? depthColour(a.maxDepthCm()) : null;
      String depth = a.maxDepthCm() > 0 ? T.f("max water {cm} cm", "cm", a.maxDepthCm()) : a.fullyCovered() ? T.t("no water expected") : T.t("water conditions unknown");
      info.add(a.maxDepthCm() >= 10 ? Ui.row(4, Ui.icon("TriangleAlert", 13, () -> dc), Ui.raw(depth, Theme.font(12, 600), () -> dc))
          : Ui.raw(depth, Theme.font(12, 600), Theme::text));
      if (a.unknownKm() > 0) info.add(Ui.raw("· " + T.f("no data for {km} km", "km", a.unknownKm()), Theme.font(12, 600), () -> Theme.ld(Theme.tw("amber-800"), Theme.tw("amber-300"))));
      if (a.wetKm() > 0) info.add(Ui.raw("· " + T.f("{km} km wet", "km", a.wetKm()), Theme.font(12, 400), Theme::text));
      if (a.impassable()) info.add(Ui.raw("· " + T.t("may be impassable"), Theme.font(12, 700), () -> Theme.ld(Theme.tw("rose-700"), Theme.tw("rose-400"))));
      if (r.via() != null) info.add(Ui.raw("· " + T.t("detour"), Theme.font(12, 400), W.SLATE600));
      c.add(Ui.gap(4), info);
    }
    Ui.onClick(c, () -> {
      activeId = r.id();
      Shell.rebuild();
    });
    if (!sel) c.fill = () -> Ui.hover(c) ? Theme.subtle() : null;
    return c;
  }

  JComponent mapView(Nav.Route active) {
    map.removeAll();
    map.overlay(Ui.col(0, map.zoomBtn("Plus", () -> map.zoomAt(null, 1)), map.zoomBtn("Minus", () -> map.zoomAt(null, -1))), "br", 0, 0, 26, 12);
    lines.items.clear();
    spots.items.clear();
    pins.items.clear();
    List<double[]> all = new ArrayList<>();
    List<Nav.Route> ordered = new ArrayList<>(routes);
    ordered.sort((x, y) -> Boolean.compare(x.id().equals(activeId), y.id().equals(activeId)));
    for (Nav.Route r : ordered) {
      boolean on = r.id().equals(activeId);
      MapView.Line l = new MapView.Line(r.coords(), on ? () -> Theme.hex("#1d4ed8") : () -> Theme.hex("#64748b"), on ? 7 : 5, !on);
      l.opacity = on ? 0.95f : 0.7f;
      Nav.Assessment a = assessments.get(r.id());
      l.tooltip = Math.round(r.minutes()) + " " + T.t("min") + " · " + W.f1(r.km()) + " km" + (a != null ? " · " + T.f("max water {cm} cm", "cm", a.maxDepthCm()) : "");
      l.onClick = () -> {
        activeId = r.id();
        Shell.rebuild();
      };
      lines.items.add(l);
      all.addAll(r.coords());
    }
    Nav.Assessment aa = active == null ? null : assessments.get(active.id());
    if (aa != null)
      for (Nav.Hotspot h : aa.hotspots()) {
        if (h.depthCm < 5) continue;
        MapView.Circle c = new MapView.Circle(h.lat, h.lng, Math.min(16, 6 + h.depthCm / 4.0), 0, () -> depthColour(h.depthCm), () -> Color.WHITE);
        c.strokeWidth = 2;
        String src = h.source.equals("report") ? T.t("Reported by a resident (confirmed by a moderator)") : h.source.equals("simulated") ? T.t("Simulated")
            : T.t("Estimated from rainfall and flood-prone locations");
        c.tooltip = T.f("About {cm} cm of water", "cm", h.depthCm) + (h.label != null && !h.label.isEmpty() ? " · " + h.label : "") + " · " + src;
        spots.items.add(c);
      }
    if (from != null) pins.items.add(pin(from.lat(), from.lng(), "#059669", T.t("Start")));
    if (to != null) pins.items.add(pin(to.lat(), to.lng(), "#dc2626", T.t("Destination")));
    if (position != null) {
      MapView.Marker m = new MapView.Marker(position.lat(), position.lng(), () -> Theme.hex("#2563eb"), "");
      m.size = 20;
      m.tooltip = T.t("You are here");
      pins.items.add(m);
    }
    String key = routes.isEmpty() ? (from == null ? "" : from.name()) + (to == null ? "" : to.name()) : routes.get(0).id();
    if (!key.equals(fitKey)) {
      fitKey = key;
      if (all.isEmpty()) {
        if (from != null) all.add(new double[] {from.lat(), from.lng()});
        if (to != null) all.add(new double[] {to.lat(), to.lng()});
      }
      if (all.size() > 1) map.fit(all, 40, 15);
    }
    Ui.Box legend = Ui.flow(12);
    for (Object[] l : new Object[][] {{5, "under 10 cm"}, {15, "10–30 cm"}, {35, "30 cm+"}})
      legend.add(Ui.row(4, Ui.dot(12, () -> depthColour((Integer) l[0])), Ui.raw(T.t((String) l[1]), Theme.font(12, 400), W.SLATE700)));
    legend.add(Ui.row(4, Ui.dot(12, () -> Theme.hex("#1d4ed8")), Ui.raw(T.t("selected route"), Theme.font(12, 400), W.SLATE700)));
    Ui.Surface lg = Ui.card(() -> Theme.ld(new Color(255, 255, 255, 242), new Color(15, 23, 42, 235)), null, 8, 8, 0, legend);
    lg.pad(8, 12, 8, 12);
    map.overlay(lg, "bl", 0, 12, 12, 0);
    return map;
  }

  static MapView.Marker pin(double lat, double lng, String colour, String tip) {
    MapView.Marker m = new MapView.Marker(lat, lng, () -> Theme.hex(colour), "");
    m.size = 22;
    m.tooltip = tip;
    return m;
  }

  void showOffer() {
    Offer o = offer;
    String[][] rows = {{T.t("Deepest water"), o.current().maxDepthCm() + " cm", o.next().maxDepthCm() + " cm"},
      {T.t("Wet stretches"), o.current().wetKm() + " km", o.next().wetKm() + " km"},
      {T.t("Flooded spots (10 cm+)"), String.valueOf(o.current().hotspots().stream().filter(h -> h.depthCm >= 10).count()),
        String.valueOf(o.next().hotspots().stream().filter(h -> h.depthCm >= 10).count())},
      {T.t("Travel time"), Math.round(o.currentRoute().minutes()) + " " + T.t("min"), Math.round(o.route().minutes()) + " " + T.t("min")}};
    Ui.Box table = Ui.col(0);
    table.add(Ui.grid(n -> 3, 8, Ui.raw("", Theme.font(12, 400), W.SLATE600), Ui.text("Current route", Theme.font(12, 600), W.SLATE600),
        Ui.text("Suggested route", Theme.font(12, 600), W.SLATE600)));
    for (String[] r : rows)
      table.add(Ui.divider(), Ui.col(0, Ui.grid(n -> 3, 8, Ui.raw(r[0], Theme.font(14, 600), Theme::text), Ui.raw(r[1], Theme.font(14, 400), Theme::text),
          Ui.raw(r[2], Theme.font(14, 700), () -> Theme.ld(Theme.tw("emerald-700"), Theme.tw("emerald-400"))))).pad(8, 0, 8, 0));
    Ui.Box body = Ui.col(12, table);
    if (!o.current().hotspots().isEmpty()) {
      Nav.Hotspot h = o.current().hotspots().get(0);
      body.add(Ui.raw(T.t("Worst spot on your route:") + " " + (h.label == null || h.label.isEmpty() ? T.t("Unnamed road") : h.label) + " · "
          + (h.depthCm >= Nav.DEEP_CM ? T.t("may be impassable") : T.f("about {cm} cm", "cm", h.depthCm)) + " (" + T.t(sourceLabel(h.source)) + ")",
          Theme.font(12, 400), W.SLATE600).lh(1.5));
    }
    Shell.Modal[] m = new Shell.Modal[1];
    Ui.Btn sw = Ui.primary("Switch route", null, () -> {
      m[0].onClose = null;
      if (routes.stream().noneMatch(r -> r.id().equals(o.route().id()))) routes.add(o.route());
      activeId = o.route().id();
      offer = null;
      m[0].close();
      Store.notify(T.t("Switched to the drier route."));
      Shell.rebuild();
    });
    Ui.Btn keep = Ui.secondary("Keep current route", null, () -> m[0].close());
    body.add(Ui.gap(4), Ui.grid(n -> 2, 8, sw, keep));
    m[0] = Shell.modal("Conditions changed", "A drier route is available", "Compare water on the road before you switch.", body, 520);
    m[0].onClose = () -> {
      declined.add(o.route().id());
      offer = null;
    };
  }

  /** Fixed-width first column at wide widths, stacked below `bp` (xl:grid-cols-[400px_1fr]). */
  static final class Fixed extends OverviewPage.Ratio {
    final int first;

    Fixed(int first, int gap, int bp) {
      super(1, 1, gap, bp);
      this.first = first;
    }

    @Override
    int[] widths(int w) {
      return new int[] {first, w - first - gap};
    }
  }

  /** Search box with neighbourhood suggestions and Nominatim results (PlaceField). */
  static final class PlaceField {
    final String label;
    final boolean locate;
    final Consumer<Nav.Place> onPick;
    final Ui.Field field;
    final JPopupMenu popup = new JPopupMenu();
    Nav.Place value;
    Timer debounce;
    boolean setting;

    PlaceField(String label, boolean locate, Consumer<Nav.Place> onPick) {
      this.label = label;
      this.locate = locate;
      this.onPick = onPick;
      field = new Ui.Field("", "Search a place in Bengaluru");
      popup.setFocusable(false);
      field.onChange(t -> {
        if (!setting) suggest();
      });
      field.addFocusListener(new java.awt.event.FocusAdapter() {
        @Override
        public void focusGained(java.awt.event.FocusEvent e) {
          suggest();
        }

        @Override
        public void focusLost(java.awt.event.FocusEvent e) {
          Timer t = new Timer(150, x -> popup.setVisible(false));
          t.setRepeats(false);
          t.start();
        }
      });
    }

    void set(Nav.Place p) {
      value = p;
      setting = true;
      field.setText(p == null ? "" : p.name());
      setting = false;
    }

    void suggest() {
      String q = field.getText().trim();
      List<Nav.Place> quick = new ArrayList<>();
      for (Nav.Place p : QUICK) if (q.isEmpty() || p.name().toLowerCase().contains(q.toLowerCase()) || (value != null && q.equals(value.name()))) quick.add(p);
      show(quick, false);
      if (debounce != null) debounce.stop();
      if (q.length() < 3 || (value != null && q.equals(value.name()))) return;
      debounce = new Timer(700, e -> {
        show(quick, true);
        Api.async(() -> Nav.searchPlaces(q), r -> {
          if (!q.equals(field.getText().trim())) return;
          List<Nav.Place> all = new ArrayList<>(quick);
          all.addAll(r);
          show(all.subList(0, Math.min(8, all.size())), false);
        }, x -> show(quick, false));
      });
      debounce.setRepeats(false);
      debounce.start();
    }

    void show(List<Nav.Place> list, boolean searching) {
      popup.setVisible(false);
      popup.removeAll();
      if (!field.isShowing() || !field.hasFocus() || (list.isEmpty() && !searching)) return;
      for (Nav.Place p : list) {
        JMenuItem it = new JMenuItem("<html><b>" + esc(p.name()) + "</b>" + (p.detail() != null ? "<br><span style='color:#64748b;font-size:10px'>" + esc(p.detail()) + "</span>" : "") + "</html>");
        it.setFont(Theme.font(13, 400));
        it.addActionListener(e -> {
          set(p);
          popup.setVisible(false);
          onPick.accept(p);
        });
        popup.add(it);
      }
      if (searching) {
        JMenuItem s = new JMenuItem(T.t("Searching…"));
        s.setEnabled(false);
        popup.add(s);
      }
      popup.setPopupSize(field.getWidth(), Math.min(288, popup.getPreferredSize().height));
      popup.show(field, 0, field.getHeight() + 4);
      field.requestFocusInWindow();
    }

    static String esc(String s) {
      return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    JComponent view() {
      Ui.Box row = Ui.row(8, Ui.flex(field, 1));
      if (locate) {
        Ui.Btn b = Ui.secondary("", "Crosshair", () -> Store.notify(T.t("Location unavailable. Use the simulated drive to try navigation.")));
        b.setToolTipText(T.t("Use my location"));
        row.add(b);
      }
      return Ui.col(8, Ui.fieldLabel(label), row);
    }
  }
}
