package com.floodsense.ui;

import com.floodsense.core.Demo;
import com.floodsense.core.Json;
import com.floodsense.core.Weather;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.prefs.Preferences;
import javax.swing.Timer;

/** Application state shared by every page (port of AppProvider.tsx). */
public final class Store {
  private Store() {}

  public static final Preferences PREFS = Preferences.userRoot().node("floodsense-desktop");

  /** A community or confirmed observation. */
  public record Report(String id, String zone, int cm, boolean blocked, String note, long timestamp, String source,
      String photo, Map<String, Object> verification) implements Demo.Scored {}

  public record ZoneRain(Double rainfall, String from, double km, String source, String observedAt) {}

  public record LiveArea(String slug, String name, double lat, double lng, Double rainfall, String source, String observedAt,
      List<Object> reports, String mode) {}

  public record Toast(long id, String message, String actionLabel, Runnable action) {}

  // ---------- state ----------
  public static String mode = PREFS.get("mode", "live");
  public static Demo.Scenario userScenario = new Demo.Scenario(30, 0, false);
  public static String area = "bellandur", liveArea = "bellandur";
  public static final List<Report> reports = new ArrayList<>();
  public static boolean reportsLoading = true;
  public static String reportError = "";
  public static String liveStatus = "loading";
  public static final List<LiveArea> liveAreas = new ArrayList<>();
  public static final Map<String, ZoneRain> liveRain = new HashMap<>();
  public static final List<Report> liveReports = new ArrayList<>();
  public static long liveUpdated;
  public static boolean liveSample;
  public static String weatherStatus = "loading";
  public static String weatherError = "";
  public static final Map<String, Weather.LocationWeather> weather = new LinkedHashMap<>();
  public static long weatherUpdated;
  public static final Map<String, Weather.Alert> alertMap = new LinkedHashMap<>();
  public static String realtime = "connecting";
  public static final Set<String> assigned = new LinkedHashSet<>();
  public static Toast toast;
  public static long now = System.currentTimeMillis();
  public static boolean serverReady;

  static final List<Runnable> LISTENERS = new ArrayList<>();
  static final Map<String, Object[]> NOTIFIED = new HashMap<>();
  static Timer toastTimer;
  static long eventsSince = System.currentTimeMillis();
  /** Area events received during this session, newest first. */
  public static final List<Object> events = new java.util.ArrayList<>();
  /** Posts a macOS notification when "Desktop alerts" is on in the bell menu (the browser-notification equivalent). */
  public static java.util.function.Consumer<String> desktopNotifier = msg -> {
    if (!PREFS.getBoolean("desktopAlerts", false)) return;
    try {
      // Message passed as an argument, never spliced into the script.
      new ProcessBuilder("osascript", "-e", "on run argv", "-e", "display notification (item 1 of argv) with title \"FloodSense\"", "-e", "end run", msg)
          .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    } catch (Exception ignored) {
      // Notifications unavailable; the in-app toast still shows.
    }
  };

  public static void listen(Runnable r) {
    LISTENERS.add(r);
  }

  public static void changed() {
    for (Runnable r : LISTENERS) r.run();
  }

  // ---------- derived ----------
  public static boolean live() {
    return mode.equals("live");
  }

  public static void setMode(String m) {
    mode = m;
    PREFS.put("mode", m);
    if (live()) loadLive();
    changed();
  }

  public static void setArea(String id) {
    Demo.Area a = Demo.area(id);
    if (a == null) return;
    if (a.simulation()) area = id;
    if (a.live()) liveArea = id;
    changed();
  }

  public static Demo.LiveRain liveRainFor(String id) {
    if (!live()) return null;
    Weather.LocationWeather w = weather.get(id);
    return w == null ? null : Weather.liveRainAt(w, 0);
  }

  public static String liveSource() {
    return !weather.isEmpty() ? "open-meteo" : liveStatus.equals("ready") ? "neighbourhood" : "none";
  }

  public static Demo.Scenario scenarioFor(String id) {
    if (live()) {
      ZoneRain r = liveRain.get(id);
      return new Demo.Scenario(r == null || r.rainfall() == null ? 0 : r.rainfall(), 0, true);
    }
    return userScenario;
  }

  public static List<Report> scoreReports() {
    if (!live()) return reports;
    List<Report> out = new ArrayList<>(liveReports);
    for (Report r : reports) if ("community".equals(r.source())) out.add(r);
    return out;
  }

  public static Demo.Breakdown breakdown(String id) {
    return Demo.riskBreakdown(Demo.zone(id), scenarioFor(id), scoreReports(), liveRainFor(id));
  }

  public static int risk(String id) {
    return breakdown(id).total();
  }

  public record Ranked(Demo.Zone zone, int risk) {}

