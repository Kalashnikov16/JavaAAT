package com.floodsense.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON reader/writer so the app has no third-party dependencies.
 * Objects become LinkedHashMap, arrays ArrayList, numbers Double.
 */
public final class Json {
  private final String s;
  private int i;

  private Json(String s) {
    this.s = s;
  }

  public static Object parse(String text) {
    Json p = new Json(text);
    p.ws();
    Object v = p.value();
    p.ws();
    if (p.i != p.s.length()) throw new IllegalArgumentException("Trailing data at " + p.i);
    return v;
  }

  @SuppressWarnings("unchecked")
  public static Map<String, Object> obj(Object o) {
    return o instanceof Map ? (Map<String, Object>) o : null;
  }

  @SuppressWarnings("unchecked")
  public static List<Object> arr(Object o) {
    return o instanceof List ? (List<Object>) o : null;
  }

  public static Double num(Object o) {
    return o instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
  }

  public static String str(Object o) {
    return o instanceof String x ? x : null;
  }

  /** Walks a path of keys / indexes: get(root, "a", 0, "b"). */
  public static Object get(Object root, Object... path) {
    Object cur = root;
    for (Object k : path) {
      if (cur == null) return null;
      if (k instanceof Integer idx) {
        List<Object> l = arr(cur);
        cur = l != null && idx >= 0 && idx < l.size() ? l.get(idx) : null;
      } else {
        Map<String, Object> m = obj(cur);
        cur = m != null ? m.get(String.valueOf(k)) : null;
      }
    }
    return cur;
  }

  private void ws() {
    while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
  }

  private Object value() {
    if (i >= s.length()) throw new IllegalArgumentException("Unexpected end");
    char c = s.charAt(i);
    switch (c) {
      case '{':
        return object();
      case '[':
        return array();
      case '"':
        return string();
      case 't':
        expect("true");
        return Boolean.TRUE;
      case 'f':
        expect("false");
        return Boolean.FALSE;
      case 'n':
        expect("null");
        return null;
      default:
        return number();
    }
  }

  private void expect(String word) {
    if (!s.startsWith(word, i)) throw new IllegalArgumentException("Bad token at " + i);
    i += word.length();
  }

  private Map<String, Object> object() {
    Map<String, Object> m = new LinkedHashMap<>();
    i++;
    ws();
    if (s.charAt(i) == '}') {
      i++;
      return m;
    }
    while (true) {
      ws();
      String k = string();
      ws();
      if (s.charAt(i++) != ':') throw new IllegalArgumentException("Expected : at " + i);
      ws();
      m.put(k, value());
      ws();
      char c = s.charAt(i++);
      if (c == '}') return m;
      if (c != ',') throw new IllegalArgumentException("Expected , at " + i);
    }
  }

  private List<Object> array() {
    List<Object> l = new ArrayList<>();
    i++;
    ws();
    if (s.charAt(i) == ']') {
      i++;
      return l;
    }
    while (true) {
      ws();
      l.add(value());
      ws();
      char c = s.charAt(i++);
      if (c == ']') return l;
      if (c != ',') throw new IllegalArgumentException("Expected , at " + i);
    }
  }

  private String string() {
    if (s.charAt(i) != '"') throw new IllegalArgumentException("Expected string at " + i);
    i++;
    StringBuilder b = new StringBuilder();
    while (true) {
      char c = s.charAt(i++);
      if (c == '"') return b.toString();
      if (c == '\\') {
        char e = s.charAt(i++);
        switch (e) {
          case 'n' -> b.append('\n');
          case 't' -> b.append('\t');
          case 'r' -> b.append('\r');
          case 'b' -> b.append('\b');
          case 'f' -> b.append('\f');
          case 'u' -> {
            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
            i += 4;
          }
          default -> b.append(e);
        }
      } else b.append(c);
    }
  }

  private Double number() {
    int start = i;
    while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
    if (start == i) throw new IllegalArgumentException("Bad value at " + i);
    return Double.parseDouble(s.substring(start, i));
  }

  // ---------- writing ----------

  public static String write(Object o) {
    StringBuilder b = new StringBuilder();
    write(b, o, -1, 0);
    return b.toString();
  }

  public static String pretty(Object o) {
    StringBuilder b = new StringBuilder();
    write(b, o, 2, 0);
    return b.toString();
  }

  private static void nl(StringBuilder b, int indent, int depth) {
    if (indent < 0) return;
    b.append('\n');
    b.append(" ".repeat(indent * depth));
  }

  private static void write(StringBuilder b, Object o, int indent, int depth) {
    if (o == null) b.append("null");
    else if (o instanceof String x) quote(b, x);
    else if (o instanceof Boolean) b.append(o);
    else if (o instanceof Number n) {
      double d = n.doubleValue();
      if (!Double.isFinite(d)) b.append("null");
      else if (d == Math.rint(d) && Math.abs(d) < 1e15) b.append((long) d);
      else b.append(d);
    } else if (o instanceof Map<?, ?> m) {
      b.append('{');
      boolean first = true;
      for (Map.Entry<?, ?> e : m.entrySet()) {
        if (!first) b.append(',');
        first = false;
        nl(b, indent, depth + 1);
        quote(b, String.valueOf(e.getKey()));
        b.append(indent < 0 ? ":" : ": ");
        write(b, e.getValue(), indent, depth + 1);
      }
      if (!m.isEmpty()) nl(b, indent, depth);
      b.append('}');
    } else if (o instanceof Iterable<?> it) {
      b.append('[');
      boolean first = true;
      for (Object x : it) {
        if (!first) b.append(',');
        first = false;
        nl(b, indent, depth + 1);
        write(b, x, indent, depth + 1);
      }
      if (!first) nl(b, indent, depth);
      b.append(']');
    } else quote(b, o.toString());
  }

  private static void quote(StringBuilder b, String x) {
    b.append('"');
    for (int k = 0; k < x.length(); k++) {
      char c = x.charAt(k);
      switch (c) {
        case '"' -> b.append("\\\"");
        case '\\' -> b.append("\\\\");
        case '\n' -> b.append("\\n");
        case '\r' -> b.append("\\r");
        case '\t' -> b.append("\\t");
        default -> {
          if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
          else b.append(c);
        }
      }
    }
    b.append('"');
  }

  /** Small builder: Json.map("a", 1, "b", "x"). */
  public static Map<String, Object> map(Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int k = 0; k + 1 < kv.length; k += 2) m.put(String.valueOf(kv[k]), kv[k + 1]);
    return m;
  }
}
