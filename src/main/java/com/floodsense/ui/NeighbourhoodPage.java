package com.floodsense.ui;

import com.floodsense.core.Json;
import com.floodsense.core.Places;
import com.floodsense.core.Weather;
import java.awt.Color;
import java.awt.FileDialog;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.Timer;

/** My neighbourhood (components/StreetMonitor.tsx + NeighbourhoodGuide.tsx + AlertSubscription.tsx). */
public final class NeighbourhoodPage implements Shell.Page {
  static final int[] RETRY_DELAYS = {15000, 30000, 60000, 120000};
  String service = "connecting", serviceNote = "", error = "", picked = Store.liveArea;
  int failures;
  Integer retryIn;
  boolean busy, loading = true;
  List<Map<String, Object>> areas = new ArrayList<>();
  Map<String, Object> dashboard;
  List<Object> mine = new ArrayList<>(), pending = new ArrayList<>();
  Map<String, Object> prefs;
  boolean emailConfigured;
  String prefsError = "", testLevel = "warning";
  final Map<String, String> photos = new HashMap<>();
  final Map<String, boolean[]> open = new HashMap<>();
  final Map<String, boolean[]> potholesOpen = new HashMap<>();
  // report form
  String formStreet = "", formType = "FLOODING", photo, photoName, suggestion = "", suggestMsg = "";
  boolean suggesting;
  final Ui.Field depth = new Ui.Field("", null);
  final Ui.Area description = new Ui.Area("", null, 3);
  final MapView map = new MapView(300);
  final MapView.Markers markers = new MapView.Markers();
  String fitKey = "";
  Timer retryTimer, poll = new Timer(15000, e -> {
    if (Shell.current == this && "online".equals(service)) loadDashboard(false);
  });
  Timer checkPoll = new Timer(5000, e -> {
    if (checking()) refreshPersonal();
  });

  public NeighbourhoodPage() {
    map.radius = 0;
    map.layers.add(markers);
    poll.start();
    checkPoll.start();
  }

  @Override
  public String key() {
    return "My neighbourhood";
  }

  @Override
  public String icon() {
    return "Droplets";
  }

  @Override
  public void shown() {
    if (!"online".equals(service)) connect();
    else loadDashboard(false);
  }

  // ---------- data ----------

  String area() {
    for (Map<String, Object> a : areas) if (picked.equals(a.get("slug"))) return picked;
    return areas.isEmpty() ? "" : String.valueOf(areas.get(0).get("slug"));
  }

  String areaName() {
    String a = area();
    for (Map<String, Object> x : areas) if (a.equals(x.get("slug"))) return String.valueOf(x.get("name"));
    return a;
  }

  void connect() {
    Api.async(() -> Api.get("/areas"), body -> {
      List<Map<String, Object>> merged = new ArrayList<>();
      for (Object o : Json.arr(Json.get(body, "data"))) {
        Places.Neighbourhood n = Places.neighbourhood(String.valueOf(Json.get(o, "slug")));
        Double la = Json.num(Json.get(o, "coordinates", "lat")), lo = Json.num(Json.get(o, "coordinates", "lng"));
        merged.add(Json.map("slug", Json.get(o, "slug"), "name", Json.get(o, "name"), "lat", la != null ? la : n == null ? null : n.lat(),
            "lng", lo != null ? lo : n == null ? null : n.lng()));
      }
      if (merged.isEmpty()) {
        offline("No areas have been imported yet.");
        return;
      }
      areas = merged;
      service = "online";
      serviceNote = "";
      retryIn = null;
      failures = 0;
      if (Api.token != null)
        Api.async(() -> Api.get("/auth/me"), me -> {
          Api.user = Json.obj(Json.get(me, "user"));
          refreshPersonal();
        }, e -> {});
      loadDashboard(true);
      loadWeather(false);
    }, e -> offline(e.getMessage()));
  }

  void offline(String note) {
    service = "offline";
    serviceNote = note == null ? "Service unavailable." : note;
    failures++;
    loading = false;
    areas = new ArrayList<>();
    for (Places.Neighbourhood n : Places.NEIGHBOURHOODS) areas.add(Json.map("slug", n.slug(), "name", n.name(), "lat", n.lat(), "lng", n.lng()));
    loadWeather(false);
    if (retryTimer != null) retryTimer.stop();
    if (failures <= RETRY_DELAYS.length) {
      int delay = RETRY_DELAYS[failures - 1];
      retryIn = delay / 1000;
      retryTimer = new Timer(delay, e -> connect());
      retryTimer.setRepeats(false);
      retryTimer.start();
    } else retryIn = null;
    Shell.queueRebuild();
  }

  final Map<String, Weather.LocationWeather> weather = new HashMap<>();
  String weatherStatus = "loading", weatherError = "";
  long weatherAt;
  final Timer weatherTimer = new Timer(10 * 60000, e -> loadWeather(true));

  void loadWeather(boolean force) {
    if (!force && System.currentTimeMillis() - weatherAt < 5 * 60000 && weather.keySet().containsAll(slugs())) return;
    List<Weather.Point> pts = new ArrayList<>();
    for (Map<String, Object> a : areas)
      if (a.get("lat") != null && a.get("lng") != null) pts.add(new Weather.Point(String.valueOf(a.get("slug")), Json.num(a.get("lat")), Json.num(a.get("lng"))));
    if (pts.isEmpty()) return;
    weatherTimer.start();
    Api.async(() -> Weather.fetch(pts), d -> {
      weather.putAll(d);
      weatherAt = System.currentTimeMillis();
      weatherStatus = "ok";
      Shell.queueRebuild();
    }, e -> {
      weatherStatus = "error";
      weatherError = e.getMessage();
      Shell.queueRebuild();
    });
  }

  List<String> slugs() {
    List<String> out = new ArrayList<>();
    for (Map<String, Object> a : areas) out.add(String.valueOf(a.get("slug")));
    return out;
  }

  void loadDashboard(boolean reset) {
    String a = area();
    if (a.isEmpty()) return;
    if (reset) {
      dashboard = null;
      loading = true;
      Shell.queueRebuild();
    }
    Api.async(() -> Api.get("/areas/" + a), d -> {
      if (!a.equals(area())) return;
      dashboard = Json.obj(d);
      error = "";
      loading = false;
      Shell.queueRebuild();
    }, e -> {
      loading = false;
      offline(e.getMessage());
    });
  }

  void refreshPersonal() {
    if (Api.user == null) return;
    boolean admin = "admin".equals(Api.user.get("role"));
    Api.async(() -> {
      List<Object> m = Json.arr(Json.get(Api.get("/reports/mine"), "data"));
      List<Object> p = admin ? new ArrayList<>(Json.arr(Json.get(Api.get("/reports/pending"), "data"))) : new ArrayList<>();
      p.sort((x, y) -> reviewOrder(x) - reviewOrder(y));
      Object pr = prefs == null ? Api.get("/alerts/prefs") : null;
      return new Object[] {m, p, pr};
    }, r -> {
      mine = (List<Object>) r[0];
      pending = (List<Object>) r[1];
      if (r[2] != null) {
        prefs = new HashMap<>(Json.obj(Json.get(r[2], "data")));
        prefs.putIfAbsent("email", false);
        prefs.putIfAbsent("areas", new ArrayList<>());
        prefs.putIfAbsent("minLevel", "warning");
        emailConfigured = Boolean.TRUE.equals(Json.get(r[2], "emailConfigured"));
      }
      Shell.queueRebuild();
    }, e -> {
      error = e.getMessage();
      Shell.queueRebuild();
    });
  }

