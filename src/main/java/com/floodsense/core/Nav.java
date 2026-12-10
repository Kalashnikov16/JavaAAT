package com.floodsense.core;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Flood-aware routing: OSRM routes, Nominatim search and water assessment (port of lib/navigator.ts + lib/roads.ts). */
public final class Nav {
  private Nav() {}

  public static final String OSRM = "https://router.project-osrm.org";

  public record LatLng(double lat, double lng) {}

  public record Step(String instruction, String name, int distanceM, LatLng location) {}

  public record Route(String id, List<double[]> coords, double km, double minutes, List<Step> steps, LatLng via) {}

  public record Hazard(double lat, double lng, String kind, String name) {}

  public record ReportPoint(double lat, double lng, int depthCm, String streetName, boolean simulated) {}

  public record Rain(double rateMmHr, double past3hMm) {}

  public static final class Hotspot {
    public double lat, lng;
    public int depthCm;
    public String source, label;
    public double rainMmHr;

    Hotspot(double lat, double lng, int depthCm, String source, String label, double rainMmHr) {
      this.lat = lat;
      this.lng = lng;
      this.depthCm = depthCm;
      this.source = source;
      this.label = label;
      this.rainMmHr = rainMmHr;
    }
  }

  public record Assessment(String routeId, int maxDepthCm, List<Hotspot> hotspots, double wetKm, double cost,
      boolean impassable, double unknownKm, boolean fullyCovered) {}

  public record Place(String name, double lat, double lng, String detail) {}

  public static final int WET_CM = 10, DEEP_CM = 30;
  static final double GENERIC_ROAD = 0.12;

  static double suscept(String kind) {
    return switch (kind) {
      case "flood-prone" -> 1;
      case "low-lying" -> 0.8;
      default -> 0.6;
    };
  }

  static double m(double lat1, double lng1, double lat2, double lng2) {
    return Demo.distanceKm(lat1, lng1, lat2, lng2) * 1000;
  }

  public static List<LatLng> sample(List<double[]> coords, double spacingM) {
    List<LatLng> out = new ArrayList<>();
    if (coords.isEmpty()) return out;
    out.add(new LatLng(coords.get(0)[0], coords.get(0)[1]));
    double carry = 0;
    for (int i = 1; i < coords.size(); i++) {
      double[] a = coords.get(i - 1), b = coords.get(i);
      double seg = m(a[0], a[1], b[0], b[1]);
      double d = spacingM - carry;
      while (d <= seg) {
        double t = d / seg;
        out.add(new LatLng(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t));
        d += spacingM;
      }
      carry = seg - (d - spacingM);
    }
    double[] last = coords.get(coords.size() - 1);
    out.add(new LatLng(last[0], last[1]));
    return out;
  }

  public record Near(double meters, int index) {}

