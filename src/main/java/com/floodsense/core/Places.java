package com.floodsense.core;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Neighbourhood reference data, helplines, safety tips and BBMP layers (port of lib/neighbourhood.ts + lib/bbmp.ts). */
public final class Places {
  private Places() {}

  public record Street(String name, String landmark, String streetType, Double lat, Double lng) {}

  public record Neighbourhood(String slug, String name, double lat, double lng, String pincode, String formerBbmpZone,
      String waterBodies, String overviewZone, List<Street> streets) {}

  public record Helpline(String label, String number, String note) {}

  public record BbmpLayer(String id, String label, String description, String color) {}

  public record BbmpPoint(String layer, int id, String name, double lat, double lng, String ward, String zone) {}

  private static Street st(String n, String l, String t) {
    return new Street(n, l, t, null, null);
  }

  public static final List<Neighbourhood> NEIGHBOURHOODS = List.of(
      new Neighbourhood("bellandur", "Bellandur", 12.9259, 77.6762, "560103", "Mahadevapura", "Bellandur Lake valley", "bellandur", List.of(
          new Street("Outer Ring Road — Ecospace Service Road", "RMZ Ecospace / Intel Gate 2", "Service Road", 12.9275, 77.6805),
          new Street("Bellandur Kodi — Yamalur Main Road", "Bellandur Lake Weir / Kodi Junction", "Arterial Road", 12.9331, 77.6694),
          new Street("Green Glen Layout Main Road", "Sobha Quartz / Centro Mall", "Residential Main", 12.9221, 77.6728))),
      new Neighbourhood("hsr-layout", "HSR Layout", 12.9121, 77.6446, "560102", "Bommanahalli", "Agara Lake basin", null, List.of(
          st("27th Main Road (Sector 1 & 2)", "NIFT Junction / Somasundarapalya Stretch", "Arterial Road"),
          st("14th Main Road — Agara Lake Flyover Base", "Agara Lake Park Entrance", "Junction"),
          st("19th Main Road (Sector 3)", "BDA Complex / HSR Club", "Residential Main"))),
      new Neighbourhood("whitefield", "Whitefield", 12.9698, 77.75, "560066", "Mahadevapura", "Varthur and Nallurhalli lakes", "whitefield", List.of(
          st("ITPL Main Road — Hoodi & Graphite India Signal", "Graphite India Junction", "Junction"),
          st("Panathur Railway Underpass (RUB)", "Panathur S-Cross / Balagere Road", "Underpass"),
          st("Varthur Main Road — Hope Farm Junction", "Hope Farm Signal / Channasandra", "Arterial Road"))),
      new Neighbourhood("koramangala", "Koramangala", 12.9352, 77.6245, "560034", "South", "Ejipura / Mestripalya stormwater drain", null, List.of(
          st("80 Feet Road — Sony World Signal", "Sony World Junction / Ejipura", "Junction"),
          st("4th Block — ST Bed Layout Main Road", "Mestripalya Lake Edge", "Residential Main"))),
      new Neighbourhood("silk-board", "Silk Board & BTM", 12.9177, 77.6238, "560068", "Bommanahalli", "Madiwala Lake overflow channel", null, List.of(
          st("Central Silk Board Junction — Hosur Road Loop", "Roopena Agrahara / Madiwala Market", "Junction"))),
      new Neighbourhood("hebbal", "Hebbal", 13.0358, 77.597, "560024", null, "Hebbal Lake", "hebbal", List.of(
          st("Hebbal Flyover — Bellary Road (NH 44)", "Hebbal Flyover loops", "Junction"),
          st("Outer Ring Road — Hebbal to Nagawara", "Manyata Tech Park approach", "Arterial Road"))),
      new Neighbourhood("kr-puram", "KR Puram", 13.0077, 77.6957, "560036", "Mahadevapura", "Vengaiahnakere and KR Puram lakes", "krp", List.of(
          st("Old Madras Road — KR Puram Hanging Bridge", "Tin Factory / KR Puram cable bridge", "Junction"),
          st("KR Puram Railway Station Road", "KR Puram Station", "Arterial Road"))),
      new Neighbourhood("marathahalli", "Marathahalli", 12.9592, 77.6974, "560037", "Mahadevapura", "Kundalahalli and Munnekolala lakes", "marathahalli", List.of(
          st("Outer Ring Road — Marathahalli Bridge", "Marathahalli Bridge", "Junction"),
          st("Marathahalli–Varthur Road", "Kundalahalli Gate", "Arterial Road"))),
      new Neighbourhood("varthur", "Varthur", 12.9387, 77.7417, "560087", "Mahadevapura", "Varthur Lake", "varthur", List.of(
          st("Varthur Main Road — Varthur Kodi", "Varthur Lake outlet", "Arterial Road"),
          st("Gunjur Road", "Gunjur / Varthur junction", "Residential Main"))));

  public static Neighbourhood neighbourhood(String slug) {
    for (Neighbourhood n : NEIGHBOURHOODS) if (n.slug().equals(slug)) return n;
    return null;
  }

  public static final List<Helpline> HELPLINES = List.of(
      new Helpline("Emergency (police · fire · ambulance)", "112", "Life-threatening situations"),
      new Helpline("Civic rain helpline (GBA / BBMP)", "1533", "Waterlogging, tree falls, flooding · 24×7"),
      new Helpline("BBMP control room", "080-2266 0000", "24×7"),
      new Helpline("BBMP WhatsApp", "94806 85700", "Send photos and location"),
      new Helpline("Fire & emergency services", "101", "Rescue from flooded buildings"),
      new Helpline("Ambulance", "108", "Medical emergencies"),
      new Helpline("BESCOM (electricity)", "1912", "Fallen lines, live wires in water"),
      new Helpline("BWSSB (water & sewage)", "1916", "Overflowing manholes"));

