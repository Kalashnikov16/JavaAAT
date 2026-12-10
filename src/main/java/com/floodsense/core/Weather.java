package com.floodsense.core;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Open-Meteo weather, IMD-style alert rules and live rainfall inputs (port of lib/weather.ts). */
public final class Weather {
  private Weather() {}

  public record Point(String id, double lat, double lng) {}

  public record Hour(long time, double mm, Integer probability) {}

  public record LocationWeather(
      String id, long observedAt, double tempC, double feelsLikeC, int humidity, int windKmph, Integer gustKmph,
      int weatherCode, String condition, boolean isDay, double rateMmHr, double past3hMm, double past24hMm,
      double next6hMm, double next3hPeakMmHr, Integer next6hProbability, List<Hour> hourly) {}

  public record Alert(String id, String level, String title, List<String> reasons, String advice) {}

  public static final List<String> LEVELS = List.of("none", "advisory", "watch", "warning", "severe");

  public static int rank(String level) {
    int i = LEVELS.indexOf(level);
    return Math.max(0, i);
  }

  public static String label(String level) {
    return switch (level) {
      case "advisory" -> "Rain advisory";
      case "watch" -> "Flood watch";
      case "warning" -> "Flood warning";
      case "severe" -> "Severe flood warning";
      default -> "No alert";
    };
  }

  private static final Map<Integer, String> WMO = new LinkedHashMap<>();

  static {
    Object[] w = {0, "Clear sky", 1, "Mainly clear", 2, "Partly cloudy", 3, "Overcast", 45, "Fog", 48, "Rime fog",
      51, "Light drizzle", 53, "Drizzle", 55, "Dense drizzle", 56, "Freezing drizzle", 57, "Freezing drizzle",
      61, "Light rain", 63, "Moderate rain", 65, "Heavy rain", 66, "Freezing rain", 67, "Freezing rain",
      71, "Light snow", 73, "Snow", 75, "Heavy snow", 77, "Snow grains", 80, "Light rain showers",
      81, "Rain showers", 82, "Violent rain showers", 85, "Snow showers", 86, "Heavy snow showers",
      95, "Thunderstorm", 96, "Thunderstorm with hail", 99, "Severe thunderstorm with hail"};
    for (int i = 0; i < w.length; i += 2) WMO.put((Integer) w[i], (String) w[i + 1]);
  }

  public static String describe(int code) {
    return WMO.getOrDefault(code, "Unknown");
  }