  public static Near distanceToRoute(LatLng p, List<double[]> coords) {
    double best = Double.POSITIVE_INFINITY;
    int index = 0;
    double kx = 111320 * Math.cos(Math.toRadians(p.lat())), ky = 110540;
    for (int i = 1; i < coords.size(); i++) {
      double ax = (coords.get(i - 1)[1] - p.lng()) * kx, ay = (coords.get(i - 1)[0] - p.lat()) * ky;
      double bx = (coords.get(i)[1] - p.lng()) * kx, by = (coords.get(i)[0] - p.lat()) * ky;
      double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
      double t = len > 0 ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len)) : 0;
      double d = Math.hypot(ax + t * dx, ay + t * dy);
      if (d < best) {
        best = d;
        index = t > 0.5 ? i : i - 1;
      }
    }
    return new Near(best, index);
  }

  public static List<double[]> remaining(List<double[]> coords, LatLng p) {
    int index = distanceToRoute(p, coords).index();
    List<double[]> out = new ArrayList<>();
    out.add(new double[] {p.lat(), p.lng()});
    out.addAll(coords.subList(Math.min(coords.size(), index + 1), coords.size()));
    return out;
  }

  public static double lengthKm(List<double[]> coords) {
    double mm = 0;
    for (int i = 1; i < coords.size(); i++)
      mm += m(coords.get(i - 1)[0], coords.get(i - 1)[1], coords.get(i)[0], coords.get(i)[1]);
    return mm / 1000;
  }

  public static final double CELL = 0.03;

  public static String cellKey(LatLng p) {
    return String.format(Locale.ROOT, "%.3f,%.3f", Math.round(p.lat() / CELL) * CELL, Math.round(p.lng() / CELL) * CELL);
  }

  public static LatLng cellCentre(String key) {
    String[] s = key.split(",");
    return new LatLng(Double.parseDouble(s[0]), Double.parseDouble(s[1]));
  }

  public static int estimateDepthCm(Rain rain, double susceptibility) {
    if (rain == null) return 0;
    return (int) Math.min(60, Math.round(susceptibility * (rain.past3hMm() * 0.6 + rain.rateMmHr() * 0.8)));
  }

  public static Assessment assess(Route route, Function<LatLng, Rain> rainAt, List<Hazard> hazards, List<ReportPoint> reports) {
    List<LatLng> samples = sample(route.coords(), 250);
    List<Hotspot> hotspots = new ArrayList<>();
    int wet = 0, unknown = 0;
    for (LatLng p : samples) {
      Rain rain = rainAt.apply(p);
      ReportPoint report = null;
      for (ReportPoint r : reports)
        if (m(p.lat(), p.lng(), r.lat(), r.lng()) <= 150) {
          report = r;
          break;
        }
      if (report == null && rain == null) {
        unknown++;
        continue;
      }
      Hotspot spot = null;
      double rr = rain == null ? 0 : rain.rateMmHr();
      if (report != null) {
        spot = new Hotspot(report.lat(), report.lng(), report.depthCm(), report.simulated() ? "simulated" : "report", report.streetName(), rr);
      } else {
        Hazard best = null;
        for (Hazard h : hazards)
          if (m(p.lat(), p.lng(), h.lat(), h.lng()) <= 120 && (best == null || suscept(h.kind()) > suscept(best.kind()))) best = h;
        int depth = estimateDepthCm(rain, best != null ? suscept(best.kind()) : GENERIC_ROAD);
        if (depth > 0)
          spot = new Hotspot(best != null ? best.lat() : p.lat(), best != null ? best.lng() : p.lng(), depth, "estimate",
              best != null ? best.name() : "", rr);
      }
      if (spot == null) continue;
      if (spot.depthCm >= WET_CM) wet++;
      Hotspot same = null;
      for (Hotspot h : hotspots)
        if (m(h.lat, h.lng, spot.lat, spot.lng) < 200) {
          same = h;
          break;
        }
      if (same != null) {
        if (spot.depthCm > same.depthCm) {
          same.lat = spot.lat;
          same.lng = spot.lng;
          same.depthCm = spot.depthCm;
          same.source = spot.source;
          same.label = spot.label;
          same.rainMmHr = spot.rainMmHr;
        }
      } else if (spot.depthCm >= WET_CM || (!spot.label.isEmpty() && spot.depthCm >= 5)) hotspots.add(spot);
    }
    hotspots.sort((a, b) -> b.depthCm - a.depthCm);
    int max = hotspots.isEmpty() ? 0 : hotspots.get(0).depthCm;
    double penalty = 0;
    for (Hotspot h : hotspots) penalty += h.depthCm >= DEEP_CM ? 60 : h.depthCm >= 15 ? 15 : h.depthCm >= WET_CM ? 5 : 1;
    return new Assessment(route.id(), max, new ArrayList<>(hotspots.subList(0, Math.min(12, hotspots.size()))),
        Math.round(wet * 0.25 * 10) / 10.0, Math.round((route.minutes() + penalty) * 10) / 10.0, max >= DEEP_CM,
        Math.round(unknown * 0.25 * 10) / 10.0, unknown == 0);
  }

  public static int best(List<Assessment> list) {
    int b = 0;
    for (int i = 0; i < list.size(); i++) {
      Assessment a = list.get(i), x = list.get(b);
      boolean better = a.fullyCovered() != x.fullyCovered() ? a.fullyCovered() : a.cost() < x.cost();
      if (better) b = i;
    }
    return b;
  }

  public static boolean shouldReroute(Assessment cur, Assessment alt) {
    if (alt.routeId().equals(cur.routeId()) || !alt.fullyCovered()) return false;
    double saves = cur.cost() - alt.cost();
    return (cur.impassable() && !alt.impassable())
        || (cur.maxDepthCm() >= 15 && alt.maxDepthCm() < cur.maxDepthCm() - 5 && saves >= 3)
        || saves >= 10;
  }

  public static List<LatLng> detourPoints(LatLng spot, List<double[]> coords, double offsetKm) {
    int index = distanceToRoute(spot, coords).index();
    double[] a = coords.get(Math.max(0, index - 3)), b = coords.get(Math.min(coords.size() - 1, index + 3));
    double kx = Math.cos(Math.toRadians(spot.lat()));
    double dx = (b[1] - a[1]) * kx, dy = b[0] - a[0];
    double len = Math.hypot(dx, dy);
    if (len == 0) len = 1;
    dx /= len;
    dy /= len;
    double deg = offsetKm / 111;
    return List.of(new LatLng(spot.lat() + dx * deg, spot.lng() - dy * deg / kx),
        new LatLng(spot.lat() - dx * deg, spot.lng() + dy * deg / kx));
  }

  public static List<Route> dedupe(List<Route> routes) {
    List<Route> out = new ArrayList<>();
    for (Route r : routes) {
      boolean dup = false;
      for (Route o : out)
        if (Math.abs(o.km() - r.km()) / Math.max(o.km(), 0.1) < 0.02 && Math.abs(o.minutes() - r.minutes()) < 1) dup = true;
      if (!dup) out.add(r);
    }
    return out;
  }

  static String instruction(String type, String modifier) {
    if ("depart".equals(type)) return "Start";
    if ("arrive".equals(type)) return "Arrive at destination";
    if ("roundabout".equals(type) || "rotary".equals(type)) return "Take the roundabout";
    if ("merge".equals(type)) return "Merge";
    if ("fork".equals(type)) return modifier != null && modifier.contains("left") ? "Keep left" : "Keep right";
    String mod = modifier == null ? "straight" : modifier;
    return switch (mod) {
      case "left" -> "Turn left";
      case "right" -> "Turn right";
      case "slight left" -> "Keep left";
      case "slight right" -> "Keep right";
      case "sharp left" -> "Turn sharp left";
      case "sharp right" -> "Turn sharp right";
      case "straight" -> "Continue straight";
      case "uturn" -> "Make a U-turn";
      default -> "Continue";
    };
  }

  public static List<Route> parseOsrm(Object body, String prefix, LatLng via) {
    List<Route> out = new ArrayList<>();
    if (!"Ok".equals(Json.get(body, "code"))) return out;
    List<Object> routes = Json.arr(Json.get(body, "routes"));
    if (routes == null) return out;
    for (int i = 0; i < routes.size(); i++) {
      Object r = routes.get(i);
      List<Object> raw = Json.arr(Json.get(r, "geometry", "coordinates"));
      Double dist = Json.num(Json.get(r, "distance")), dur = Json.num(Json.get(r, "duration"));
      if (raw == null || raw.size() < 2 || dist == null || dur == null) continue;
      List<double[]> coords = new ArrayList<>();
      for (Object c : raw) coords.add(new double[] {Json.num(Json.get(c, 1)), Json.num(Json.get(c, 0))});
      List<Step> steps = new ArrayList<>();
      List<Object> legs = Json.arr(Json.get(r, "legs"));
      if (legs != null)
        for (int li = 0; li < legs.size(); li++) {
          List<Object> ss = Json.arr(Json.get(legs.get(li), "steps"));
          if (ss == null) continue;
          for (Object s : ss) {
            Double lng = Json.num(Json.get(s, "maneuver", "location", 0)), lat = Json.num(Json.get(s, "maneuver", "location", 1));
            if (lat == null || lng == null) continue;
            String type = String.valueOf(Json.get(s, "maneuver", "type"));
            if ("arrive".equals(type) && li != legs.size() - 1) continue;
            String name = Json.str(Json.get(s, "name"));
            Double sd = Json.num(Json.get(s, "distance"));
            steps.add(new Step(instruction(type, Json.str(Json.get(s, "maneuver", "modifier"))),
                name == null ? "" : name.substring(0, Math.min(80, name.length())), sd == null ? 0 : (int) Math.round(sd), new LatLng(lat, lng)));
          }
        }
      out.add(new Route(prefix + i, coords, dist / 1000, dur / 60, steps, via));
    }
    return out;
  }

  private static final Map<String, List<Route>> CACHE = new ConcurrentHashMap<>();

  public static List<Route> fetchRoutes(List<LatLng> points, boolean alternatives, String prefix) throws Exception {
    StringBuilder path = new StringBuilder();
    for (LatLng p : points) {
      if (path.length() > 0) path.append(';');
      path.append(String.format(Locale.ROOT, "%.5f,%.5f", p.lng(), p.lat()));
    }
    String url = OSRM + "/route/v1/driving/" + path + "?overview=full&geometries=geojson&steps=true"
        + (alternatives && points.size() == 2 ? "&alternatives=3" : "");
    List<Route> cached = CACHE.get(url);
    if (cached == null) {
      cached = parseOsrm(Json.parse(Net.get(url, 10000)), "", points.size() == 3 ? points.get(1) : null);
      if (!cached.isEmpty()) CACHE.put(url, cached);
    }
    List<Route> out = new ArrayList<>();
    for (Route r : cached) out.add(new Route(prefix + r.id(), r.coords(), r.km(), r.minutes(), r.steps(), r.via()));
    return out;
  }

  public static List<Place> searchPlaces(String q) throws Exception {
    String url = "https://nominatim.openstreetmap.org/search?q=" + URLEncoder.encode(q, StandardCharsets.UTF_8)
        + "&format=jsonv2&limit=6&viewbox=77.35,13.20,77.90,12.75&bounded=1&countrycodes=in";
    List<Object> body = Json.arr(Json.parse(Net.get(url, 8000)));
    List<Place> out = new ArrayList<>();
    if (body == null) return out;
    for (Object v : body) {
      try {
        double lat = Double.parseDouble(String.valueOf(Json.get(v, "lat"))), lng = Double.parseDouble(String.valueOf(Json.get(v, "lon")));
        String display = Json.str(Json.get(v, "display_name"));
        if (display == null) display = "";
        String name = Json.str(Json.get(v, "name"));
        if (name == null || name.isEmpty()) name = display.split(",")[0];
        String[] parts = display.split(",");
        StringBuilder detail = new StringBuilder();
        for (int i = 1; i < Math.min(3, parts.length); i++) detail.append(i > 1 ? "," : "").append(parts[i]);
        if (!name.isEmpty()) out.add(new Place(name, lat, lng, detail.toString().trim()));
      } catch (NumberFormatException ignored) {
        // skip
      }
    }
    return out;
  }

  /** A single road route between the stops (Route intelligence), or null when OSRM is unavailable. */
  public static Route roadRoute(List<LatLng> stops) {
    if (stops.size() < 2) return null;
    try {
      StringBuilder path = new StringBuilder();
      for (LatLng p : stops) {
        if (path.length() > 0) path.append(';');
        path.append(String.format(Locale.ROOT, "%.5f,%.5f", p.lng(), p.lat()));
      }
      String url = OSRM + "/route/v1/driving/" + path + "?overview=full&geometries=geojson";
      List<Route> cached = CACHE.get(url);
      if (cached == null) {
        cached = parseOsrm(Json.parse(Net.get(url, 8000)), "road", null);
        if (!cached.isEmpty()) CACHE.put(url, cached);
      }
      return cached.isEmpty() ? null : cached.get(0);
    } catch (Exception e) {
      return null;
    }
  }

  public static String depthColour(int cm) {
    return cm >= DEEP_CM ? "#b91c1c" : cm >= 15 ? "#ea580c" : cm >= WET_CM ? "#f59e0b" : "#0ea5e9";
  }
}