  static int reviewOrder(Object r) {
    Object v = Json.get(r, "verification");
    if (v == null || !"done".equals(Json.get(v, "state"))) return 3;
    Object verdict = Json.get(v, "verdict");
    return "suspicious".equals(verdict) ? 0 : "needs_review".equals(verdict) ? 1 : 2;
  }

  boolean checking() {
    for (List<Object> l : List.of(mine, pending)) for (Object r : l) if ("running".equals(Json.get(r, "verification", "state"))) return true;
    return false;
  }

  void action(Api.Work<Object> work, java.util.function.Consumer<Object> after) {
    busy = true;
    error = "";
    Shell.rebuild();
    Api.async(work, r -> {
      busy = false;
      after.accept(r);
      Shell.queueRebuild();
    }, e -> {
      busy = false;
      error = e.getMessage();
      Shell.queueRebuild();
    });
  }

  static long ts(Object o) {
    if (o instanceof Number n) return n.longValue();
    if (o instanceof String s && !s.isEmpty()) try {
      return Instant.parse(s).toEpochMilli();
    } catch (Exception ignored) {
      // fall through
    }
    return System.currentTimeMillis();
  }

  static String cap(String s) {
    if (s == null || s.isEmpty()) return "";
    return s.charAt(0) + s.substring(1).replace('_', ' ').toLowerCase();
  }

  // ---------- actions ----------

  void startReport() {
    if (!"online".equals(service)) {
      Shell.navigate("Community reports");
      return;
    }
    if (Api.user != null) {
      Shell.scrollToBottom();
      return;
    }
    AuthDialog.open(u -> {
      Store.notify(T.f("Signed in as {name}.", "name", u.get("name")));
      prefs = null;
      refreshPersonal();
      Shell.rebuild();
      Shell.scrollToBottom();
    });
  }

  void submitReport() {
    String a = area();
    Double cm;
    try {
      cm = Double.parseDouble(depth.getText().trim());
    } catch (Exception e) {
      cm = null;
    }
    String desc = description.getText().trim();
    if (formStreet.isEmpty() || cm == null || cm < 0 || cm > 200 || desc.isEmpty() || desc.length() > 500) {
      error = T.t("Choose a street, enter a depth between 0 and 200 cm and describe what you saw.");
      Shell.rebuild();
      return;
    }
    Map<String, Object> body = Json.map("streetId", formStreet, "reportType", formType, "reportedWaterDepthCm", cm, "description", desc, "areaSlug", a);
    if (photo != null) body.put("photo", Json.map("mime", "image/jpeg", "data", photo.substring(photo.indexOf(',') + 1)));
    action(() -> Api.post("/reports", body), r -> {
      depth.setText("");
      description.setText("");
      photo = null;
      formStreet = "";
      suggestion = "";
      Store.notify(T.t("Report saved for review. An automated check is running; a moderator makes the final decision and you earn points if it is confirmed."));
      refreshPersonal();
    });
  }

  void moderate(String id, String status) {
    action(() -> Api.call("PATCH", "/reports/" + id + "/status", Json.map("status", status)), r -> {
      photos.remove(id);
      refreshPersonal();
      loadDashboard(false);
      Double pts = Json.num(Json.get(r, "pointsAwarded"));
      Store.notify(status.equals("confirmed") ? pts != null && pts > 0 ? T.f("Report confirmed. The contributor earned {n} points.", "n", pts.intValue())
          : T.t("Report confirmed.") : T.t("Report rejected."));
    });
  }

  void pickPhoto() {
    FileDialog fd = new FileDialog(Shell.frame, T.t("Choose a photo"), FileDialog.LOAD);
    fd.setFilenameFilter((dir, name) -> name.toLowerCase().matches(".*\\.(jpe?g|png|webp)$"));
    fd.setVisible(true);
    if (fd.getFile() == null) return;
    File f = new File(fd.getDirectory(), fd.getFile());
    error = "";
    try {
      if (f.length() > 5 * 1024 * 1024) throw new IllegalArgumentException();
      BufferedImage img = ImageIO.read(f);
      if (img == null) throw new IllegalArgumentException();
      photo = ReportDialog.shrink(img);
      photoName = f.getName();
      if (photo == null) throw new IllegalArgumentException();
    } catch (Exception e) {
      photo = null;
      error = T.t("Choose a JPG, PNG or WebP image under 5 MB.");
    }
    Shell.rebuild();
  }

  void suggestCategory() {
    String d = description.getText().trim();
    if (d.length() < 5) {
      suggestMsg = T.t("Write a short description first.");
      Shell.rebuild();
      return;
    }
    suggesting = true;
    suggestMsg = "";
    Shell.rebuild();
    Api.async(() -> Api.post("/ai/categorise", Json.map("description", d)), r -> {
      suggesting = false;
      suggestion = String.valueOf(Json.get(r, "data", "category"));
      Shell.queueRebuild();
    }, e -> {
      suggesting = false;
      suggestMsg = e.getMessage();
      Shell.queueRebuild();
    });
  }

  static final String[][] TYPES = {{"FLOODING", "Flooding"}, {"POTHOLE", "Pothole"}, {"DRAIN_BLOCKAGE", "Drain blockage"}, {"TRAFFIC_STUCK", "Traffic stuck"}};

  static String typeLabel(String v) {
    for (String[] t : TYPES) if (t[0].equals(v)) return t[1];
    return v;
  }

  // ---------- UI helpers ----------

  static Supplier<Color>[] tone(String tone) {
    String f = tone.equals("high") ? "rose" : tone.equals("watch") ? "amber" : "emerald";
    String ink = f.equals("amber") ? "-900" : "-800";
    @SuppressWarnings("unchecked")
    Supplier<Color>[] s = new Supplier[] {() -> Theme.ld(Theme.tw(f + "-50"), Theme.alpha(Theme.tw(f + "-500"), 0.12)),
      () -> Theme.ld(Theme.tw(f + ink), Theme.tw(f + "-200"))};
    return s;
  }

  static JComponent outlook(String type, Integer rank) {
    Places.Outlook o = Places.streetOutlook(type, rank);
    Supplier<Color>[] t = tone(o.tone());
    return Ui.card(t[0], null, 8, 0, 0, Ui.raw(T.f("Weather outlook: {text}", "text", T.t(o.text())), Theme.font(12, 600), t[1])).pad(8, 12, 8, 12);
  }

  static JComponent mapLink(String query) {
    Ui.Btn b = Ui.btn("Map", "ExternalLink", Ui.Kind.GHOST, () -> W.openUrl("https://www.google.com/maps/search/?api=1&query="
        + java.net.URLEncoder.encode(query + ", Bengaluru", java.nio.charset.StandardCharsets.UTF_8))).iconRight().xs();
    b.customText = W.BLUE700;
    return b;
  }