  public static final List<String> TIPS_CALM = List.of(
      "Check that drains and gutters near your home are clear before the next rain.",
      "Save the helplines below and share them with neighbours.",
      "Keep phones charged and important documents in a waterproof bag.");
  public static final List<String> TIPS_RAIN = List.of(
      "Avoid underpasses, lake-side roads and basement parking while it rains.",
      "Drive slowly: potholes and open drains hide under standing water.",
      "Report blocked drains or waterlogging to 1533 with the exact location.");
  public static final List<String> TIPS_FLOOD = List.of(
      "Do not walk or drive through moving water: 15 cm can knock you over, 30 cm can float a car.",
      "Switch off electricity at the mains if water is entering your home.",
      "Stay away from electric poles and fallen wires; report them to BESCOM 1912.",
      "Move to a higher floor and call 112 if you are trapped.");

  public record Outlook(String tone, String text) {}

  public static Outlook streetOutlook(String streetType, Integer alertRank) {
    if (alertRank == null) return new Outlook("watch", "Weather unavailable; street condition unknown");
    boolean exposed = streetType.toLowerCase().matches(".*(underpass|junction|service road).*");
    if (alertRank >= 3)
      return exposed ? new Outlook("high", "Heavy rain advisory; street condition unverified") : new Outlook("watch", "Waterlogging possible");
    if (alertRank == 2)
      return exposed ? new Outlook("watch", "Waterlogging possible at dips and junctions") : new Outlook("low", "Expect slow traffic");
    if (alertRank == 1) return new Outlook("low", "Rain advisory; flooding cannot be ruled out");
    return new Outlook("low", "No weather alert; street condition unverified");
  }

  public static String inferStreetType(String name, String landmark) {
    String t = (name + " " + landmark);
    if (t.matches("(?is).*(underpass|\\bRUB\\b|subway).*")) return "Underpass";
    if (t.matches("(?is).*(junction|signal|circle|flyover|loop|bridge).*")) return "Junction";
    if (t.matches("(?is).*service road.*")) return "Service Road";
    if (t.matches("(?is).*(main road|ring road|highway|\\bNH ?\\d).*")) return "Arterial Road";
    return "Road";
  }

  public static String streetTypeFor(String areaSlug, String name, String landmark) {
    Neighbourhood n = neighbourhood(areaSlug);
    if (n != null) for (Street s : n.streets()) if (s.name().equals(name)) return s.streetType();
    return inferStreetType(name, landmark == null ? "" : landmark);
  }

  // ---------- BBMP reference layers ----------

  public static final List<BbmpLayer> BBMP_LAYERS = List.of(
      new BbmpLayer("flood-prone", "Flood-prone", "Locations BBMP lists as prone to flooding", "#7c3aed"),
      new BbmpLayer("low-lying", "Low-lying", "Low-lying areas identified by BBMP", "#0284c7"),
      new BbmpLayer("flood-vulnerable", "Flood-vulnerable", "BBMP flood-vulnerable locations with ward and zone", "#0f172a"));

  private static Map<String, List<BbmpPoint>> bbmp;

  public static synchronized Map<String, List<BbmpPoint>> bbmp() {
    if (bbmp != null) return bbmp;
    Map<String, List<BbmpPoint>> out = new LinkedHashMap<>();
    for (BbmpLayer l : BBMP_LAYERS) {
      List<BbmpPoint> pts = new ArrayList<>();
      try (InputStream in = Places.class.getResourceAsStream("/com/floodsense/data/" + l.id() + ".geojson")) {
        Object root = Json.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        for (Object f : Json.arr(Json.get(root, "features"))) {
          if (!"Point".equals(Json.get(f, "geometry", "type"))) continue;
          Double lng = Json.num(Json.get(f, "geometry", "coordinates", 0)), lat = Json.num(Json.get(f, "geometry", "coordinates", 1));
          Double id = Json.num(Json.get(f, "properties", "id"));
          String name = Json.str(Json.get(f, "properties", "name"));
          if (lat == null || lng == null || id == null || name == null || name.isBlank()) continue;
          if (lat < 12.7 || lat > 13.3 || lng < 77.3 || lng > 77.9) continue;
          pts.add(new BbmpPoint(l.id(), id.intValue(), name, lat, lng, Json.str(Json.get(f, "properties", "ward")),
              Json.str(Json.get(f, "properties", "zone"))));
        }
      } catch (Exception e) {
        // A missing layer shows as an empty list.
      }
      out.put(l.id(), pts);
    }
    bbmp = out;
    return out;
  }

  public static BbmpLayer layer(String id) {
    for (BbmpLayer l : BBMP_LAYERS) if (l.id().equals(id)) return l;
    return BBMP_LAYERS.get(0);
  }

  public record Nearby(BbmpPoint point, double km) {}

  public static List<Nearby> nearbyBbmp(double lat, double lng, double radiusKm) {
    List<Nearby> out = new ArrayList<>();
    for (List<BbmpPoint> pts : bbmp().values())
      for (BbmpPoint p : pts) {
        double km = Demo.distanceKm(lat, lng, p.lat(), p.lng());
        if (km <= radiusKm) out.add(new Nearby(p, Math.round(km * 10) / 10.0));
      }
    out.sort((a, b) -> Double.compare(a.km(), b.km()));
    return out;
  }
}
