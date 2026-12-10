package com.floodsense.server;

import com.floodsense.core.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * A small embedded document database (replaces MongoDB). Collections of JSON documents are kept
 * in memory and written atomically to one file after every change, so data survives restarts.
 */
public final class Database {
  private final Path file;
  private final Map<String, List<Map<String, Object>>> collections = new LinkedHashMap<>();

  public Database(Path file) {
    this.file = file;
    load();
  }

  public Path file() {
    return file;
  }

  private synchronized void load() {
    try {
      if (Files.exists(file)) {
        Map<String, Object> root = Json.obj(Json.parse(Files.readString(file, StandardCharsets.UTF_8)));
        if (root != null)
          for (Map.Entry<String, Object> e : root.entrySet()) {
            List<Map<String, Object>> docs = new ArrayList<>();
            List<Object> raw = Json.arr(e.getValue());
            if (raw != null) for (Object o : raw) if (Json.obj(o) != null) docs.add(Json.obj(o));
            collections.put(e.getKey(), docs);
          }
      }
    } catch (Exception e) {
      // A corrupt file is kept aside and a fresh database is started.
      try {
        Files.move(file, file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis()));
      } catch (IOException ignored) {
        // ignore
      }
      collections.clear();
    }
  }

  private synchronized void save() {
    try {
      Files.createDirectories(file.getParent());
      Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
      Files.writeString(tmp, Json.write(collections), StandardCharsets.UTF_8);
      Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      System.err.println("[Database] Could not save: " + e.getMessage());
    }
  }

  private List<Map<String, Object>> col(String name) {
    return collections.computeIfAbsent(name, k -> new ArrayList<>());
  }

  public static String newId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
  }

  public synchronized Map<String, Object> insert(String collection, Map<String, Object> doc) {
    Map<String, Object> d = new LinkedHashMap<>(doc);
    d.putIfAbsent("_id", newId());
    String now = java.time.Instant.now().toString();
    d.putIfAbsent("createdAt", now);
    d.put("updatedAt", now);
    col(collection).add(d);
    save();
    return copy(d);
  }

  public synchronized List<Map<String, Object>> find(String collection, Predicate<Map<String, Object>> filter) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Map<String, Object> d : col(collection)) if (filter.test(d)) out.add(copy(d));
    return out;
  }

  public synchronized Map<String, Object> findOne(String collection, Predicate<Map<String, Object>> filter) {
    for (Map<String, Object> d : col(collection)) if (filter.test(d)) return copy(d);
    return null;
  }

  public Map<String, Object> byId(String collection, String id) {
    return findOne(collection, d -> id != null && id.equals(d.get("_id")));
  }

  /** Applies `changes` to the first matching document; returns the updated copy or null. */
  public synchronized Map<String, Object> update(String collection, Predicate<Map<String, Object>> filter, Map<String, Object> changes) {
    for (Map<String, Object> d : col(collection))
      if (filter.test(d)) {
        for (Map.Entry<String, Object> e : changes.entrySet()) {
          if (e.getValue() == REMOVE) d.remove(e.getKey());
          else d.put(e.getKey(), e.getValue());
        }
        d.put("updatedAt", java.time.Instant.now().toString());
        save();
        return copy(d);
      }
    return null;
  }

  public synchronized int remove(String collection, Predicate<Map<String, Object>> filter) {
    List<Map<String, Object>> c = col(collection);
    int before = c.size();
    c.removeIf(filter);
    if (c.size() != before) save();
    return before - c.size();
  }

  public synchronized int count(String collection, Predicate<Map<String, Object>> filter) {
    int n = 0;
    for (Map<String, Object> d : col(collection)) if (filter.test(d)) n++;
    return n;
  }

  /** Marker value: update() removes the field. */
  public static final Object REMOVE = new Object();

  @SuppressWarnings("unchecked")
  private static Map<String, Object> copy(Map<String, Object> d) {
    return (Map<String, Object>) Json.parse(Json.write(d));
  }
}