  static Ui.Pill typeChip(String t) {
    return new Ui.Pill(T.t(t), () -> Theme.ld("#f1f5f9", "#1e293b"), W.SLATE600).font(Theme.font(12, 600)).size(8, 22).rounded(6);
  }

  static Supplier<Color> statusColor(String s) {
    return switch (s) {
      case "CLEAR" -> () -> Theme.hex("#059669");
      case "WATERLOGGED" -> () -> Theme.hex("#d97706");
      case "FLOODED", "IMPASSABLE" -> () -> Theme.hex("#e11d48");
      default -> () -> Theme.hex("#64748b");
    };
  }

  static String statusSeverity(String s) {
    return switch (s) {
      case "CLEAR" -> "low";
      case "WATERLOGGED" -> "watch";
      case "FLOODED", "IMPASSABLE" -> "high";
      default -> "unknown";
    };
  }

  static Ui.Text h(String s) {
    return Ui.text(s, Theme.heading(16, 800), Theme::heading);
  }

  // ---------- build ----------

  @Override
  public JComponent build() {
    String area = area(), areaName = areaName();
    Weather.LocationWeather w = weather.get(area);
    Weather.Alert alert = w == null ? null : Weather.buildAlert(w, areaName, false);
    int rank = alert == null ? 0 : Weather.rank(alert.level());
    Integer rankOrNull = alert == null ? null : rank;
    Places.Neighbourhood local = Places.neighbourhood(area);
    boolean online = "online".equals(service), offline = "offline".equals(service);
    Map<String, Object> user = Api.user;

    Ui.Box page = Ui.col(20);
    page.add(W.pageHeader("My neighbourhood", "Street conditions, local observations and area alerts in one place.",
        Ui.secondary("Refresh", "RefreshCw", () -> {
          loadWeather(true);
          if (online) loadDashboard(false);
          else connect();
        }).disabled(busy || area.isEmpty()), Ui.primary("Report a condition", "Plus", this::startReport)));

    if (!Store.live()) {
      Ui.Btn sw = Ui.btn("Switch to Live", null, Ui.Kind.LINK, () -> Store.setMode("live"));
      page.add(Ui.card(Theme::panel, W.BORDER, 12, 0, 0, Ui.flow(6, Ui.raw(T.t("This page always shows live neighbourhood data, even in Simulation."),
          Theme.font(14, 400), W.SLATE700), sw)).pad(12, 16, 12, 16));
    }
    Ui.Select sel = new Ui.Select(area, v -> {
      picked = v;
      Store.setArea(v);
      fitKey = "";
      loadDashboard(true);
    });
    if (areas.isEmpty()) sel.disabledOpt("", "Loading areas…");
    for (Map<String, Object> a : areas) sel.opt(String.valueOf(a.get("slug")), String.valueOf(a.get("name")));
    String conn = online ? "Area alerts connected" : offline ? "Reference mode · live weather active" : "Connecting to neighbourhood service…";
    Ui.Pill connPill = offline ? new Ui.Pill(T.t(conn), () -> Theme.ld(Theme.tw("amber-50"), Theme.alpha(Theme.tw("amber-500"), 0.12)),
        () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-200"))).stroke(() -> Theme.ld(Theme.tw("amber-200"), Theme.alpha(Theme.tw("amber-400"), 0.3)))
        : new Ui.Pill(T.t(conn), () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.12)), W.BLUE700)
            .stroke(() -> Theme.ld(Theme.tw("blue-100"), Theme.alpha(Theme.tw("blue-400"), 0.3)));
    page.add(Ui.flow(12, Ui.width(sel, 320), connPill.icon("Radio").font(Theme.font(12, 600)).size(12, 34)));