  public static String buildUrl(List<Point> points) {
    StringBuilder lat = new StringBuilder(), lng = new StringBuilder();
    for (Point p : points) {
      if (lat.length() > 0) {
        lat.append(',');
        lng.append(',');
      }
      lat.append(String.format(java.util.Locale.ROOT, "%.4f", p.lat()));
      lng.append(String.format(java.util.Locale.ROOT, "%.4f", p.lng()));
    }
    String current = "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,rain,showers,weather_code,cloud_cover,wind_speed_10m,wind_gusts_10m,is_day";
    return "https://api.open-meteo.com/v1/forecast?latitude=" + enc(lat.toString()) + "&longitude=" + enc(lng.toString())
        + "&current=" + enc(current) + "&hourly=" + enc("precipitation,precipitation_probability")
        + "&past_hours=24&forecast_hours=9&timezone=" + enc("Asia/Kolkata") + "&timeformat=unixtime&wind_speed_unit=kmh";
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  private static double r1(double n) {
    return Math.round(n * 10) / 10.0;
  }

  public static LocationWeather parseLocation(String id, Object raw, long now) {
    Map<String, Object> c = Json.obj(Json.get(raw, "current"));
    Map<String, Object> h = Json.obj(Json.get(raw, "hourly"));
    if (c == null || h == null) throw new IllegalStateException("Weather response is missing expected fields.");
    List<Object> timesRaw = Json.arr(h.get("time")), mmRaw = Json.arr(h.get("precipitation"));
    if (timesRaw == null || mmRaw == null || timesRaw.size() != mmRaw.size())
      throw new IllegalStateException("Weather response has invalid hourly data.");
    Double temp = Json.num(c.get("temperature_2m")), time = Json.num(c.get("time")), code = Json.num(c.get("weather_code"));
    if (temp == null || time == null || code == null)
      throw new IllegalStateException("Weather response has invalid current conditions.");
    int n = timesRaw.size();
    long[] times = new long[n];
    double[] mm = new double[n];
    Integer[] prob = new Integer[n];
    List<Object> probRaw = Json.arr(h.get("precipitation_probability"));
    for (int i = 0; i < n; i++) {
      Double t = Json.num(timesRaw.get(i)), v = Json.num(mmRaw.get(i));
      if (t == null || v == null || v < 0) throw new IllegalStateException("Weather response has missing rainfall data.");
      times[i] = (long) (t * 1000);
      mm[i] = v;
      Double p = probRaw != null && i < probRaw.size() ? Json.num(probRaw.get(i)) : null;
      prob[i] = p == null ? null : (int) Math.round(p);
    }
    int next = -1;
    for (int i = 0; i < n; i++)
      if (times[i] > now) {
        next = i;
        break;
      }
    int cur = next == -1 ? n - 1 : next - 1;
    if (cur < 23 || n < cur + 7) throw new IllegalStateException("Weather response has incomplete rainfall windows.");
    double past24 = 0, past3 = 0, ahead = 0, peak3 = 0;
    for (int i = cur - 23; i <= cur; i++) past24 += mm[i];
    for (int i = cur - 2; i <= cur; i++) past3 += mm[i];
    Integer maxProb = null;
    List<Hour> hourly = new ArrayList<>();
    for (int i = cur + 1; i < cur + 7; i++) {
      ahead += mm[i];
      if (i < cur + 4) peak3 = Math.max(peak3, mm[i]);
      if (prob[i] != null) maxProb = maxProb == null ? prob[i] : Math.max(maxProb, prob[i]);
      hourly.add(new Hour(times[i], r1(mm[i]), prob[i]));
    }
    Double quarter = Json.num(c.get("precipitation"));
    if (quarter == null || quarter < 0) throw new IllegalStateException("Weather response has missing current rainfall.");
    Double interval = Json.num(c.get("interval"));
    double iv = interval == null ? 900 : interval;
    Double gust = Json.num(c.get("wind_gusts_10m"));
    Double feels = Json.num(c.get("apparent_temperature"));
    Double hum = Json.num(c.get("relative_humidity_2m"));
    Double wind = Json.num(c.get("wind_speed_10m"));
    Double isDay = Json.num(c.get("is_day"));
    int wc = (int) Math.round(code);
    return new LocationWeather(id, (long) (time * 1000), r1(temp), r1(feels == null ? temp : feels),
        (int) Math.round(hum == null ? 0 : hum), (int) Math.round(wind == null ? 0 : wind),
        gust == null ? null : (int) Math.round(gust), wc, describe(wc), isDay != null && isDay == 1,
        r1(quarter * 3600 / iv), r1(past3), r1(past24), r1(ahead), r1(peak3), maxProb, hourly);
  }

  public static Map<String, LocationWeather> parseResponse(List<Point> points, Object body, long now) {
    if (Json.get(body, "error") instanceof Boolean b && b)
      throw new IllegalStateException("Weather provider error: " + Json.get(body, "reason"));
    List<Object> list = Json.arr(body);
    if (list == null) list = List.of(body);
    if (list.size() != points.size()) throw new IllegalStateException("Weather response did not match the requested locations.");
    Map<String, LocationWeather> out = new LinkedHashMap<>();
    for (int i = 0; i < points.size(); i++) out.put(points.get(i).id(), parseLocation(points.get(i).id(), list.get(i), now));
    return out;
  }

  /** Fetches weather for every point in one Open-Meteo request. */
  public static Map<String, LocationWeather> fetch(List<Point> points) throws Exception {
    String body = Net.get(buildUrl(points), 12000);
    return parseResponse(points, Json.parse(body), System.currentTimeMillis());
  }

  public record Classified(String level, List<String> reasons) {}

  public static Classified classify(LocationWeather w) {
    double intensity = Math.max(w.rateMmHr(), w.next3hPeakMmHr());
    double day = w.past24hMm();
    List<String> reasons = new ArrayList<>();
    String[] level = {"none"};
    java.util.function.BiConsumer<String, String> raise = (to, why) -> {
      if (rank(to) > rank(level[0])) level[0] = to;
      reasons.add(why);
    };
    if (intensity >= 30) raise.accept("severe", "Very intense rain: " + f1(intensity) + " mm/hr");
    else if (intensity >= 15) raise.accept("warning", "Heavy rain: " + f1(intensity) + " mm/hr");
    else if (intensity >= 7.5) raise.accept("watch", "Moderate-to-heavy rain: " + f1(intensity) + " mm/hr");
    else if (intensity >= 2.5) raise.accept("advisory", "Rain: " + f1(intensity) + " mm/hr");
    if (day >= 115.6) raise.accept("severe", "Very heavy 24-hour total: " + f0(day) + " mm");
    else if (day >= 64.5) raise.accept("warning", "Heavy 24-hour total: " + f0(day) + " mm");
    else if (day >= 35) raise.accept("watch", "Large 24-hour total: " + f0(day) + " mm");
    else if (day >= 15.6) raise.accept("advisory", "Moderate 24-hour total: " + f0(day) + " mm");
    if (w.next6hMm() >= 20) raise.accept("watch", f0(w.next6hMm()) + " mm forecast in the next 6 hours");
    if (w.weatherCode() >= 95 && w.weatherCode() <= 99) raise.accept("watch", w.condition());
    if (w.gustKmph() != null && w.gustKmph() >= 60)
      raise.accept("watch", "Strong gusts up to " + w.gustKmph() + " km/h (tree-fall risk)");
    return new Classified(level[0], reasons);
  }

  public static String advice(String level) {
    return switch (level) {
      case "advisory" -> "Carry rain gear and expect slow traffic near low-lying junctions.";
      case "watch" -> "Avoid underpasses and lake-side roads. Keep drains near your home clear and check before travelling.";
      case "warning" -> "Avoid non-essential travel. Move vehicles and valuables off basement and ground level. Call BBMP 1533 for waterlogging.";
      case "severe" -> "Stay indoors and away from flooded roads and open drains. Do not drive through water. Call 112 in an emergency.";
      default -> "No rain-related action needed.";
    };
  }

  public static Alert buildAlert(LocationWeather w, String place, boolean lowLying) {
    Classified c = classify(w);
    List<String> reasons = new ArrayList<>(c.reasons());
    if (lowLying && rank(c.level()) >= rank("watch")) reasons.add("Low-lying, flood-prone location");
    return new Alert(w.id(), c.level(), label(c.level()) + " · " + place, reasons, advice(c.level()));
  }

  public static Demo.LiveRain liveRainAt(LocationWeather w, int minute) {
    int m = Math.max(0, Math.min(60, minute));
    double next = w.hourly().isEmpty() ? w.rateMmHr() : w.hourly().get(0).mm();
    double rate = w.rateMmHr() + (next - w.rateMmHr()) * m / 60;
    double acc = w.past3hMm() + (w.rateMmHr() + rate) / 2 * (m / 60.0);
    return new Demo.LiveRain(r1(rate), r1(acc));
  }

  public static boolean shouldNotify(String prevLevel, Long prevAt, String level, long now) {
    if (rank(level) < rank("watch")) return false;
    if (prevLevel == null) return true;
    if (rank(level) > rank(prevLevel)) return true;
    return rank(level) >= rank("warning") && now - prevAt >= 3 * 3600_000L;
  }

  public static String f1(double d) {
    return String.format(java.util.Locale.ROOT, "%.1f", d);
  }

  public static String f0(double d) {
    return String.format(java.util.Locale.ROOT, "%.0f", d);
  }
}
