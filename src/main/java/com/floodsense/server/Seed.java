package com.floodsense.server;

import com.floodsense.core.Demo;
import com.floodsense.core.Json;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/** Insert-only seed of Bengaluru areas and streets (port of seed/seedBengaluru.js), plus demo accounts. */
public final class Seed {
  private Seed() {}

  /**
   * Local test reviewer account. Its password is generated on first start and written to
   * reviewer-login.txt next to the database (readable only by you), so no password lives in the source.
   */
  public static final String REVIEWER_EMAIL = "reviewer@floodsense.test";

  static final Object[][] AREAS = {
    {"Bellandur", "bellandur", "BBMP Mahadevapura", "560103", 12.9259, 77.6762, "High (Bellandur Lake Valley)", "CRITICAL", "080-28520011"},
    {"HSR Layout", "hsr-layout", "BBMP Bommanahalli", "560102", 12.9121, 77.6446, "High (Agara Lake Basin)", "HIGH", "080-25721100"},
    {"Whitefield", "whitefield", "BBMP Mahadevapura", "560066", 12.9698, 77.75, "Moderate (Varthur & Nallurhalli)", "HIGH", "080-28452244"},
    {"Koramangala", "koramangala", "BBMP South", "560034", 12.9352, 77.6245, "High (Ejipura / Mestripalya SWD)", "HIGH", "080-25531234"},
    {"Silk Board & BTM", "silk-board", "BBMP Bommanahalli", "560068", 12.9177, 77.6238, "High (Madiwala Lake Overflow)", "CRITICAL", "080-26781122"},
  };

  static final Object[][] STREETS = {
    {"bellandur", "Outer Ring Road — Ecospace Service Road", "RMZ Ecospace / Intel Gate 2", "Service Road", 12.9275, 77.6805, 28, 1.65, 28,
      new Object[][] {{"Opposite Ecospace Skywalk", 21, "SEVERE"}, {"Bellandur Bus Bay Merge", 14, "MODERATE"}}},
    {"bellandur", "Bellandur Kodi — Yamalur Main Road", "Bellandur Lake Weir / Kodi Junction", "Arterial Road", 12.9331, 77.6694, 35, 1.5, 16,
      new Object[][] {{"Near Lake Bridge Approach", 18, "SEVERE"}}},
    {"bellandur", "Green Glen Layout Main Road", "Sobha Quartz / Centro Mall", "Residential Main", 12.9221, 77.6728, 68, 0.95, 4,
      new Object[][] {{"3rd Cross Junction", 7, "MINOR"}}},
    {"hsr-layout", "27th Main Road (Sector 1 & 2)", "NIFT Junction / Somasundarapalya Stretch", "Arterial Road", 12.9082, 77.6518, 44, 1.35, 18,
      new Object[][] {{"Near CPWD Quarters Gate", 16, "SEVERE"}}},
    {"hsr-layout", "14th Main Road — Agara Lake Flyover Base", "Agara Lake Park Entrance", "Junction", 12.9214, 77.6389, 52, 1.25, 11,
      new Object[][] {{"Service Lane Entry", 11, "MODERATE"}}},
    {"hsr-layout", "19th Main Road (Sector 3)", "BDA Complex / HSR Club", "Residential Main", 12.9135, 77.6411, 76, 0.85, 2, new Object[][] {}},
    {"whitefield", "ITPL Main Road — Hoodi & Graphite India Signal", "Graphite India Junction", "Junction", 12.9765, 77.7162, 32, 1.55, 24,
      new Object[][] {{"Left Turn towards Kundalahalli", 24, "AXLE_BREAKER"}}},
    {"whitefield", "Panathur Railway Underpass (RUB)", "Panathur S-Cross / Balagere Road", "Underpass", 12.9388, 77.7042, 20, 1.9, 42,
      new Object[][] {{"Center Underpass Dip", 27, "AXLE_BREAKER"}}},
    {"whitefield", "Varthur Main Road — Hope Farm Junction", "Hope Farm Signal / Channasandra", "Arterial Road", 12.9822, 77.7529, 58, 1.1, 9,
      new Object[][] {{"Metro Pillar 114", 12, "MODERATE"}}},
    {"koramangala", "80 Feet Road — Sony World Signal", "Sony World Junction / Ejipura", "Junction", 12.9378, 77.6269, 36, 1.48, 21,
      new Object[][] {{"Near Maharaja Signal Drain", 17, "SEVERE"}}},
    {"koramangala", "4th Block — ST Bed Layout Main Road", "Mestripalya Lake Edge", "Residential Main", 12.9334, 77.6305, 30, 1.6, 25, new Object[][] {}},
    {"silk-board", "Central Silk Board Junction — Hosur Road Loop", "Roopena Agrahara / Madiwala Market", "Junction", 12.9177, 77.6238, 25, 1.75, 34,
      new Object[][] {{"BTM 2nd Stage Ramp Merge", 23, "AXLE_BREAKER"}}},
  };

