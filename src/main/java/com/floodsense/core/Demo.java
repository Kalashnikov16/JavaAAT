package com.floodsense.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/** The six-location illustrative risk model (port of lib/demo.ts and lib/areas.ts). */
public final class Demo {
  private Demo() {}

  public record Zone(String id, String name, double lat, double lng, double history, double vulnerability, String ground) {}

  public record Area(String id, String name, boolean simulation, boolean live) {}

  public record Factor(String label, double value) {}

  public record Breakdown(List<Factor> factors, double raw, int total) {}

  public record Scenario(double rainfall, int minute, boolean live) {}

  public record LiveRain(double rateMmHr, double accumulatedMm) {}

  public static final List<Zone> ZONES = List.of(
      new Zone("hebbal", "Hebbal Flyover", 13.0358, 77.597, 0.8, 0.8, "Low"),
      new Zone("krp", "KR Puram", 13.0077, 77.6957, 0.7, 0.6, "Medium"),
      new Zone("whitefield", "Whitefield", 12.9698, 77.75, 0.6, 0.6, "Medium"),
      new Zone("marathahalli", "Marathahalli", 12.9592, 77.6974, 0.7, 0.7, "Low"),
      new Zone("bellandur", "Bellandur", 12.9304, 77.6784, 1, 1, "Very low"),
      new Zone("varthur", "Varthur", 12.9387, 77.7417, 0.9, 0.9, "Very low"));

  public static final String[][] ROADS = {
    {"Outer Ring Road (North)", "hebbal", "krp"},
    {"Outer Ring Road (East)", "krp", "marathahalli"},
    {"Outer Ring Road (South)", "marathahalli", "bellandur"},
    {"Whitefield Main Road", "krp", "whitefield"},
    {"Varthur Road", "marathahalli", "varthur"},
    {"Bellandur–Varthur Link", "bellandur", "varthur"},
    {"Hennur–Whitefield Corridor", "hebbal", "whitefield"},
    {"Whitefield–Varthur Road", "whitefield", "varthur"},
    {"Kasavanahalli Bypass", "krp", "bellandur"},
  };

  public static final String[][] LIVE_AREAS = {
    {"bellandur", "Bellandur"}, {"hsr-layout", "HSR Layout"}, {"whitefield", "Whitefield"},
    {"koramangala", "Koramangala"}, {"silk-board", "Silk Board & BTM"},
  };

  public static final List<Area> AREAS;

  static {
    Set<String> live = new HashSet<>();
    for (String[] a : LIVE_AREAS) live.add(a[0]);
    List<Area> list = new ArrayList<>();
    for (Zone z : ZONES) list.add(new Area(z.id(), z.name(), true, live.contains(z.id())));
    for (String[] a : LIVE_AREAS)
      if (ZONES.stream().noneMatch(z -> z.id().equals(a[0]))) list.add(new Area(a[0], a[1], false, true));
    list.sort((a, b) -> a.name().compareTo(b.name()));
    AREAS = Collections.unmodifiableList(list);
  }

  public static final double[] SCENARIO_VALUES = {0, 10, 30, 55, 90};
  public static final String[] SCENARIO_LABELS = {"Dry conditions", "Light rain", "Moderate rainfall", "Heavy rainfall", "Cloudburst"};

  /** Sample observations shown on first start (minutes ago). */
  public static final Object[][] INITIAL_REPORTS = {
    {"r1", "bellandur", 25, true, "Waterlogging reported along the service road; drain appears clogged.", 12},
    {"r2", "hebbal", 10, false, "Water pooling beneath the flyover.", 27},
    {"r3", "varthur", 50, false, "Standing water reported near the lake-side access road.", 48},
  };

  public static Zone zone(String id) {
    for (Zone z : ZONES) if (z.id().equals(id)) return z;
    return ZONES.get(0);
  }

  public static Area area(String id) {
    for (Area a : AREAS) if (a.id().equals(id)) return a;
    return null;
  }

  public static double rainfallAt(Scenario s, int minute) {
    if (s.live()) return s.rainfall();
    return s.rainfall() * Math.exp(-Math.pow((minute - 20) / 22.0, 2));
  }

  public static double rainfallAt(Scenario s) {
    return rainfallAt(s, s.minute());
  }

  public static double accumulation(Scenario s) {
    double a = 0;
    for (int t = -30; t <= s.minute(); t += 5) a += rainfallAt(s, t) * 5 / 60;
    return a;
  }

