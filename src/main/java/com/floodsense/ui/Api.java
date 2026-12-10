package com.floodsense.ui;

import com.floodsense.core.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.SwingUtilities;

/** REST client for the embedded Java backend (the desktop equivalent of the web app's fetch calls). */
public final class Api {
  private Api() {}

  public static String base = "http://127.0.0.1:5057/api";
  public static String token;
  public static Map<String, Object> user;
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
  static final ExecutorService POOL = Executors.newFixedThreadPool(6, r -> {
    Thread t = new Thread(r, "api");
    t.setDaemon(true);
    return t;
  });

  public static final class ApiException extends Exception {
    public final int status;

    ApiException(int status, String message) {
      super(message);
      this.status = status;
    }
  }

  public static Object call(String method, String path, Object body) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20))
        .header("Accept", "application/json");
    if (token != null) b.header("Authorization", "Bearer " + token);
    if (body != null) {
      b.header("Content-Type", "application/json");
      b.method(method, HttpRequest.BodyPublishers.ofString(Json.write(body)));
    } else b.method(method, method.equals("GET") ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(""));
    HttpResponse<String> res;
    try {
      res = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    } catch (Exception e) {
      throw new ApiException(0, "The FloodSense service is not responding. Retry in a moment.");
    }
    Object parsed = res.body() == null || res.body().isBlank() ? null : Json.parse(res.body());
    if (res.statusCode() >= 400) {
      String msg = Json.str(Json.get(parsed, "message"));
      if (res.statusCode() == 401 && token != null) {
        token = null;
        user = null;
      }
      throw new ApiException(res.statusCode(), msg == null ? "Request failed (" + res.statusCode() + ")" : msg);
    }
    return parsed;
  }

  public static Object get(String path) throws Exception {
    return call("GET", path, null);
  }

  public static Object post(String path, Object body) throws Exception {
    return call("POST", path, body);
  }

  /** Background work with the result delivered on the Swing thread. */
  public interface Work<T> {
    T run() throws Exception;
  }

  public static <T> void async(Work<T> work, Consumer<T> ok, Consumer<Exception> fail) {
    POOL.submit(() -> {
      try {
        T v = work.run();
        SwingUtilities.invokeLater(() -> {
          if (ok != null) ok.accept(v);
        });
      } catch (Exception e) {
        SwingUtilities.invokeLater(() -> {
          if (fail != null) fail.accept(e);
        });
      }
    });
  }

  public static <T, R> Function<T, R> id(Function<T, R> f) {
    return f;
  }
}
