package com.floodsense.core;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Shared HTTP client for public providers (Open-Meteo, OSRM, Nominatim, map tiles). */
public final class Net {
  private Net() {}

  /** Generic client name, as required by the OpenStreetMap tile and Nominatim policies. */
  public static final String USER_AGENT = "FloodSense-Desktop/1.1 (student prototype)";

  public static final HttpClient CLIENT = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(8))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  public static String get(String url, int timeoutMs) throws Exception {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofMillis(timeoutMs))
        .header("User-Agent", USER_AGENT)
        .header("Accept", "application/json")
        .GET()
        .build();
    HttpResponse<String> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() / 100 != 2) throw new java.io.IOException("HTTP " + res.statusCode());
    return res.body();
  }

  public static byte[] getBytes(String url, int timeoutMs) throws Exception {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofMillis(timeoutMs))
        .header("User-Agent", USER_AGENT)
        .GET()
        .build();
    HttpResponse<byte[]> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() / 100 != 2) throw new java.io.IOException("HTTP " + res.statusCode());
    return res.body();
  }
}
