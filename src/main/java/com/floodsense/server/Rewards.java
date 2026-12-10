package com.floodsense.server;

import com.floodsense.core.Json;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Simulated rewards scheme (port of services/rewards.js). No money moves. */
final class Rewards {
  private Rewards() {}

  static final int POINTS_PER_VERIFIED = 10, PHOTO_BONUS = 5, UNIT_POINTS = 30;

  record Tier(String id, String name, int minVerified, int rupeesPerUnit) {}

  static final List<Tier> TIERS = List.of(
      new Tier("starter", "Starter", 0, 0), new Tier("bronze", "Bronze", 3, 50), new Tier("silver", "Silver", 9, 75),
      new Tier("gold", "Gold", 18, 100), new Tier("platinum", "Platinum", 30, 150));

  static final String[][] PARTNERS = {
    {"ncmc", "National Common Mobility Card top-up", "bronze"},
    {"zomato", "Zomato wallet credit", "silver"},
    {"amazon", "Amazon Pay gift card", "gold"},
  };

  static final double[][] OPTIONS = {{1, 0}, {3, 0.1}};

  static int rank(String id) {
    for (int i = 0; i < TIERS.size(); i++) if (TIERS.get(i).id().equals(id)) return i;
    return -1;
  }

  static Tier tierFor(int verified) {
    Tier t = TIERS.get(0);
    for (Tier x : TIERS) if (verified >= x.minVerified()) t = x;
    return t;
  }

  static int pointsFor(Map<String, Object> report) {
    List<Object> checks = Json.arr(Json.get(report, "verification", "checks"));
    boolean photo = false;
    if (checks != null)
      for (Object c : checks) if ("ai-photo".equals(Json.get(c, "id")) && "pass".equals(Json.get(c, "result"))) photo = true;
    return POINTS_PER_VERIFIED + (photo ? PHOTO_BONUS : 0);
  }

  static List<Object> catalogue(int verified, int points) {
    Tier tier = tierFor(verified);
    List<Object> out = new ArrayList<>();
    for (String[] p : PARTNERS) {
      boolean unlocked = rank(tier.id()) >= rank(p[2]) && tier.rupeesPerUnit() > 0;
      List<Object> opts = new ArrayList<>();
      for (double[] o : OPTIONS) {
        int cost = (int) o[0] * UNIT_POINTS;
        opts.add(Json.map("units", (int) o[0], "points", cost, "valueInr", Math.round(o[0] * tier.rupeesPerUnit() * (1 + o[1])),
            "affordable", unlocked && points >= cost));
      }
      out.add(Json.map("partner", p[0], "name", p[1], "minTier", p[2], "unlocked", unlocked, "options", opts));
    }
    return out;
  }

  static Map<String, Object> quote(int verified, int points, String partner, int units) {
    for (Object item : catalogue(verified, points)) {
      if (!partner.equals(Json.get(item, "partner"))) continue;
      for (Object o : Json.arr(Json.get(item, "options"))) {
        if (Json.num(Json.get(o, "units")).intValue() != units) continue;
        if (!Boolean.TRUE.equals(Json.get(item, "unlocked"))) throw new ApiServer.ApiError(403, "Reach a higher tier to unlock this reward");
        if (!Boolean.TRUE.equals(Json.get(o, "affordable"))) throw new ApiServer.ApiError(409, "Not enough points");
        return Json.map("partner", partner, "name", Json.get(item, "name"), "units", units, "points", Json.get(o, "points"),
            "valueInr", Json.get(o, "valueInr"));
      }
      throw new ApiServer.ApiError(400, "Invalid reward option");
    }
    throw new ApiServer.ApiError(400, "Unknown reward");
  }

  static String simulatedCode(SecureRandom random) {
    String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    StringBuilder b = new StringBuilder("SIM-");
    for (int i = 0; i < 8; i++) {
      if (i == 4) b.append('-');
      b.append(chars.charAt(random.nextInt(chars.length())));
    }
    return b.toString();
  }

  static Map<String, Object> summary(int verified, int points) {
    Tier tier = tierFor(verified);
    Tier next = null;
    for (Tier t : TIERS)
      if (t.minVerified() > verified) {
        next = t;
        break;
      }
    List<Object> tiers = new ArrayList<>();
    for (Tier t : TIERS) tiers.add(Json.map("id", t.id(), "name", t.name(), "minVerified", t.minVerified(), "rupeesPerUnit", t.rupeesPerUnit()));
    return Json.map("points", points, "verifiedReports", verified,
        "tier", Json.map("id", tier.id(), "name", tier.name(), "rupeesPerUnit", tier.rupeesPerUnit()),
        "nextTier", next == null ? null : Json.map("id", next.id(), "name", next.name(), "reportsNeeded", next.minVerified() - verified),
        "unitsAvailable", points / UNIT_POINTS, "pointsToNextUnit", UNIT_POINTS - points % UNIT_POINTS, "unitPoints", UNIT_POINTS,
        "pointsPerVerified", POINTS_PER_VERIFIED, "photoBonus", PHOTO_BONUS, "tiers", tiers, "catalogue", catalogue(verified, points),
        "simulated", true);
  }
}