  public static List<Ranked> riskList() {
    List<Ranked> out = new ArrayList<>();
    for (Demo.Zone z : Demo.ZONES) out.add(new Ranked(z, risk(z.id())));
    out.sort(Comparator.comparingInt(Ranked::risk).reversed());
    return out;
  }

  public static double displayRain() {
    if (!live()) return Demo.rainfallAt(userScenario);
    double sum = 0;
    int n = 0;
    for (Demo.Zone z : Demo.ZONES) {
      Demo.LiveRain lr = liveRainFor(z.id());
      Double v = lr != null ? Double.valueOf(lr.rateMmHr()) : liveRain.containsKey(z.id()) ? liveRain.get(z.id()).rainfall() : null;
      if (v != null) {
        sum += v;
        n++;
      }
    }
    return n == 0 ? 0 : sum / n;
  }

  public static List<Weather.Alert> alerts() {
    List<Weather.Alert> a = new ArrayList<>(alertMap.values());
    a.sort((x, y) -> Weather.rank(y.level()) - Weather.rank(x.level()));
    return a;
  }

  // ---------- toast ----------
  public static void notify(String message) {
    notify(message, null, null);
  }

  public static void notify(String message, String actionLabel, Runnable action) {
    if (toastTimer != null) toastTimer.stop();
    toast = new Toast(System.nanoTime(), message, actionLabel, action);
    toastTimer = new Timer(action != null ? 7000 : 4500, e -> dismissToast());
    toastTimer.setRepeats(false);
    toastTimer.start();
    changed();
  }

  public static void dismissToast() {
    if (toastTimer != null) toastTimer.stop();
    toast = null;
    changed();
  }

  // ---------- loading ----------
  public static void start() {
    loadReports();
    loadWeather();
    if (live()) loadLive();
    new Timer(30000, e -> {
      now = System.currentTimeMillis();
      changed();
    }).start();
    new Timer(10 * 60000, e -> loadWeather()).start();
    new Timer(5 * 60000, e -> {
      if (live()) loadLive();
    }).start();
    new Timer(15000, e -> pollEvents()).start();
  }

  static Report parseReport(Object o) {
    Map<String, Object> m = Json.obj(o);
    Double cm = Json.num(m.get("cm")), ts = Json.num(m.get("timestamp"));
    return new Report(String.valueOf(m.get("id")), String.valueOf(m.get("zone")), cm == null ? 0 : cm.intValue(),
        Boolean.TRUE.equals(m.get("blocked")), Json.str(m.get("note")), ts == null ? 0 : ts.longValue(),
        String.valueOf(m.getOrDefault("source", "community")), Json.str(m.get("photo")), Json.obj(m.get("verification")));
  }

  public static void loadReports() {
    reportsLoading = true;
    reportError = "";
    Api.async(() -> Api.get("/community-reports"), body -> {
      reports.clear();
      for (Object o : Json.arr(Json.get(body, "data"))) reports.add(parseReport(o));
      reportsLoading = false;
      now = System.currentTimeMillis();
      changed();
    }, e -> {
      reportsLoading = false;
      reportError = e.getMessage();
      changed();
    });
  }

  public static void resetReports(Runnable done) {
    Api.async(() -> Api.post("/community-reports/reset", Json.map()), body -> {
      loadReports();
      notify("Demo reports reset to the sample entries.");
      if (done != null) done.run();
    }, e -> {
      reportError = e.getMessage();
      changed();
    });
  }

  public static void addReport(Map<String, Object> input, Runnable done, java.util.function.Consumer<String> fail) {
    Api.async(() -> Api.post("/community-reports", input), body -> {
      Report r = parseReport(Json.get(body, "data"));
      reports.add(0, r);
      now = System.currentTimeMillis();
      notify(T.f("Report for {zone} saved by the report service.", "zone", T.t(Demo.zone(r.zone()).name())));
      if (done != null) done.run();
    }, e -> {
      if (fail != null) fail.accept(e.getMessage());
    });
  }

  public static void loadWeather() {
    if (weather.isEmpty()) weatherStatus = "loading";
    Api.async(() -> {
      List<Weather.Point> pts = new ArrayList<>();
      for (Demo.Zone z : Demo.ZONES) pts.add(new Weather.Point(z.id(), z.lat(), z.lng()));
      return Weather.fetch(pts);
    }, data -> {
      weather.clear();
      weather.putAll(data);
      weatherUpdated = System.currentTimeMillis();
      weatherStatus = "ready";
      weatherError = "";
      alertMap.clear();
      for (Demo.Zone z : Demo.ZONES) {
        Weather.LocationWeather w = data.get(z.id());
        if (w != null) alertMap.put(z.id(), Weather.buildAlert(w, z.name(), z.vulnerability() >= 0.9));
      }
      checkNotify();
      changed();
    }, e -> {
      weatherStatus = weather.isEmpty() ? "error" : "ready";
      weatherError = "Live weather is unavailable right now. Check your connection and retry.";
      changed();
    });
  }