    if (offline) {
      Ui.Btn re = Ui.btn("Try to reconnect now", null, Ui.Kind.LINK, this::connect).xs();
      re.customText = () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-200"));
      page.add(Ui.card(() -> Theme.ld(Theme.tw("amber-50"), Theme.alpha(Theme.tw("amber-500"), 0.12)), () -> Theme.ld(Theme.tw("amber-200"), Theme.alpha(Theme.tw("amber-400"), 0.3)),
          12, 16, 4, Ui.text("Live street reports are temporarily unavailable.", Theme.font(14, 700), () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-100"))),
          Ui.raw(T.t(serviceNote) + " " + T.t("Showing neighbourhood reference data with live weather, alerts, helplines and BBMP flood-prone locations instead.") + " "
              + (retryIn != null ? T.f("Reconnecting automatically in about {s} s.", "s", retryIn) : T.t("Automatic reconnection paused.")),
              Theme.font(12, 400), () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-100"))).lh(1.65), Ui.align(re, "start")));
    }
    if (!error.isEmpty()) page.add(errorBox(error));

    // Weather
    Ui.Surface wp = Ui.panel(16, h(areaName.isEmpty() ? T.t("Weather in this area") : T.f("Weather in {place}", "place", T.t(areaName))));
    if (alert != null && rank >= 1) wp.add(alertBox(alert));
    wp.add(w != null ? W.weatherNow(areaName, w, alert) : Ui.text(weatherStatus.equals("loading") ? "Loading live weather…" : weatherStatus.equals("error") ? weatherError : "Live weather unavailable for this area.",
        Theme.font(12, 400), W.SLATE600));
    page.add(wp);

    // Tiles
    String rainfall = dashboard != null && Json.num(Json.get(dashboard, "weather", "rainfallMmPerHr")) != null
        ? W.f1(Json.num(Json.get(dashboard, "weather", "rainfallMmPerHr"))) + " mm/h" : w != null ? W.f1(w.rateMmHr()) + " mm/h" : null;
    String rainSource = dashboard != null && Json.num(Json.get(dashboard, "weather", "rainfallMmPerHr")) != null ? String.valueOf(Json.get(dashboard, "weather", "source"))
        : w != null ? "Open-Meteo" : dashboard == null ? "" : String.valueOf(Json.get(dashboard, "weather", "source"));
    Object[][] tiles = offline ? new Object[][] {{"Key streets", local == null ? "0" : String.valueOf(local.streets().size()), "MapPin"},
      {"Weather alert", alert != null ? T.t(Weather.label(alert.level())) : "—", "TriangleAlert"}, {"Rain now", rainfall == null ? "—" : rainfall, "CloudRain"},
      {"Temperature", w != null ? W.f1(w.tempC()) + "°C" : "—", "Thermometer"}}
        : new Object[][] {{"Monitored streets", dashboard == null ? null : num(Json.get(dashboard, "summary", "totalMonitoredStreets")), "MapPin"},
          {"Flooded / impassable", dashboard == null ? null : num(Json.get(dashboard, "summary", "floodedOrImpassableCount")), "Droplets"},
          {"Rainfall", dashboard == null ? null : rainfall == null ? "—" : rainfall, "CloudRain"},
          {"Active observations", dashboard == null ? null : num(Json.get(dashboard, "summary", "activeAreaReports")), "MessageSquare"}};
    Ui.Box tg = Ui.grid(Ui.bp(2, 950, 4), 12);
    for (Object[] t : tiles) {
      Ui.Surface s = Ui.panel(0, Ui.align(Ui.icon((String) t[2], 19, W.BLUE700), "start"), Ui.gap(12), Ui.text((String) t[0], Theme.font(12, 400), W.SLATE600), Ui.gap(4),
          t[1] == null ? Ui.raw("…", Theme.heading(24, 800), W.SLATE500) : Ui.raw((String) t[1], Theme.heading(24, 800), W.SLATE800));
      s.pad(16, 20, 16, 20);
      tg.add(s);
    }
    page.add(tg);

    page.add(streets(area, areaName, local, rankOrNull, rainfall, rainSource, offline));

    // Observations + alert stream
    Ui.Surface obs = Ui.panel(0, h(T.t("Community observations")));
    if (offline) obs.add(localReports(local));
    else obs.add(Ui.gap(4), Ui.text("Confirmed observations for the selected area.", Theme.font(12, 400), W.SLATE600));
    if (dashboard != null) {
      List<Object> reps = Json.arr(dashboard.get("reports"));
      if (reps == null || reps.isEmpty()) obs.add(Ui.gap(16), Ui.text("No active observations in this area.", Theme.font(14, 400), W.SLATE600));
      else for (Object r : reps) {
        Double d = Json.num(Json.get(r, "reportedWaterDepthCm"));
        obs.add(Ui.gap(16), Ui.divider(), Ui.gap(16), Ui.rowBetween(12, Ui.flex(Ui.raw(String.valueOf(Json.get(r, "streetName")), Theme.font(14, 700), Theme::text), 1),
            Ui.depth(d == null ? 0 : d.intValue())), Ui.gap(4), Ui.raw(String.valueOf(Json.get(r, "description")), Theme.font(14, 400), W.SLATE700).lh(1.5), Ui.gap(8),
            Ui.raw(T.t(String.valueOf(Json.get(r, "source"))) + " · " + W.relative(ts(Json.get(r, "createdAt"))), Theme.font(12, 400), W.SLATE600));
      }
    }
    Ui.Box streamHead = Ui.rowBetween(12, Ui.flex(Ui.col(4, h(T.t("Area alert stream")),
        Ui.text("Weather alerts and new events for this area during your visit.", Theme.font(12, 400), W.SLATE600)), 1));
    if (user != null && "admin".equals(user.get("role")) && dashboard != null && Boolean.TRUE.equals(dashboard.get("simulationEnabled")))
      streamHead.add(Ui.secondary("Simulate cloudburst", "CloudRain", () -> action(() -> Api.post("/ai/simulate-rain/" + area, Json.map()), r -> {
        loadDashboard(false);
        Store.notify(T.t("Synthetic cloudburst saved for this area."));
      })).disabled(busy));
    Ui.Surface stream = Ui.panel(0, streamHead);
    if (alert != null) {
      Color[] st = Theme.alertStyle(alert.level());
      stream.add(Ui.gap(16), Ui.card(() -> Theme.alertStyle(alert.level())[0], () -> Theme.alertStyle(alert.level())[1], 8, 12, 4,
          Ui.raw(T.t(Weather.label(alert.level())) + " · " + T.t("weather"), Theme.font(14, 700), () -> Theme.alertStyle(alert.level())[2]),
          Ui.raw(alert.reasons().isEmpty() ? T.t(w.condition()) + ". " + T.t("No significant rain expected in the next 6 hours.") : String.join(" · ", alert.reasons().stream().map(T::t).toList()),
              Theme.font(14, 400), () -> Theme.alertStyle(alert.level())[2]).lh(1.5),
          Ui.raw("Open-Meteo · " + W.relative(w.observedAt()), Theme.font(12, 400), () -> Theme.alertStyle(alert.level())[2])));
      st.getClass();
    }
    List<Object> evs = new ArrayList<>();
    for (Object e : Store.events) if (area.equals(Json.get(e, "areaSlug"))) evs.add(e);
    if (evs.isEmpty())
      stream.add(Ui.gap(16), Ui.text(offline ? "Community alerts resume when the neighbourhood service reconnects."
          : "No new community alerts. Confirmed reports and demo cloudbursts appear here when alerts are connected.", Theme.font(14, 400), W.SLATE600).lh(1.5));
    for (Object e : evs.subList(0, Math.min(10, evs.size()))) {
      String title = Json.get(e, "report") != null ? String.valueOf(Json.get(e, "report", "streetName")) : T.t(String.valueOf(Json.get(e, "title") == null ? "Area update" : Json.get(e, "title")));
      String body = Json.get(e, "report") != null ? String.valueOf(Json.get(e, "report", "description")) : String.valueOf(Json.get(e, "type"));
      stream.add(Ui.gap(16), Ui.card(() -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.12)), null, 8, 12, 4,
          Ui.raw(title, Theme.font(14, 700), Theme::text), Ui.raw(body, Theme.font(14, 400), Theme::text), Ui.raw(W.relative(ts(Json.get(e, "timestamp"))), Theme.font(12, 400), W.SLATE600)));
    }
    Ui.Box two = new Ui.Box(new OverviewPage.Ratio(1.5, 1, 20, 950));
    two.add(obs, stream);
    page.add(two);

    page.add(guide(local, areaName, rank));

    if (offline) {
      Ui.Btn cr = Ui.btn("Community reports", null, Ui.Kind.LINK, () -> Shell.navigate("Community reports"));
      page.add(Ui.panel(8, h(T.t("Report an observation")), Ui.flow(4, Ui.raw(T.t("Signing in and moderated street reports need the neighbourhood service, which is reconnecting. You can still add an observation in"),
          Theme.font(14, 400), W.SLATE700), cr, Ui.raw(T.t(", or call 1533 to report waterlogging to the civic authority."), Theme.font(14, 400), W.SLATE700))));
    }
    if (user != null && online) {
      page.add(reportForm(user));
      page.add(submissions());
      page.add(alertSubscription("admin".equals(user.get("role"))));
      if ("admin".equals(user.get("role"))) page.add(review());
    }
    return page;
  }

  static String num(Object o) {
    Double d = Json.num(o);
    return d == null ? "—" : String.valueOf(d.intValue());
  }

  static JComponent errorBox(String msg) {
    return Ui.card(() -> Theme.ld(Theme.tw("rose-50"), Theme.alpha(Theme.tw("rose-500"), 0.12)), () -> Theme.ld(Theme.tw("rose-200"), Theme.alpha(Theme.tw("rose-400"), 0.3)),
        12, 16, 0, Ui.raw(T.t(msg), Theme.font(14, 400), () -> Theme.ld(Theme.tw("rose-800"), Theme.tw("rose-200"))));
  }

  static JComponent alertBox(Weather.Alert a) {
    Supplier<Color> ink = () -> Theme.alertStyle(a.level())[2];
    return Ui.card(() -> Theme.alertStyle(a.level())[0], () -> Theme.alertStyle(a.level())[1], 12, 12, 4, Ui.raw(T.t(a.title()), Theme.font(12, 700), ink),
        Ui.raw(String.join(" · ", a.reasons().stream().map(T::t).toList()), Theme.font(12, 400), ink).lh(1.5), Ui.raw(T.t(a.advice()), Theme.font(12, 400), ink).lh(1.5));
  }

  JComponent streets(String area, String areaName, Places.Neighbourhood local, Integer rank, String rainfall, String rainSource, boolean offline) {
    Ui.Box title = Ui.flow(8, h(T.t("Street conditions")));
    if (dashboard != null) {
      boolean sample = "synthetic".equals(dashboard.get("dataMode")) || String.valueOf(Json.get(dashboard, "weather", "source")).toLowerCase().contains("sample");
      title.add(sample ? Ui.status("watch", "Sample data") : Ui.status("low", T.t("Live") + " · " + T.t(Json.get(dashboard, "weather", "source") == null ? "community reports"
          : String.valueOf(Json.get(dashboard, "weather", "source")))).dot());
    }
    String sub = T.t(offline ? "Outlooks combine live rainfall for the area with the type of road. They are guidance, not observations. Not a safe-travel guarantee."
        : "Moderated community reports, valid for 24 hours, plus a live weather outlook for each road. Not a safe-travel guarantee.");
    if (dashboard != null && "synthetic".equals(dashboard.get("dataMode"))) sub += " " + T.t("Demo: synthetic sample data.");
    if (rainfall != null) sub += " " + T.f("Rainfall {rain} · {source}.", "rain", rainfall, "source", T.t(rainSource == null ? "" : rainSource));
    Ui.Surface p = Ui.panel(16, Ui.col(4, title, Ui.raw(sub, Theme.font(12, 400), W.SLATE600).lh(1.5)));
    Ui.Box grid = Ui.grid(Ui.bp(1, 700, 2), 12);
    if (offline && local != null) {
      for (Places.Street s : local.streets()) {
        Ui.Surface c = Ui.card(() -> null, W.BORDER, 12, 16, 0, Ui.rowTop(8, Ui.flex(Ui.raw(s.name(), Theme.font(14, 600), Theme::text), 1), typeChip(s.streetType())),
            Ui.gap(4), Ui.raw(s.landmark(), Theme.font(12, 400), W.SLATE500), Ui.gap(12), outlook(s.streetType(), rank), Ui.gap(12),
            Ui.rowBetween(8, Ui.flex(Ui.text("Moderated reports unavailable · street condition unknown", Theme.font(12, 400), W.SLATE500), 1),
                mapLink(s.landmark() + ", " + local.name())));
        grid.add(c);
      }
      p.add(grid);
    } else if (dashboard == null && loading) {
      for (int i = 0; i < 4; i++) {
        Ui.Surface c = Ui.card(() -> null, W.BORDER, 12, 16, 8, skel(0.4, 16), skel(0.6, 12), skel(0.33, 24), skel(0.5, 12));
        grid.add(c);
      }
      p.add(grid);
    } else if (dashboard != null) {
      List<Object> sts = Json.arr(dashboard.get("streets"));
      boolean synthetic = "synthetic".equals(dashboard.get("dataMode"));
      markers.items.clear();
      List<double[]> pts = new ArrayList<>();
      for (Object s : sts) {
        Double la = Json.num(Json.get(s, "coordinates", "lat")), lo = Json.num(Json.get(s, "coordinates", "lng"));
        if (la == null || lo == null) continue;
        MapView.Marker m = new MapView.Marker(la, lo, statusColor(String.valueOf(Json.get(s, "floodStatus"))), "");
        m.size = 18;
        Double d = Json.num(Json.get(s, "currentWaterDepthCm"));
        m.tooltip = Json.get(s, "name") + " · " + (d != null ? T.t(cap(String.valueOf(Json.get(s, "floodStatus")))) + " · " + d.intValue() + " cm" : T.t("No moderated report in the last 24 h"));
        markers.items.add(m);
        pts.add(new double[] {la, lo});
      }
      if (!pts.isEmpty()) {
        if (!area.equals(fitKey)) {
          fitKey = area;
          map.fit(pts, 40, 15);
        }
        map.removeAll();
        map.overlay(Ui.col(0, map.zoomBtn("Plus", () -> map.zoomAt(null, 1)), map.zoomBtn("Minus", () -> map.zoomAt(null, -1))), "br", 0, 0, 26, 12);
        Ui.Surface frame = Ui.card(() -> null, W.BORDER, 12, 0, 0, map);
        OverviewPage.clip(frame);
        p.add(frame);
      }
      for (Object s : sts) {
        String name = String.valueOf(Json.get(s, "name")), landmark = (Json.get(s, "landmark") == null ? "" : String.valueOf(Json.get(s, "landmark")));
        Double d = Json.num(Json.get(s, "currentWaterDepthCm"));
        boolean observed = d != null;
        String roadType = Places.streetTypeFor(area, name, landmark);
        String fs = String.valueOf(Json.get(s, "floodStatus"));
        Ui.Surface c = Ui.card(() -> null, W.BORDER, 12, 16, 0);
        c.add(Ui.rowTop(12, Ui.flex(Ui.col(2, Ui.raw(name, Theme.font(14, 700), Theme::text), Ui.raw(landmark, Theme.font(12, 400), W.SLATE600)), 1),
            observed ? Ui.status(statusSeverity(fs), cap(fs)) : typeChip(roadType)));
        if (observed) c.add(Ui.gap(12), Ui.row(8, Ui.depth(d.intValue()), Ui.text("reported water depth", Theme.font(14, 400), Theme::text)));
        c.add(Ui.gap(12), outlook(roadType, rank));
        List<String[]> facts = new ArrayList<>();
        Double dh = Json.num(Json.get(s, "drainageHealthScore"));
        List<Object> ph = Json.arr(Json.get(s, "potholes"));
        Double eta = Json.num(Json.get(s, "estimatedFloodTimeMins"));
        if (dh != null) facts.add(new String[] {"Drainage score", dh.intValue() + "/100"});
        if (synthetic) facts.add(new String[] {"Potholes", String.valueOf(ph == null ? 0 : ph.size())});
        if (eta != null) facts.add(new String[] {"Formula ETA", eta.intValue() + " " + T.t("min")});
        if (!facts.isEmpty()) {
          Ui.Box fl = Ui.flow(20);
          for (String[] f : facts) fl.add(Ui.col(2, Ui.text(f[0], Theme.font(12, 400), W.SLATE600), Ui.raw(f[1], Theme.font(12, 700), Theme::text)));
          c.add(Ui.gap(12), Ui.card(Theme::subtle, null, 8, 12, 0, fl));
        }
        if (ph != null && !ph.isEmpty()) {
          boolean[] o = potholesOpen.computeIfAbsent(String.valueOf(Json.get(s, "id")), k -> new boolean[1]);
          Ui.Btn t = Ui.btn("Pothole details", o[0] ? "ChevronDown" : "ChevronRight", Ui.Kind.GHOST, () -> {
            o[0] = !o[0];
            Shell.rebuild();
          }).xs();
          t.customText = W.BLUE700;
          c.add(Ui.gap(4), Ui.align(t, "start"));
          if (o[0]) for (Object x : ph)
            c.add(Ui.raw(Json.get(x, "landmark") + " · " + T.f("{cm} cm example depth", "cm", num(Json.get(x, "estimatedDepthCm"))) + " · " + T.t(cap(String.valueOf(Json.get(x, "dangerRating")))),
                Theme.font(12, 400), Theme::text));
        }
        String foot = (observed ? T.f("Source: {source}", "source", T.t(String.valueOf(Json.get(s, "source")))) : T.t("No moderated report in the last 24 h"))
            + (Json.get(s, "observedAt") != null ? " · " + W.relative(ts(Json.get(s, "observedAt"))) : "")
            + (synthetic && !facts.isEmpty() ? " · " + T.t("sample values, not measurements") : "");
        c.add(Ui.gap(8), Ui.rowBetween(12, Ui.flex(Ui.raw(foot, Theme.font(12, 400), W.SLATE600), 1), mapLink((landmark.isEmpty() ? name : landmark) + ", " + areaName)));
        grid.add(c);
      }
      p.add(grid);
      if (sts.isEmpty()) p.add(Ui.text("No streets registered for this area.", Theme.font(14, 400), Theme::text));
    } else if (!loading && areas.isEmpty()) p.add(Ui.text("No areas have been imported yet.", Theme.font(14, 400), Theme::text));
    return p;
  }

  static JComponent skel(double frac, int h) {
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(java.awt.Graphics g0) {
        java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
        Ui.antialias(g);
        g.setColor(Theme.ld("#e2e8f0", "#1e293b"));
        g.fillRoundRect(0, 0, (int) (getWidth() * frac), getHeight(), 8, 8);
        g.dispose();
      }
    };
    c.setPreferredSize(new java.awt.Dimension(10, h));
    return c;
  }