  /** Minimal view of a report for scoring. */
  public interface Scored {
    String zone();

    int cm();

    boolean blocked();
  }

  public static Breakdown riskBreakdown(Zone z, Scenario s, List<? extends Scored> reps, LiveRain live) {
    List<Scored> rr = new ArrayList<>();
    for (Scored r : reps) if (r.zone().equals(z.id())) rr.add(r);
    boolean blocked = rr.stream().anyMatch(Scored::blocked);
    double rate = live != null ? live.rateMmHr() : rainfallAt(s);
    double accumulated = live != null ? live.accumulatedMm() : accumulation(s);
    double history = z.history() * 16;
    double rain = z.vulnerability() * rate * 0.7;
    double water = z.vulnerability() * accumulated * 2.2;
    double drainage = blocked ? (rain + water) * 0.35 + 6 : 0;
    double obs = 0;
    for (Scored r : rr) obs += r.cm() >= 40 ? 10 : r.cm() >= 20 ? 6 : 3;
    obs = Math.min(20, obs);
    List<Factor> f = List.of(
        new Factor("Sample flood history", history),
        new Factor(live != null ? "Live rainfall exposure" : "Rainfall exposure", rain),
        new Factor(live != null ? "Rain in past 3 hours" : "Accumulated rainfall", water),
        new Factor("Reported drainage blockage", drainage),
        new Factor("Community observations", obs));
    double raw = 0;
    for (Factor x : f) raw += x.value();
    return new Breakdown(f, raw, (int) Math.max(0, Math.min(100, Math.round(raw))));
  }

  public static String severity(int n) {
    return n >= 65 ? "high" : n >= 35 ? "watch" : "low";
  }

  public static String severityLabel(int n) {
    return n >= 65 ? "High risk" : n >= 35 ? "Under watch" : "Low risk";
  }

  private static double dist(Zone a, Zone b) {
    return Math.hypot((a.lat() - b.lat()) * 111, (a.lng() - b.lng()) * 108);
  }

  /** Dijkstra over the demo road graph; flood-aware mode penalises risky zones. */
  public static List<String> findRoute(String from, String to, boolean aware, ToIntFunction<String> risk) {
    Map<String, Double> d = new HashMap<>();
    Map<String, String> prev = new HashMap<>();
    Set<String> visited = new HashSet<>();
    for (Zone z : ZONES) d.put(z.id(), Double.POSITIVE_INFINITY);
    d.put(from, 0.0);
    for (int i = 0; i < ZONES.size(); i++) {
      String u = null;
      for (Zone z : ZONES)
        if (!visited.contains(z.id()) && (u == null || d.get(z.id()) < d.get(u))) u = z.id();
      if (u == null || !Double.isFinite(d.get(u))) break;
      visited.add(u);
      for (String[] r : ROADS) {
        String v = r[1].equals(u) ? r[2] : r[2].equals(u) ? r[1] : null;
        if (v == null) continue;
        double dist = dist(zone(u), zone(v));
        int rk = Math.max(risk.applyAsInt(u), risk.applyAsInt(v));
        double cost = dist + (aware ? (rk >= 65 ? 500 : rk >= 35 ? dist * 0.7 : 0) : 0);
        if (d.get(u) + cost < d.get(v)) {
          d.put(v, d.get(u) + cost);
          prev.put(v, u);
        }
      }
    }
    List<String> path = new ArrayList<>();
    path.add(to);
    while (!path.get(0).equals(from) && prev.containsKey(path.get(0))) path.add(0, prev.get(path.get(0)));
    return path.get(0).equals(from) ? path : List.of();
  }

  public static int routeEstimate(List<String> path, ToIntFunction<String> risk) {
    double n = 0;
    for (int i = 1; i < path.size(); i++) {
      Zone a = zone(path.get(i - 1)), b = zone(path.get(i));
      int r = Math.max(risk.applyAsInt(a.id()), risk.applyAsInt(b.id()));
      n += dist(a, b) * 2.5 + (r >= 65 ? 25 : r >= 35 ? 6 : 0);
    }
    return (int) Math.round(n);
  }

  /** Great-circle distance in km. */
  public static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
    double dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
    double h = Math.pow(Math.sin(dLat / 2), 2)
        + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLng / 2), 2);
    return 6371 * 2 * Math.asin(Math.sqrt(h));
  }
}