  static void checkNotify() {
    long t = System.currentTimeMillis();
    List<Weather.Alert> fresh = new ArrayList<>();
    for (Weather.Alert a : alertMap.values()) {
      Object[] prev = NOTIFIED.get(a.id());
      if (Weather.shouldNotify(prev == null ? null : (String) prev[0], prev == null ? null : (Long) prev[1], a.level(), t)) {
        fresh.add(a);
        NOTIFIED.put(a.id(), new Object[] {a.level(), t});
      } else if (prev == null || Weather.rank(a.level()) < Weather.rank((String) prev[0])) NOTIFIED.put(a.id(), new Object[] {a.level(), t});
    }
    if (fresh.isEmpty()) return;
    fresh.sort((x, y) -> Weather.rank(y.level()) - Weather.rank(x.level()));
    String msg = T.t(fresh.get(0).title()) + (fresh.size() > 1 ? " " + T.f("(+{n} more)", "n", fresh.size() - 1) : "");
    notify(msg);
    if (desktopNotifier != null) desktopNotifier.accept(msg);
  }

  public static void loadLive() {
    Api.async(() -> {
      List<LiveArea> out = new ArrayList<>();
      for (Object a : Json.arr(Json.get(Api.get("/areas"), "data"))) {
        String slug = String.valueOf(Json.get(a, "slug"));
        Object d = Api.get("/areas/" + slug);
        out.add(new LiveArea(slug, String.valueOf(Json.get(a, "name")), Json.num(Json.get(a, "coordinates", "lat")),
            Json.num(Json.get(a, "coordinates", "lng")), Json.num(Json.get(d, "weather", "rainfallMmPerHr")),
            String.valueOf(Json.get(d, "weather", "source")), Json.str(Json.get(d, "weather", "observedAt")),
            Json.arr(Json.get(d, "reports")), String.valueOf(Json.get(d, "dataMode"))));
      }
      return out;
    }, data -> {
      liveAreas.clear();
      liveAreas.addAll(data);
      liveRain.clear();
      for (Demo.Zone z : Demo.ZONES) {
        LiveArea best = null;
        double bestKm = 1e9;
        for (LiveArea a : data) {
          if (a.rainfall() == null) continue;
          double km = Demo.distanceKm(z.lat(), z.lng(), a.lat(), a.lng());
          if (km < bestKm) {
            bestKm = km;
            best = a;
          }
        }
        liveRain.put(z.id(), best == null ? new ZoneRain(null, "", 0, "", null)
            : new ZoneRain(best.rainfall(), best.name(), bestKm, best.source(), best.observedAt()));
      }
      liveReports.clear();
      for (LiveArea a : data) {
        if (Demo.ZONES.stream().noneMatch(z -> z.id().equals(a.slug()))) continue;
        for (Object r : a.reports()) {
          Double cm = Json.num(Json.get(r, "reportedWaterDepthCm"));
          long ts = 0;
          try {
            ts = java.time.Instant.parse(String.valueOf(Json.get(r, "createdAt"))).toEpochMilli();
          } catch (Exception ignored) {
            // unknown time
          }
          liveReports.add(new Report("confirmed-" + Json.get(r, "id"), a.slug(), cm == null ? 0 : cm.intValue(),
              "DRAIN_BLOCKAGE".equals(Json.get(r, "reportType")), Json.get(r, "streetName") + ": " + Json.get(r, "description"),
              ts, "confirmed", null, null));
        }
      }
      liveUpdated = System.currentTimeMillis();
      liveSample = data.stream().anyMatch(d -> "synthetic".equals(d.mode()) || d.source().matches("(?i).*(synthetic|sample|demo|scenario).*"));
      liveStatus = "ready";
      serverReady = true;
      changed();
    }, e -> {
      if (!liveStatus.equals("ready")) liveStatus = "unavailable";
      changed();
    });
  }

  public static void refreshLive() {
    loadWeather();
    loadLive();
  }

  static void pollEvents() {
    Api.async(() -> Api.get("/alerts/events?since=" + eventsSince), body -> {
      realtime = "connected";
      Double n = Json.num(Json.get(body, "now"));
      if (n != null) eventsSince = n.longValue();
      List<Object> ev = Json.arr(Json.get(body, "data"));
      if (ev != null && !ev.isEmpty()) {
        for (Object e : ev) events.add(0, e);
        while (events.size() > 50) events.remove(events.size() - 1);
        Object last = ev.get(ev.size() - 1);
        if ("alert:test".equals(Json.get(last, "type"))) notify(T.t(String.valueOf(Json.get(last, "title"))));
        else notify(T.f("Confirmed report: {street}", "street", String.valueOf(Json.get(last, "report", "streetName"))));
        if (live()) loadLive();
        changed();
      }
    }, e -> {
      realtime = "reconnecting";
    });
  }
}