  JComponent localReports(Places.Neighbourhood local) {
    String zone = local == null ? null : local.overviewZone();
    Ui.Box b = Ui.col(0);
    b.add(Ui.gap(4), Ui.raw(zone != null && !zone.isEmpty() ? T.f("Observations near {place} from Community reports (unverified, this browser).", "place",
        T.t(com.floodsense.core.Demo.zone(zone).name())) : T.t("This area is not yet covered by Community reports."), Theme.font(12, 400), W.SLATE500));
    List<Store.Report> near = new ArrayList<>();
    if (zone != null) for (Store.Report r : Store.reports) if (zone.equals(r.zone())) near.add(r);
    if (near.isEmpty()) b.add(Ui.gap(16), Ui.text("No observations for this area yet.", Theme.font(14, 400), W.SLATE500));
    for (Store.Report r : near)
      b.add(Ui.gap(16), Ui.divider(), Ui.gap(16), Ui.raw(T.f("{cm} cm water", "cm", r.cm()) + (r.blocked() ? " · " + T.t("drain blocked") : ""), Theme.font(14, 700), Theme::text),
          Ui.gap(4), Ui.raw(r.note(), Theme.font(14, 400), W.SLATE600), Ui.gap(8),
          Ui.raw(T.t("sample".equals(r.source()) ? "Sample entry" : "Community · unverified") + " · " + W.ago(r.timestamp()), Theme.font(12, 400), W.SLATE500));
    b.add(Ui.gap(16), Ui.align(Ui.secondary("Add an observation", null, () -> Shell.navigate("Community reports")).small(), "start"));
    return b;
  }

