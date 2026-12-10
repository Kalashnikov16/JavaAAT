package com.floodsense.server;

import com.floodsense.core.Checks;
import com.floodsense.core.Demo;
import com.floodsense.core.Json;
import com.floodsense.core.Net;
import com.floodsense.core.Weather;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * FloodSense REST backend in Java (replaces the Express + MongoDB + Socket.IO server).
 * Listens on 127.0.0.1 only. Endpoints keep the same paths and JSON shapes as the Node API.
 */
public final class ApiServer {
  public static final int DEFAULT_PORT = 5057;

  private final Database db;
  private final boolean synthetic;
  private HttpServer http;
  private final List<Route> routes = new ArrayList<>();
  private final List<Map<String, Object>> events = new CopyOnWriteArrayList<>();
  private final Map<String, long[]> rate = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();

  public ApiServer(Database db, boolean synthetic) {
    this.db = db;
    this.synthetic = synthetic;
    Seed.run(db, synthetic);
    register();
  }

  public int start(int port) throws IOException {
    http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 64);
    http.setExecutor(Executors.newFixedThreadPool(8, r -> {
      Thread t = new Thread(r, "floodsense-api");
      t.setDaemon(true);
      return t;
    }));
    http.createContext("/", this::handle);
    http.start();
    return http.getAddress().getPort();
  }

  public void stop() {
    if (http != null) http.stop(0);
  }

  // ---------- routing ----------

  static final class ApiError extends RuntimeException {
    final int status;

    ApiError(int status, String message) {
      super(message);
      this.status = status;
    }
  }

  final class Req {
    final HttpExchange ex;
    final Map<String, Object> body;
    final Matcher path;
    final Map<String, String> query;
    Map<String, Object> user;
    String sessionId;

    Req(HttpExchange ex, Map<String, Object> body, Matcher path, Map<String, String> query) {
      this.ex = ex;
      this.body = body;
      this.path = path;
      this.query = query;
    }

    String param(int i) {
      return URLDecoder.decode(path.group(i), StandardCharsets.UTF_8);
    }

    Map<String, Object> auth() {
      if (user == null) {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        if (h == null || !h.startsWith("Bearer ")) throw new ApiError(401, "Sign in required");
        String digest = sha256(h.substring(7).trim());
        Map<String, Object> s = db.findOne("sessions", d -> digest.equals(d.get("tokenHash")));
        if (s == null || Instant.parse((String) s.get("expiresAt")).isBefore(Instant.now()))
          throw new ApiError(401, "Session expired. Sign in again");
        user = db.byId("users", (String) s.get("user"));
        if (user == null) throw new ApiError(401, "Sign in required");
        sessionId = (String) s.get("_id");
      }
      return user;
    }

    Map<String, Object> admin() {
      auth();
      if (!"admin".equals(user.get("role"))) throw new ApiError(403, "Reviewer access required");
      return user;
    }
  }

  interface Handler {
    Object run(Req r) throws Exception;
  }

  record Route(String method, Pattern pattern, Handler handler, int status) {}

  private void on(String method, String path, Handler h) {
    on(method, path, h, 200);
  }

  private void on(String method, String path, Handler h, int status) {
    routes.add(new Route(method, Pattern.compile("^/api" + path.replace("{}", "([^/]+)") + "$"), h, status));
  }

  private void handle(HttpExchange ex) throws IOException {
    int status = 200;
    Object result;
    try {
      String path = ex.getRequestURI().getPath();
      Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
      Route match = null;
      Matcher m = null;
      boolean pathKnown = false;
      for (Route r : routes) {
        Matcher mm = r.pattern().matcher(path);
        if (mm.matches()) {
          pathKnown = true;
          if (r.method().equals(ex.getRequestMethod())) {
            match = r;
            m = mm;
            break;
          }
        }
      }
      if (match == null) throw new ApiError(pathKnown ? 405 : 404, pathKnown ? "Method not allowed" : "Endpoint not found");
      byte[] raw = ex.getRequestBody().readNBytes(1_400_000);
      Map<String, Object> body = new LinkedHashMap<>();
      if (raw.length > 0) {
        Object parsed = Json.parse(new String(raw, StandardCharsets.UTF_8));
        if (Json.obj(parsed) == null) throw new ApiError(400, "JSON object required");
        body = Json.obj(parsed);
      }
      result = match.handler().run(new Req(ex, body, m, query));
      status = match.status();
    } catch (ApiError e) {
      status = e.status;
      result = Json.map("message", e.getMessage());
    } catch (IllegalArgumentException e) {
      status = 400;
      result = Json.map("message", "Invalid request: " + e.getMessage());
    } catch (Exception e) {
      status = 500;
      result = Json.map("message", "Service unavailable. Please retry later");
      System.err.println("[ApiServer] " + e);
    }
    byte[] out = status == 204 ? new byte[0] : Json.write(result).getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    ex.getResponseHeaders().set("Cache-Control", "no-store");
    ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
    ex.sendResponseHeaders(status, status == 204 ? -1 : out.length);
    if (status != 204)
      try (OutputStream os = ex.getResponseBody()) {
        os.write(out);
      }
    ex.close();
  }

  private static Map<String, String> parseQuery(String raw) {
    Map<String, String> q = new LinkedHashMap<>();
    if (raw == null) return q;
    for (String kv : raw.split("&")) {
      int i = kv.indexOf('=');
      if (i > 0) q.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
    }
    return q;
  }

  private void limit(String key, int max, long windowMs) {
    long now = System.currentTimeMillis();
    long[] w = rate.compute(key, (k, v) -> v == null || now - v[0] > windowMs ? new long[] {now, 0} : v);
    synchronized (w) {
      if (++w[1] > max) throw new ApiError(429, "Too many requests. Please wait and retry");
    }
  }

  // ---------- validation helpers ----------

  private static String text(Object v, String field, int max) {
    if (!(v instanceof String s) || s.trim().isEmpty() || s.trim().length() > max)
      throw new ApiError(400, "Invalid " + field);
    return s.trim();
  }

  private static double number(Object v, String field, double min, double max) {
    Double d = v instanceof String s ? tryParse(s) : Json.num(v);
    if (d == null || d < min || d > max) throw new ApiError(400, "Invalid " + field);
    return d;
  }

  private static Double tryParse(String s) {
    try {
      return Double.parseDouble(s);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static String sha256(String s) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String hashPassword(String password, byte[] salt) {
    try {
      PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120_000, 256);
      byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
      return "pbkdf2$" + HexFormat.of().formatHex(salt) + "$" + HexFormat.of().formatHex(key);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static boolean matches(String password, String stored) {
    String[] p = stored == null ? new String[0] : stored.split("\\$");
    if (p.length != 3) return false;
    String again = hashPassword(password, HexFormat.of().parseHex(p[1]));
    return MessageDigest.isEqual(again.getBytes(StandardCharsets.UTF_8), stored.getBytes(StandardCharsets.UTF_8));
  }

  private static Map<String, Object> publicUser(Map<String, Object> u) {
    return Json.map("id", u.get("_id"), "name", u.get("name"), "role", u.get("role"));
  }

  private Map<String, Object> issue(Map<String, Object> user) {
    byte[] b = new byte[32];
    random.nextBytes(b);
    String token = HexFormat.of().formatHex(b);
    db.insert("sessions", Json.map("user", user.get("_id"), "tokenHash", sha256(token),
        "expiresAt", Instant.now().plusSeconds(8 * 3600).toString()));
    return Json.map("token", token, "user", publicUser(user));
  }

  // ---------- reports ----------

  private boolean active(Map<String, Object> r) {
    return Boolean.TRUE.equals(r.getOrDefault("isActive", true)) && "confirmed".equals(r.get("status"))
        && Instant.parse((String) r.get("expiresAt")).isAfter(Instant.now())
        && (synthetic || "community".equals(r.get("source")));
  }

  private static Map<String, Object> publicReport(Map<String, Object> r, boolean full) {
    Map<String, Object> v = Json.obj(r.get("verification"));
    Object ver = v == null ? null : full ? v : Json.map("state", v.get("state"), "verdict", v.get("verdict"), "score", v.get("score"));
    return Json.map("id", r.get("_id"), "areaSlug", r.get("areaSlug"), "streetId", r.get("streetId"),
        "streetName", r.get("streetName"), "reportType", r.get("reportType"), "reportedWaterDepthCm", r.get("reportedWaterDepthCm"),
        "description", r.get("description"), "status", r.get("status"), "source", r.get("source"), "createdAt", r.get("createdAt"),
        "hasPhoto", Boolean.TRUE.equals(r.get("hasPhoto")), "pointsAwarded", r.getOrDefault("pointsAwarded", 0), "verification", ver);
  }

  private Map<String, Object> areaFor(String slug) {
    Map<String, Object> a = db.findOne("areas", d -> slug.equals(d.get("slug")));
    if (a == null) throw new ApiError(404, "Area not found");
    return a;
  }

  private void emit(Map<String, Object> report) {
    events.add(Json.map("type", "report:updated", "areaSlug", report.get("areaSlug"), "report", publicReport(report, false),
        "timestamp", System.currentTimeMillis()));
    while (events.size() > 200) events.remove(0);
  }

  private static double d(Object o) {
    Double x = Json.num(o);
    return x == null ? 0 : x;
  }

  // ---------- area weather (Open-Meteo, cached 10 min) ----------

  private final Map<String, Object[]> weatherCache = new ConcurrentHashMap<>();

  private Map<String, Object> areaWeather(Map<String, Object> area) {
    String slug = (String) area.get("slug");
    Object[] hit = weatherCache.get(slug);
    if (hit != null && System.currentTimeMillis() - (long) hit[0] < 10 * 60000) return Json.obj(hit[1]);
    double lat = d(Json.get(area, "coordinates", "lat")), lng = d(Json.get(area, "coordinates", "lng"));
    Map<String, Object> w;
    try {
      Weather.LocationWeather lw = Weather.fetch(List.of(new Weather.Point(slug, lat, lng))).get(slug);
      w = Json.map("areaSlug", slug, "areaName", area.get("name"), "source", "Open-Meteo", "tempC", lw.tempC(),
          "feelsLikeC", lw.feelsLikeC(), "humidity", lw.humidity(), "rainfallMmPerHr", lw.rateMmHr(),
          "past3hMm", lw.past3hMm(), "past24hMm", lw.past24hMm(), "condition", lw.condition(), "windKmph", lw.windKmph(),
          "observedAt", Instant.ofEpochMilli(lw.observedAt()).toString());
    } catch (Exception e) {
      w = Json.map("areaSlug", slug, "source", "unavailable", "rainfallMmPerHr", null, "tempC", null,
          "condition", "Weather unavailable", "observedAt", null);
      if (hit != null) return Json.obj(hit[1]);
    }
    weatherCache.put(slug, new Object[] {System.currentTimeMillis(), w});
    return w;
  }

  /** Demonstration heuristic from the Node backend (aiPredictor.js). Not validated. */
  static Map<String, Object> predict(double rainfall, double depth, double drainage, double elevation) {
    double runoff = rainfall * 0.14 * (1 + (100 - drainage) / 65) * elevation;
    Integer eta = depth >= 25 ? Integer.valueOf(0) : runoff > 0.5 ? Integer.valueOf((int) Math.max(3, Math.round((25 - depth) / runoff * 60))) : null;
    String status = depth >= 35 ? "IMPASSABLE" : depth >= 20 ? "FLOODED" : depth >= 8 ? "WATERLOGGED" : "CLEAR";
    String severity = switch (status) {
      case "IMPASSABLE" -> "CRITICAL";
      case "FLOODED" -> "HIGH";
      case "WATERLOGGED" -> "MODERATE";
      default -> "LOW";
    };
    return Json.map("model", "demonstration-heuristic-v1", "validated", false, "runoffRateCmPerHr", Math.round(runoff * 100) / 100.0,
        "estimatedFloodTimeMins", eta, "estimatedPotholeDepthCm", null, "floodStatus", status, "severity", severity,
        "advisoryMessage", "Unverified observation and heuristic estimate; not a prediction or safe-travel recommendation.");
  }

  private void runVerification(String reportId) {
    Thread.ofVirtual().start(() -> {
      Map<String, Object> r = db.byId("reports", reportId);
      if (r == null || !"pending".equals(r.get("status"))) return;
      Map<String, Object> street = db.byId("streets", (String) r.get("streetId"));
      double lat = d(Json.get(street, "coordinates", "lat")), lng = d(Json.get(street, "coordinates", "lng"));
      Double rate = null, p3 = null, p24 = null;
      try {
        Weather.LocationWeather w = Weather.fetch(List.of(new Weather.Point("x", lat, lng))).get("x");
        rate = w.rateMmHr();
        p3 = w.past3hMm();
        p24 = w.past24hMm();
      } catch (Exception ignored) {
        // weather unavailable: the check says so
      }
      String since = Instant.now().minusSeconds(3 * 3600).toString();
      Object uid = r.get("userId");
      List<Map<String, Object>> nearby = new ArrayList<>();
      for (Map<String, Object> n : db.find("reports", x -> !reportId.equals(x.get("_id")) && r.get("streetId").equals(x.get("streetId"))
          && String.valueOf(x.get("createdAt")).compareTo(since) >= 0))
        nearby.add(Json.map("sameUser", uid != null && uid.equals(n.get("userId"))));
      int confirmed = db.count("reports", x -> uid != null && uid.equals(x.get("userId")) && "confirmed".equals(x.get("status")));
      int rejected = db.count("reports", x -> uid != null && uid.equals(x.get("userId")) && "rejected".equals(x.get("status")));
      Map<String, Object> v = Checks.verify((int) d(r.get("reportedWaterDepthCm")), (String) r.get("description"),
          "DRAIN_BLOCKAGE".equals(r.get("reportType")), rate, p3, p24, Boolean.TRUE.equals(r.get("hasPhoto")), "server",
          nearby, confirmed, rejected);
      db.update("reports", x -> reportId.equals(x.get("_id")) && "pending".equals(x.get("status")), Json.map("verification", v));
    });
  }

  private int awardPoints(Map<String, Object> report) {
    if (report.get("userId") == null || !"community".equals(report.get("source"))) return 0;
    if (db.findOne("rewardEvents", e -> "earn".equals(e.get("type")) && report.get("_id").equals(e.get("reportId"))) != null) return 0;
    int points = Rewards.pointsFor(report);
    db.insert("rewardEvents", Json.map("userId", report.get("userId"), "type", "earn", "points", points,
        "reportId", report.get("_id"), "streetName", report.get("streetName")));
    Map<String, Object> u = db.byId("users", (String) report.get("userId"));
    if (u != null)
      db.update("users", x -> u.get("_id").equals(x.get("_id")),
          Json.map("points", (int) d(u.get("points")) + points, "verifiedReports", (int) d(u.get("verifiedReports")) + 1));
    db.update("reports", x -> report.get("_id").equals(x.get("_id")), Json.map("pointsAwarded", points));
    return points;
  }

  // ---------- endpoints ----------

  private void register() {
    on("GET", "/health", r -> Json.map("ready", true, "database", db.file().toString()));

    // Auth
    on("POST", "/auth/register", r -> {
      limit("auth", 40, 900_000);
      String email = text(r.body.get("email"), "email", 254).toLowerCase();
      if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw new ApiError(400, "Invalid email");
      Object pw = r.body.get("password");
      if (!(pw instanceof String p) || p.isEmpty() || p.length() > 128) throw new ApiError(400, "Invalid password");
      if (p.length() < 12) throw new ApiError(400, "Use at least 12 characters for your password");
      String name = text(r.body.get("name"), "name", 80);
      if (db.findOne("users", u -> email.equals(u.get("email"))) != null) throw new ApiError(409, "Record already exists");
      byte[] salt = new byte[16];
      random.nextBytes(salt);
      Map<String, Object> user = db.insert("users", Json.map("name", name, "email", email, "passwordHash", hashPassword(p, salt),
          "role", "resident", "points", 0, "verifiedReports", 0,
          "alertPrefs", Json.map("email", false, "areas", List.of(), "minLevel", "warning")));
      return issue(user);
    }, 201);
    on("POST", "/auth/login", r -> {
      limit("auth", 40, 900_000);
      String email = text(r.body.get("email"), "email", 254).toLowerCase();
      Object pw = r.body.get("password");
      if (!(pw instanceof String p) || p.isEmpty() || p.length() > 128) throw new ApiError(400, "Invalid password");
      Map<String, Object> user = db.findOne("users", u -> email.equals(u.get("email")));
      if (user == null || !matches(p, (String) user.get("passwordHash"))) throw new ApiError(401, "Incorrect email or password");
      return issue(user);
    });
    on("GET", "/auth/me", r -> Json.map("user", publicUser(r.auth())));
    on("POST", "/auth/logout", r -> {
      r.auth();
      db.remove("sessions", s -> r.sessionId.equals(s.get("_id")));
      return null;
    }, 204);

    // Areas and neighbourhood dashboard
    on("GET", "/areas", r -> {
      List<Object> rows = new ArrayList<>();
      List<Map<String, Object>> areas = db.find("areas", a -> true);
      areas.sort((a, b) -> String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name"))));
      for (Map<String, Object> a : areas)
        rows.add(Json.map("id", a.get("_id"), "name", a.get("name"), "slug", a.get("slug"), "coordinates", a.get("coordinates")));
      return Json.map("success", true, "data", rows, "count", rows.size());
    });
    on("GET", "/areas/{}", r -> dashboard(r.param(1).toLowerCase()));
    on("GET", "/areas/{}/streets", r -> dashboard(r.param(1).toLowerCase()));
    on("GET", "/weather/{}", r -> Json.map("success", true, "data", areaWeather(areaFor(r.param(1).toLowerCase()))));

    // Street reports
    on("GET", "/reports/mine", r -> {
      Map<String, Object> u = r.auth();
      List<Map<String, Object>> mine = db.find("reports", x -> u.get("_id").equals(x.get("userId")));
      mine.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> x : mine.subList(0, Math.min(100, mine.size()))) out.add(publicReport(x, true));
      return Json.map("data", out);
    });
    on("GET", "/reports/pending", r -> {
      r.admin();
      List<Map<String, Object>> rows = db.find("reports", x -> "pending".equals(x.get("status"))
          && Instant.parse((String) x.get("expiresAt")).isAfter(Instant.now()));
      rows.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> x : rows) out.add(publicReport(x, true));
      return Json.map("data", out);
    });
    on("GET", "/reports/{}", r -> {
      String slug = r.param(1).toLowerCase();
      areaFor(slug);
      List<Map<String, Object>> rows = db.find("reports", x -> slug.equals(x.get("areaSlug")) && active(x));
      rows.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> x : rows) out.add(publicReport(x, false));
      return Json.map("success", true, "data", out);
    });
    on("POST", "/reports", r -> {
      Map<String, Object> u = r.auth();
      limit("reports:" + u.get("_id"), 10, 3_600_000);
      String slug = text(r.body.get("areaSlug"), "area", 80).toLowerCase();
      areaFor(slug);
      String streetId = text(r.body.get("streetId"), "record ID", 64);
      Map<String, Object> street = db.findOne("streets", s -> streetId.equals(s.get("_id")) && slug.equals(s.get("areaSlug")));
      if (street == null) throw new ApiError(400, "Street does not belong to the selected area");
      String type = text(r.body.get("reportType"), "type", 40);
      if (!List.of("FLOODING", "POTHOLE", "DRAIN_BLOCKAGE", "TRAFFIC_STUCK").contains(type)) throw new ApiError(400, "Invalid report type");
      double depth = number(r.body.get("reportedWaterDepthCm"), "water depth", 0, 200);
      String description = text(r.body.get("description"), "observation", 500);
      Map<String, Object> photo = parsePhoto(r.body.get("photo"));
      Map<String, Object> report = db.insert("reports", Json.map("status", "pending", "userId", u.get("_id"), "source", "community",
          "expiresAt", Instant.now().plusSeconds(24 * 3600).toString(), "areaSlug", slug, "streetId", streetId,
          "streetName", street.get("name"), "landmark", street.get("landmarkPlace"), "reportType", type,
          "reportedWaterDepthCm", depth, "description", description, "reportedBy", "Community contributor",
          "hasPhoto", photo != null, "photo", photo, "isActive", true, "verification", Json.map("state", "running")));
      runVerification((String) report.get("_id"));
      return Json.map("success", true, "data", publicReport(report, true), "message",
          "Saved for moderation. An automated check runs now; street conditions change only after a moderator confirms.");
    }, 201);
    on("PATCH", "/reports/{}/status", r -> {
      r.admin();
      String id = r.param(1);
      Object status = r.body.get("status");
      if (!"confirmed".equals(status) && !"rejected".equals(status)) throw new ApiError(400, "Invalid moderation status");
      Map<String, Object> report = db.update("reports", x -> id.equals(x.get("_id")) && "pending".equals(x.get("status"))
          && Instant.parse((String) x.get("expiresAt")).isAfter(Instant.now()), Json.map("status", status, "photo", Database.REMOVE));
      if (report == null) throw new ApiError(409, "Report is unavailable, expired, or already moderated");
      int points = 0;
      if ("confirmed".equals(status)) {
        emit(report);
        points = awardPoints(report);
      }
      report.put("pointsAwarded", points);
      return Json.map("data", publicReport(report, true), "pointsAwarded", points);
    });
    on("POST", "/reports/{}/verify", r -> {
      r.admin();
      String id = r.param(1);
      Map<String, Object> rep = db.update("reports", x -> id.equals(x.get("_id")) && "pending".equals(x.get("status")),
          Json.map("verification", Json.map("state", "running")));
      if (rep == null) throw new ApiError(409, "Only pending reports can be re-checked");
      runVerification(id);
      return Json.map("data", publicReport(rep, true));
    }, 202);
    on("GET", "/reports/{}/photo", r -> {
      r.admin();
      Map<String, Object> rep = db.byId("reports", r.param(1));
      Map<String, Object> photo = rep == null ? null : Json.obj(rep.get("photo"));
      if (photo == null) throw new ApiError(404, "No photo stored for this report");
      return photo;
    });
    on("GET", "/hazards", r -> {
      Map<String, Map<String, Object>> latest = new LinkedHashMap<>();
      List<Map<String, Object>> rows = db.find("reports", this::active);
      rows.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
      for (Map<String, Object> x : rows) latest.putIfAbsent(String.valueOf(x.get("streetId")), x);
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> x : latest.values()) {
        Map<String, Object> s = db.byId("streets", String.valueOf(x.get("streetId")));
        if (s == null) continue;
        out.add(Json.map("id", x.get("_id"), "areaSlug", x.get("areaSlug"), "streetName", x.get("streetName"),
            "lat", Json.get(s, "coordinates", "lat"), "lng", Json.get(s, "coordinates", "lng"),
            "depthCm", x.get("reportedWaterDepthCm"), "reportType", x.get("reportType"), "observedAt", x.get("createdAt")));
      }
      return Json.map("data", out);
    });

    // Heuristic + automated checks
    on("POST", "/ai/predict", r -> Json.map("success", true, "data", predict(
        number(r.body.getOrDefault("rainfallMmPerHr", 0), "rainfall", 0, 300),
        number(r.body.getOrDefault("currentWaterDepthCm", 0), "water depth", 0, 200),
        number(r.body.getOrDefault("drainageHealthScore", 50), "drainage score", 1, 100),
        number(r.body.getOrDefault("elevationFactor", 1), "elevation factor", 0.5, 2))));
    on("POST", "/ai/verify", r -> {
      limit("ai-verify", 60, 3_600_000);
      double lat = number(r.body.get("lat"), "latitude", -90, 90), lng = number(r.body.get("lng"), "longitude", -180, 180);
      Double rate = null, p3 = null, p24 = null;
      try {
        Weather.LocationWeather w = Weather.fetch(List.of(new Weather.Point("x", lat, lng))).get("x");
        rate = w.rateMmHr();
        p3 = w.past3hMm();
        p24 = w.past24hMm();
      } catch (Exception ignored) {
        // unavailable
      }
      return Json.map("data", Checks.verify((int) number(r.body.getOrDefault("depthCm", 0), "water depth", 0, 200),
          r.body.get("description") instanceof String s ? s : "", Boolean.TRUE.equals(r.body.get("blocked")), rate, p3, p24,
          r.body.get("photo") != null, "server", null, 0, 0));
    });
    on("GET", "/ai/status", r -> Json.map("configured", false, "model", null));

    // Community reports (the web app kept these in browser-tab storage; here they live in the database)
    on("GET", "/community-reports", r -> {
      List<Map<String, Object>> rows = db.find("communityReports", x -> true);
      rows.sort((a, b) -> Double.compare(d(b.get("timestamp")), d(a.get("timestamp"))));
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> x : rows) out.add(communityView(x));
      return Json.map("data", out);
    });
    on("POST", "/community-reports", r -> {
      limit("community", 60, 3_600_000);
      String zone = text(r.body.get("zone"), "location", 40);
      if (Demo.ZONES.stream().noneMatch(z -> z.id().equals(zone))) throw new ApiError(400, "Select a valid location.");
      double cm = number(r.body.get("cm"), "water depth", 0, 200);
      String note = r.body.get("note") instanceof String s ? s.trim() : "";
      if (note.length() > 400) throw new ApiError(400, "Check the observation fields (maximum 400 characters).");
      if (note.isEmpty()) note = "Waterlogging observed near this location.";
      Object photo = r.body.get("photo");
      if (photo != null && !(photo instanceof String p && p.length() <= 200_000 && p.matches("^data:image/jpeg;base64,[A-Za-z0-9+/=]+$")))
        photo = null;
      Map<String, Object> saved = db.insert("communityReports", Json.map("zone", zone, "cm", cm,
          "blocked", Boolean.TRUE.equals(r.body.get("blocked")), "note", note, "photo", photo,
          "timestamp", System.currentTimeMillis(), "source", "community", "verification", r.body.get("verification")));
      return Json.map("data", communityView(saved));
    }, 201);
    on("POST", "/community-reports/reset", r -> {
      db.remove("communityReports", x -> true);
      Seed.sampleCommunityReports(db);
      return Json.map("ok", true);
    });

    // Rewards
    on("GET", "/rewards", r -> {
      Map<String, Object> u = r.auth();
      Map<String, Object> s = Rewards.summary((int) d(u.get("verifiedReports")), (int) d(u.get("points")));
      List<Map<String, Object>> hist = db.find("rewardEvents", e -> u.get("_id").equals(e.get("userId")));
      hist.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> e : hist.subList(0, Math.min(50, hist.size())))
        out.add(Json.map("id", e.get("_id"), "type", e.get("type"), "points", e.get("points"), "streetName", e.get("streetName"),
            "partner", e.get("partner"), "valueInr", e.get("valueInr"), "code", e.get("code"), "createdAt", e.get("createdAt")));
      s.put("history", out);
      return s;
    });
    on("POST", "/rewards/redeem", r -> {
      Map<String, Object> u = r.auth();
      limit("redeem:" + u.get("_id"), 10, 900_000);
      Map<String, Object> q = Rewards.quote((int) d(u.get("verifiedReports")), (int) d(u.get("points")),
          String.valueOf(r.body.get("partner")), (int) number(r.body.get("units"), "units", 1, 10));
      int cost = (int) d(q.get("points"));
      Map<String, Object> updated = db.update("users", x -> u.get("_id").equals(x.get("_id")) && d(x.get("points")) >= cost,
          Json.map("points", (int) d(u.get("points")) - cost));
      if (updated == null) throw new ApiError(409, "Not enough points");
      String code = Rewards.simulatedCode(random);
      db.insert("rewardEvents", Json.map("userId", u.get("_id"), "type", "redeem", "points", -cost, "partner", q.get("partner"),
          "valueInr", q.get("valueInr"), "code", code));
      return Json.map("redemption", Json.map("name", q.get("name"), "valueInr", q.get("valueInr"), "points", cost, "code", code),
          "points", updated.get("points"));
    });

    // Alerts: preferences and the event stream (replaces Socket.IO with polling)
    on("GET", "/alerts/events", r -> {
      long since = (long) number(r.query.getOrDefault("since", "0"), "since", 0, Double.MAX_VALUE);
      List<Object> out = new ArrayList<>();
      for (Map<String, Object> e : events) if (d(e.get("timestamp")) > since) out.add(e);
      return Json.map("data", out, "now", System.currentTimeMillis());
    });
    on("GET", "/alerts/prefs", r -> Json.map("data", r.auth().getOrDefault("alertPrefs", Json.map()), "emailConfigured", false));
    on("PUT", "/alerts/prefs", r -> {
      Map<String, Object> u = r.auth();
      String min = String.valueOf(r.body.getOrDefault("minLevel", "warning"));
      if (!List.of("watch", "warning", "severe").contains(min)) throw new ApiError(400, "Invalid alert level");
      List<Object> areas = new ArrayList<>();
      List<Object> raw = Json.arr(r.body.get("areas"));
      if (raw != null) for (Object a : raw) if (a instanceof String s && db.findOne("areas", x -> s.equals(x.get("slug"))) != null) areas.add(s);
      Map<String, Object> prefs = Json.map("email", Boolean.TRUE.equals(r.body.get("email")), "areas", areas, "minLevel", min);
      db.update("users", x -> u.get("_id").equals(x.get("_id")), Json.map("alertPrefs", prefs));
      return Json.map("data", prefs);
    });
    on("POST", "/alerts/simulate", r -> {
      r.admin();
      String slug = String.valueOf(r.body.getOrDefault("areaSlug", "bellandur"));
      Map<String, Object> area = areaFor(slug);
      String level = String.valueOf(r.body.getOrDefault("level", "warning"));
      if (!List.of("watch", "warning", "severe").contains(level)) throw new ApiError(400, "Invalid alert level");
      events.add(Json.map("type", "alert:test", "areaSlug", slug, "level", level, "areaName", area.get("name"),
          "title", "Test: " + Weather.label(level) + " for " + area.get("name"), "timestamp", System.currentTimeMillis()));
      while (events.size() > 200) events.remove(0);
      return Json.map("success", true, "emailed", 0);
    });
    // Category suggestion: keyword rules (no AI provider is configured in the desktop build).
    on("POST", "/ai/categorise", r -> {
      String text = text(r.body.get("description"), "Description", 500).toLowerCase();
      String cat = text.matches(".*(pothole|crater|broken road|road damage).*") ? "POTHOLE"
          : text.matches(".*(drain|gutter|clog|blocked|sewer|manhole).*") ? "DRAIN_BLOCKAGE"
          : text.matches(".*(traffic|jam|stuck|gridlock|queue).*") ? "TRAFFIC_STUCK" : "FLOODING";
      return Json.map("success", true, "data", Json.map("category", cat, "source", "rules"));
    });
    on("POST", "/ai/simulate-rain/{}", r -> {
      Map<String, Object> u = r.admin();
      if (!synthetic) throw new ApiError(403, "Simulation is disabled outside synthetic demo environments");
      Map<String, Object> area = areaFor(r.param(1).toLowerCase());
      List<Map<String, Object>> streets = db.find("streets", s -> area.get("slug").equals(s.get("areaSlug")));
      if (streets.isEmpty()) throw new ApiError(404, "No streets in this area");
      streets.sort((a, b) -> Double.compare(d(a.get("drainageHealthScore")), d(b.get("drainageHealthScore"))));
      Map<String, Object> s = streets.get(0);
      Map<String, Object> rep = db.insert("reports", Json.map("status", "confirmed", "userId", u.get("_id"), "source", "synthetic",
          "expiresAt", Instant.now().plusSeconds(24 * 3600).toString(), "areaSlug", area.get("slug"), "streetId", s.get("_id"),
          "streetName", s.get("name"), "reportType", "FLOODING", "reportedWaterDepthCm", 40,
          "description", "Synthetic cloudburst scenario; not a sensor observation.", "reportedBy", "Demo scenario", "isActive", true));
      emit(rep);
      return Json.map("success", true, "data", publicReport(rep, false));
    });
  }

  private static Map<String, Object> communityView(Map<String, Object> x) {
    return Json.map("id", x.get("_id"), "zone", x.get("zone"), "cm", x.get("cm"), "blocked", x.get("blocked"), "note", x.get("note"),
        "photo", x.get("photo"), "timestamp", x.get("timestamp"), "source", x.get("source"), "verification", x.get("verification"));
  }

  private static Map<String, Object> parsePhoto(Object photo) {
    if (photo == null) return null;
    String mime = String.valueOf(Json.get(photo, "mime")), data = String.valueOf(Json.get(photo, "data"));
    if (!List.of("image/jpeg", "image/png", "image/webp").contains(mime)) throw new ApiError(400, "Invalid photo type");
    if (data.length() > 1_250_000 || !data.matches("^[A-Za-z0-9+/=]+$")) throw new ApiError(400, "Photo is too large or invalid");
    Base64.getDecoder().decode(data);
    return Json.map("mime", mime, "data", data);
  }

  private Map<String, Object> dashboard(String slug) {
    Map<String, Object> area = areaFor(slug);
    Map<String, Object> weather = areaWeather(area);
    List<Map<String, Object>> streets = db.find("streets", s -> slug.equals(s.get("areaSlug")));
    streets.sort((a, b) -> String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name"))));
    List<Map<String, Object>> reports = db.find("reports", x -> slug.equals(x.get("areaSlug")) && active(x));
    reports.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
    Map<String, Map<String, Object>> latest = new LinkedHashMap<>();
    for (Map<String, Object> x : reports) latest.putIfAbsent(String.valueOf(x.get("streetId")), x);
    Double rain = Json.num(weather.get("rainfallMmPerHr"));
    List<Object> enriched = new ArrayList<>();
    int flooded = 0;
    for (Map<String, Object> s : streets) {
      Map<String, Object> r = latest.get(String.valueOf(s.get("_id")));
      Double depth = r != null ? Json.num(r.get("reportedWaterDepthCm")) : synthetic ? Json.num(s.get("currentWaterDepthCm")) : null;
      Map<String, Object> metrics = depth == null ? null
          : predict(rain == null ? 0 : rain, depth, d(s.getOrDefault("drainageHealthScore", 50)), d(s.getOrDefault("elevationFactor", 1)));
      String status = metrics == null ? "UNKNOWN" : (String) metrics.get("floodStatus");
      if (status.equals("FLOODED") || status.equals("IMPASSABLE")) flooded++;
      List<Object> potholes = new ArrayList<>();
      if (synthetic) {
        List<Object> ph = Json.arr(s.get("potholes"));
        if (ph != null) potholes.addAll(ph);
      }
      enriched.add(Json.map("id", s.get("_id"), "name", s.get("name"), "landmark", s.get("landmarkPlace"),
          "drainageHealthScore", synthetic ? s.get("drainageHealthScore") : null, "potholes", potholes,
          "coordinates", s.get("coordinates"), "currentWaterDepthCm", depth, "floodStatus", status,
          "severity", metrics == null ? "UNKNOWN" : metrics.get("severity"),
          "estimatedFloodTimeMins", synthetic && rain != null && metrics != null ? metrics.get("estimatedFloodTimeMins") : null,
          "source", r != null ? r.get("source") : depth == null ? "unavailable" : "synthetic",
          "observedAt", r != null ? r.get("createdAt") : null));
    }
    List<Object> pub = new ArrayList<>();
    for (Map<String, Object> x : reports.subList(0, Math.min(50, reports.size()))) pub.add(publicReport(x, false));
    return Json.map("success", true, "area", Json.map("name", area.get("name"), "slug", area.get("slug"), "coordinates", area.get("coordinates")),
        "weather", weather, "streets", enriched, "reports", pub,
        "summary", Json.map("totalMonitoredStreets", enriched.size(), "floodedOrImpassableCount", flooded, "activeAreaReports", reports.size()),
        "simulationEnabled", synthetic, "dataMode", synthetic ? "synthetic" : "observations");
  }

  /** Promotes a registered user to reviewer (equivalent of `npm run admin -- email`). */
  public static boolean promote(Database db, String email) {
    return db.update("users", u -> email.equalsIgnoreCase(String.valueOf(u.get("email"))), Json.map("role", "admin")) != null;
  }

  /** Keeps the shared HTTP client warm (used by checks). */
  static String agent() {
    return Net.USER_AGENT;
  }
}