  static void run(Database db, boolean synthetic) {
    for (Object[] a : AREAS) {
      String slug = (String) a[1];
      if (db.findOne("areas", d -> slug.equals(d.get("slug"))) != null) continue;
      db.insert("areas", Json.map("name", a[0], "slug", slug, "zone", a[2], "pincode", a[3],
          "coordinates", Json.map("lat", a[4], "lng", a[5]), "lakeProximity", a[6], "overallRiskLevel", a[7], "emergencyHelpline", a[8]));
    }
    for (Object[] s : STREETS) {
      String area = (String) s[0], name = (String) s[1];
      if (db.findOne("streets", d -> area.equals(d.get("areaSlug")) && name.equals(d.get("name"))) != null) continue;
      List<Object> potholes = new ArrayList<>();
      for (Object[] p : (Object[][]) s[9]) potholes.add(Json.map("landmark", p[0], "estimatedDepthCm", p[1], "dangerRating", p[2]));
      db.insert("streets", Json.map("areaSlug", area, "name", name, "landmarkPlace", s[2], "streetType", s[3],
          "coordinates", Json.map("lat", s[4], "lng", s[5]), "drainageHealthScore", s[6], "elevationFactor", s[7],
          "currentWaterDepthCm", s[8], "potholes", potholes));
    }
    ensureReviewer(db);
    if (db.count("meta", m -> "community-seeded".equals(m.get("key"))) == 0) {
      sampleCommunityReports(db);
      db.insert("meta", Json.map("key", "community-seeded"));
    }
  }

  /** File holding the generated reviewer login, next to the database. */
  public static java.nio.file.Path credentialsFile(java.nio.file.Path dataDir) {
    return dataDir.resolve("reviewer-login.txt");
  }

  /** Reads the generated reviewer password (null if not created yet). */
  public static String reviewerPassword(java.nio.file.Path dataDir) {
    try {
      for (String line : java.nio.file.Files.readAllLines(credentialsFile(dataDir)))
        if (line.startsWith("password: ")) return line.substring(10).trim();
    } catch (java.io.IOException ignored) {
      // not created yet
    }
    return null;
  }

  static void ensureReviewer(Database db) {
    java.nio.file.Path dir = db.file().toAbsolutePath().getParent();
    boolean exists = db.findOne("users", u -> REVIEWER_EMAIL.equals(u.get("email"))) != null;
    if (exists && reviewerPassword(dir) != null) return;
    byte[] raw = new byte[18];
    SecureRandom rnd = new SecureRandom();
    rnd.nextBytes(raw);
    String password = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    byte[] salt = new byte[16];
    rnd.nextBytes(salt);
    String hash = ApiServer.hashPassword(password, salt);
    if (exists) db.update("users", u -> REVIEWER_EMAIL.equals(u.get("email")), Json.map("passwordHash", hash, "role", "admin"));
    else db.insert("users", Json.map("name", "Demo reviewer", "email", REVIEWER_EMAIL, "passwordHash", hash, "role", "admin", "points", 0,
        "verifiedReports", 0, "alertPrefs", Json.map("email", false, "areas", List.of(), "minLevel", "warning")));
    try {
      java.nio.file.Path f = credentialsFile(dir);
      java.nio.file.Files.writeString(f, "FloodSense Desktop test reviewer (local only)\nemail: " + REVIEWER_EMAIL + "\npassword: " + password + "\n");
      try {
        java.nio.file.Files.setPosixFilePermissions(f, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
      } catch (UnsupportedOperationException ignored) {
        // non-POSIX file system
      }
    } catch (java.io.IOException e) {
      System.err.println("Could not save the reviewer login: " + e.getMessage());
    }
  }

  static void sampleCommunityReports(Database db) {
    long now = System.currentTimeMillis();
    for (Object[] r : Demo.INITIAL_REPORTS)
      db.insert("communityReports", Json.map("_id", r[0], "zone", r[1], "cm", r[2], "blocked", r[3], "note", r[4], "photo", null,
          "timestamp", now - ((Integer) r[5]) * 60000L, "source", "sample", "verification", null));
  }
}