  JComponent guide(Places.Neighbourhood area, String areaName, int rank) {
    Ui.Surface prof = Ui.panel(0, Ui.row(8, Ui.icon("MapPin", 18, () -> Theme.tw("blue-600")),
        Ui.raw(T.f("{place} flood profile", "place", T.t(areaName)), Theme.heading(18, 800), W.SLATE800)));
    if (area != null) {
      Ui.Box dl = Ui.grid(Ui.bp(2, 560, 3), 12);
      for (String[] f : new String[][] {{"PIN code", area.pincode()}, {"Former BBMP zone", area.formerBbmpZone() == null ? "—" : T.t(area.formerBbmpZone())},
        {"Nearby water bodies", area.waterBodies()}})
        dl.add(Ui.card(Theme::subtle, null, 8, 12, 4, Ui.text(f[0], Theme.font(12, 400), W.SLATE500), Ui.raw(f[1], Theme.font(12, 700), Theme::text)));
      prof.add(Ui.gap(16), dl, Ui.gap(20), Ui.text("BBMP-listed locations within 2.5 km", Theme.font(14, 700), W.SLATE700));
      List<Places.Nearby> near = Places.nearbyBbmp(area.lat(), area.lng(), 2.5);
      Ui.Box counts = Ui.flow(8);
      for (Places.BbmpLayer l : Places.BBMP_LAYERS) {
        long n = near.stream().filter(x -> x.point().layer().equals(l.id())).count();
        counts.add(Ui.card(() -> null, W.BORDER, 999, 0, 0, Ui.row(6, Ui.dot(8, () -> Theme.hex(l.color())), Ui.raw(n + " " + T.t(l.label()), Theme.font(12, 600), Theme::text))).pad(4, 10, 4, 10));
      }
      prof.add(Ui.gap(8), counts, Ui.gap(12));
      Ui.Box list = Ui.col(0);
      int i = 0;
      for (Places.Nearby x : near) {
        if (i >= 6) break;
        if (i++ > 0) list.add(Ui.divider());
        Places.BbmpPoint p = x.point();
        String meta = " · " + T.t(Places.layer(p.layer()).label()) + (p.ward() != null && !p.ward().isEmpty() ? " · " + T.t("ward") + " " + p.ward() : "");
        list.add(Ui.col(0, Ui.rowBetween(12, Ui.flex(Ui.row(0, Ui.raw(p.name(), Theme.font(12, 700), W.SLATE700), Ui.flex(Ui.raw(meta, Theme.font(12, 400), W.SLATE500).lines(1), 1)), 1),
            Ui.raw(W.f1(x.km()) + " km", Theme.font(12, 400), W.SLATE500))).pad(8, 0, 8, 0));
      }
      if (near.isEmpty()) list.add(Ui.text("None listed nearby.", Theme.font(12, 400), W.SLATE500));
      prof.add(list, Ui.gap(8), Ui.text("From the BBMP reference layers shown on the Risk explorer map. Reference locations, not current flooding.", Theme.font(12, 400), W.SLATE500).lh(1.5));
    } else prof.add(Ui.gap(12), Ui.text("No reference profile for this area yet.", Theme.font(14, 400), W.SLATE500));
    List<String> tips = rank >= 3 ? Places.TIPS_FLOOD : rank >= 1 ? Places.TIPS_RAIN : Places.TIPS_CALM;
    prof.add(Ui.gap(20), Ui.row(8, Ui.icon("ShieldCheck", 16, () -> Theme.tw("emerald-600")),
        Ui.text(rank >= 3 ? "Flood safety now" : rank >= 1 ? "Rain safety" : "Be prepared", Theme.font(14, 700), W.SLATE700)), Ui.gap(8));
    Ui.Box tl = Ui.col(6);
    for (String tip : tips) tl.add(Ui.rowTop(8, Ui.raw("•", Theme.font(12, 400), W.SLATE600), Ui.flex(Ui.text(tip, Theme.font(12, 400), W.SLATE600).lh(1.5), 1)));
    prof.add(tl);

    Ui.Surface help = Ui.panel(0, Ui.row(8, Ui.icon("LifeBuoy", 18, () -> Theme.tw("rose-600")), Ui.text("Emergency & civic helplines", Theme.heading(18, 800), W.SLATE800)), Ui.gap(12));
    int i = 0;
    for (Places.Helpline hl : Places.HELPLINES) {
      if (i++ > 0) help.add(Ui.divider());
      Ui.Btn call = Ui.secondary(hl.number(), "Phone", () -> W.copy(hl.number(), T.f("Copied {n}", "n", hl.number()))).xs();
      call.customText = W.BLUE700;
      call.setToolTipText(T.t("Copy number"));
      help.add(Ui.col(0, Ui.rowBetween(12, Ui.flex(Ui.col(2, Ui.text(hl.label(), Theme.font(12, 700), W.SLATE700), Ui.text(hl.note(), Theme.font(12, 400), W.SLATE500)), 1), call)).pad(10, 0, 10, 0));
    }
    help.add(Ui.gap(12), Ui.text("Numbers as published by the civic bodies for Bengaluru rains; BBMP is transitioning to the Greater Bengaluru Authority, so check official channels if a line does not connect. Official forecasts: IMD Bengaluru and KSNDMC's Bengaluru Megha Sandesha app.",
        Theme.font(12, 400), W.SLATE500).lh(1.4));
    Ui.Box two = new Ui.Box(new OverviewPage.Ratio(1.2, 1, 24, 950));
    two.add(prof, help);
    return two;
  }

