package com.floodsense.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Automated credibility checks for reports (rule part of the backend's reportVerifier and
 * the browser's localVerify). Advisory only: a moderator always makes the decision.
 */
public final class Checks {
  private Checks() {}

  private record Check(String id, String label, String result, String detail, int weight) {}

  /**
   * Rule checks using live weather at the location.
   *
   * @param rate current rain mm/h (null if weather unavailable)
   * @param past3h rain in past 3 h
   * @param past24h rain in past 24 h
   */
  public static Map<String, Object> verify(int depthCm, String note, boolean blocked, Double rate, Double past3h,
      Double past24h, boolean hasPhoto, String origin, List<Map<String, Object>> nearby, int confirmedBefore, int rejectedBefore) {
    List<Check> checks = new ArrayList<>();
    if (rate == null) checks.add(new Check("weather", "Weather corroboration", "info", "Live weather unavailable.", 0));
    else if (past3h + rate >= 5)
      checks.add(new Check("weather", "Weather corroboration", "pass", Weather.f1(past3h) + " mm of rain in the past 3 hours supports this report.", 15));
    else if (past24h >= 5)
      checks.add(new Check("weather", "Weather corroboration", "info", Weather.f1(past24h) + " mm in 24 h; standing water can persist.", 5));
    else if (depthCm >= 10 && !blocked)
      checks.add(new Check("weather", "Weather corroboration", "warn", "Almost no rain in 24 h (" + Weather.f1(past24h) + " mm). Could be a burst pipe or drain.", 15));
    else checks.add(new Check("weather", "Weather corroboration", "info", "Dry conditions; a blocked drain can still cause pooling.", 0));

    String n = note == null ? "" : note.trim();
    if (n.matches("(?is).*(https?://|www\\.).*") || n.matches("(?s).*(\\+?\\d[\\d\\s-]{9,}).*"))
      checks.add(new Check("text", "Description", "fail", "Contains a link or phone number.", 15));
    else if (n.length() < 15) checks.add(new Check("text", "Description", "warn", "Very short description.", 8));
    else checks.add(new Check("text", "Description", "pass", "Specific description provided.", 5));

    if (nearby != null) {
      long agree = nearby.stream().filter(x -> !Boolean.TRUE.equals(x.get("sameUser"))).count();
      long same = nearby.stream().filter(x -> Boolean.TRUE.equals(x.get("sameUser"))).count();
      if (same >= 3) checks.add(new Check("nearby", "Nearby reports", "warn", same + " reports from the same account here in 3 hours.", 10));
      else if (agree > 0) checks.add(new Check("nearby", "Nearby reports", "pass", agree + " other report(s) on this street in the past 3 hours.", 10));
      else checks.add(new Check("nearby", "Nearby reports", "info", "No other reports on this street in the past 3 hours.", 0));
    }
    if (confirmedBefore + rejectedBefore > 0) {
      if (rejectedBefore > confirmedBefore)
        checks.add(new Check("history", "Contributor history", "warn", rejectedBefore + " of this contributor's reports were rejected.", 10));
      else checks.add(new Check("history", "Contributor history", "pass", confirmedBefore + " earlier report(s) confirmed.", 8));
    }
    checks.add(new Check("photo", "Photo evidence", "info",
        hasPhoto ? "Photo attached but not analysed (AI check unavailable)." : "No photo attached.", 0));

    int score = 50;
    for (Check c : checks)
      score += switch (c.result()) {
        case "pass" -> c.weight();
        case "warn" -> -c.weight();
        case "fail" -> -2 * c.weight();
        default -> 0;
      };
    score = Math.max(0, Math.min(100, score));
    boolean failed = checks.stream().anyMatch(c -> c.result().equals("fail"));
    String verdict = score >= 70 && !failed ? "likely_genuine" : score >= 40 ? "needs_review" : "suspicious";
    List<Object> out = new ArrayList<>();
    for (Check c : checks) out.add(Json.map("id", c.id(), "label", c.label(), "result", c.result(), "detail", c.detail(), "ai", false));
    return Json.map("state", "done", "score", score, "verdict", verdict, "checks", out,
        "ai", Json.map("status", "server".equals(origin) ? "not_configured" : "skipped"), "hadPhoto", hasPhoto,
        "checkedAt", Instant.now().toString(), "origin", origin);
  }
}