  JComponent reportForm(Map<String, Object> user) {
    boolean admin = "admin".equals(user.get("role"));
    Ui.Btn out = Ui.secondary("Sign out", null, () -> action(() -> Api.post("/auth/logout", Json.map()), r -> {
      Api.token = null;
      Api.user = null;
      mine = new ArrayList<>();
      pending = new ArrayList<>();
      prefs = null;
    })).disabled(busy);
    Ui.Surface p = Ui.panel(16, Ui.rowBetween(12, Ui.flex(Ui.col(2, Ui.text("Report an observation", Theme.heading(18, 800), Theme::text),
        Ui.raw(T.f("Signed in as {name}", "name", user.get("name")) + (admin ? " · " + T.t("reviewer") : ""), Theme.font(14, 400), W.SLATE600)), 1), out));
    Ui.Select street = new Ui.Select(formStreet, v -> formStreet = v).disabledOpt("", "Select street");
    if (dashboard != null) for (Object s : Json.arr(dashboard.get("streets"))) street.rawOpt(String.valueOf(Json.get(s, "id")), String.valueOf(Json.get(s, "name")));
    Ui.Select type = new Ui.Select(formType, v -> formType = v);
    for (String[] t : TYPES) type.opt(t[0], t[1]);
    Ui.Box photoCol = Ui.col(8, Ui.fieldLabel("Photo (optional, recommended)"));
    if (photo != null) photoCol.add(Ui.row(8, Ui.flex(Ui.raw(photoName, Theme.font(14, 400), W.SLATE700).lines(1), 1), new Ui.IconBtn("Trash2", 40, 16, () -> {
      photo = null;
      Shell.rebuild();
    })));
    else photoCol.add(Ui.align(Ui.secondary("Choose a photo", "ImageIcon", this::pickPhoto), "start"));
    photoCol.add(Ui.text("Resized on this computer with location data removed. Photos are checked automatically; a photo that shows the reported condition earns 5 bonus points. Moderators see it until they review the report.",
        Theme.font(12, 400), W.SLATE600).lh(1.5));
    Ui.Box form = Ui.grid(Ui.bp(1, 560, 2), 16, Ui.labelled("Street", street, null), Ui.labelled("Observation type", type, null),
        Ui.labelled("Observed water depth (cm)", depth, null), Ui.labelled("Description", description, null), photoCol);
    Ui.Box submit = Ui.col(0, Ui.align(Ui.primary("Submit for review", null, this::submitReport).disabled(busy || dashboard == null || Json.arr(dashboard.get("streets")).isEmpty()), "start"));
    form.add(submit);
    p.add(form);
    // Category assistant
    Ui.Box ca = Ui.col(8, Ui.text("Optional category assistance reads your description on this computer. It suggests a category, not water depth or road safety.",
        Theme.font(14, 400), W.SLATE600).lh(1.5), Ui.align(Ui.secondary(suggesting ? "Suggesting…" : "Suggest category", null, this::suggestCategory).disabled(suggesting), "start"));
    if (!suggestion.isEmpty()) {
      Ui.Btn use = Ui.btn("Use this category", null, Ui.Kind.LINK, () -> {
        formType = suggestion;
        suggestion = "";
        Shell.rebuild();
      });
      ca.add(Ui.flow(6, Ui.raw(T.f("Suggested: {category}.", "category", T.t(typeLabel(suggestion))), Theme.font(14, 400), Theme::text), use));
    }
    if (!suggestMsg.isEmpty()) ca.add(Ui.text(suggestMsg, Theme.font(14, 400), W.SLATE600));
    p.add(ca);
    return p;
  }

  JComponent submissions() {
    Ui.Btn rewards = Ui.btn("View rewards", null, Ui.Kind.LINK, () -> Shell.navigate("Rewards"));
    Ui.Surface p = Ui.panel(0, Ui.rowBetween(8, Ui.text("My submissions", Theme.heading(18, 800), Theme::text), rewards), Ui.gap(8));
    if (mine.isEmpty()) p.add(Ui.text("No reports yet.", Theme.font(14, 400), W.SLATE600));
    int i = 0;
    for (Object r : mine) {
      if (i++ > 0) p.add(Ui.divider());
      String status = String.valueOf(Json.get(r, "status"));
      Map<String, Object> v = Json.obj(Json.get(r, "verification"));
      Ui.Box tags = Ui.flow(8, Verify.badge(v), Ui.status("unknown", status.isEmpty() ? "" : Character.toUpperCase(status.charAt(0)) + status.substring(1)));
      Double pts = Json.num(Json.get(r, "pointsAwarded"));
      if (pts != null && pts > 0) tags.add(Ui.status("low", T.f("+{n} points", "n", pts.intValue())));
      Ui.Box row = Ui.col(8, Ui.rowBetween(8, Ui.flex(Ui.raw(Json.get(r, "streetName") + " · " + num(Json.get(r, "reportedWaterDepthCm")) + " cm", Theme.font(14, 400), Theme::text), 1), tags));
      JComponent det = Verify.details(v, open.computeIfAbsent("m" + Json.get(r, "id"), k -> new boolean[1]));
      if (det != null) row.add(det);
      p.add(row.pad(8, 0, 8, 0));
    }
    return p;
  }

  JComponent alertSubscription(boolean admin) {
    Ui.Surface p = Ui.panel(0, Ui.row(8, Ui.icon("Mail", 18, W.BLUE700), Ui.text("Email weather alerts", Theme.heading(18, 800), Theme::text)), Ui.gap(4),
        Ui.text("The server checks rainfall for every area every 10 minutes. Open pages get alerts instantly; email reaches you even when FloodSense is closed.",
            Theme.font(14, 400), W.SLATE600).lh(1.5));
    if (!prefsError.isEmpty()) p.add(Ui.gap(12), Ui.text(prefsError, Theme.font(14, 400), () -> Theme.tw("rose-700")));
    if (prefs != null) {
      boolean email = Boolean.TRUE.equals(prefs.get("email"));
      @SuppressWarnings("unchecked")
      List<Object> sel = (List<Object>) prefs.get("areas");
      if (!emailConfigured)
        p.add(Ui.gap(16), Ui.card(() -> Theme.ld(Theme.tw("amber-50"), Theme.alpha(Theme.tw("amber-500"), 0.12)), null, 8, 12, 0,
            Ui.text("Email delivery is not set up on the server yet, so settings are saved but no emails are sent.", Theme.font(12, 400),
                () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-100")))));
      p.add(Ui.gap(16), new Ui.Check("Email me when rainfall reaches the level below", email, v -> {
        prefs.put("email", v);
        Shell.rebuild();
      }));
      Ui.Box chips = Ui.flow(8);
      for (String[] a : com.floodsense.core.Demo.LIVE_AREAS) {
        boolean on = sel.contains(a[0]);
        Ui.Check c = new Ui.Check(a[1], on, v -> {
          List<Object> next = new ArrayList<>(sel);
          if (v) next.add(a[0]);
          else next.remove(a[0]);
          prefs.put("areas", next);
          Shell.rebuild();
        });
        c.setEnabled(email);
        chips.add(Ui.card(on ? () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15)) : () -> null, on ? () -> Theme.tw("blue-600") : W.BORDER, 8, 0, 0, c).pad(6, 12, 6, 12));
      }
      Ui.Select lvl = new Ui.Select(String.valueOf(prefs.get("minLevel")), v -> prefs.put("minLevel", v)).opt("watch", "Flood watch").opt("warning", "Flood warning")
          .opt("severe", "Severe flood warning");
      lvl.setEnabled(email);
      p.add(Ui.gap(12), Ui.fieldLabel("Areas"), Ui.gap(8), chips, Ui.gap(12), Ui.fieldLabel("Lowest level to email"), Ui.gap(8), Ui.width(lvl, 320), Ui.gap(16),
          Ui.align(Ui.primary("Save alert settings", null, () -> action(() -> Api.call("PUT", "/alerts/prefs", prefs), r -> {
            prefs = new HashMap<>(Json.obj(Json.get(r, "data")));
            Store.notify(T.t("Alert settings saved."));
          })).disabled(busy || (email && sel.isEmpty())), "start"));
    }
    if (admin) {
      Ui.Select tl = new Ui.Select(testLevel, v -> testLevel = v).opt("watch", "Flood watch").opt("warning", "Flood warning").opt("severe", "Severe flood warning");
      Runnable push = () -> action(() -> Api.post("/alerts/simulate", Json.map("areaSlug", Store.liveArea, "level", testLevel, "email", false)),
          r -> Store.notify(T.t("Test alert sent to everyone watching this area.")));
      Runnable pushEmail = () -> action(() -> Api.post("/alerts/simulate", Json.map("areaSlug", Store.liveArea, "level", testLevel, "email", true)),
          r -> Store.notify(T.t("Test alert sent. The email was not delivered; check the email settings on the server.")));
      p.add(Ui.gap(20), Ui.divider(), Ui.gap(16), Ui.row(8, Ui.icon("BellRing", 16, Theme::text), Ui.text("Moderator: send a test alert", Theme.font(14, 700), Theme::text)),
          Ui.gap(4), Ui.text("Labelled as a test. Uses the area selected above.", Theme.font(12, 400), W.SLATE600), Ui.gap(8),
          Ui.flow(8, Ui.width(tl, 200), Ui.secondary("Push to open pages", null, push).disabled(busy), Ui.secondary("Push and email me", null, pushEmail).disabled(busy)));
    }
    return p;
  }

  JComponent review() {
    Ui.Surface p = Ui.panel(0, Ui.text("Review pending reports", Theme.heading(18, 800), Theme::text), Ui.gap(4),
        Ui.text("Sorted by automated check, suspicious first. The check is advice; you make the decision. Confirming awards the contributor points.", Theme.font(12, 400), W.SLATE600).lh(1.5));
    if (pending.isEmpty()) p.add(Ui.gap(12), Ui.text("No reports awaiting review.", Theme.font(14, 400), W.SLATE600));
    for (Object r : pending) {
      String id = String.valueOf(Json.get(r, "id"));
      Map<String, Object> v = Json.obj(Json.get(r, "verification"));
      boolean hasPhoto = Boolean.TRUE.equals(Json.get(r, "hasPhoto"));
      Ui.Box a = Ui.col(8, Ui.rowBetween(8, Ui.flex(Ui.raw(Json.get(r, "streetName") + " · " + num(Json.get(r, "reportedWaterDepthCm")) + " cm", Theme.font(16, 700), Theme::text), 1),
          Verify.badge(v)), Ui.raw(String.valueOf(Json.get(r, "description")), Theme.font(14, 400), Theme::text).lh(1.5),
          Ui.raw(W.relative(ts(Json.get(r, "createdAt"))) + " · " + T.t(hasPhoto ? "photo attached" : "no photo"), Theme.font(12, 400), W.SLATE600));
      if (hasPhoto) {
        JComponent img = photos.containsKey(id) ? ReportsPage.photo(photos.get(id)) : null;
        if (img != null) a.add(Ui.align(img, "start"));
        else {
          Ui.Btn view = Ui.btn("View photo", null, Ui.Kind.LINK, () -> action(() -> Api.get("/reports/" + id + "/photo"), ph -> {
            String mime = String.valueOf(Json.get(ph, "mime")), data = String.valueOf(Json.get(ph, "data"));
            if (mime.matches("image/(jpeg|png|webp)") && data.matches("^[A-Za-z0-9+/]+=*$")) photos.put(id, "data:" + mime + ";base64," + data);
            else error = "Unsupported photo";
          })).disabled(busy);
          a.add(Ui.align(view, "start"));
        }
      }
      boolean[] o = open.computeIfAbsent("p" + id, k -> new boolean[] {true});
      JComponent det = Verify.details(v, o);
      if (det != null) a.add(det);
      a.add(Ui.flow(12, Ui.primary("Confirm", null, () -> moderate(id, "confirmed")).disabled(busy), Ui.secondary("Reject", null, () -> moderate(id, "rejected")).disabled(busy),
          Ui.secondary("Re-run check", null, () -> action(() -> Api.post("/reports/" + id + "/verify", Json.map()), x -> {
            refreshPersonal();
            Store.notify(T.t("Automated check restarted."));
          })).disabled(busy || (v != null && "running".equals(v.get("state"))))));
      p.add(Ui.gap(16), Ui.divider(), Ui.gap(16), a);
    }
    return p;
  }
}
