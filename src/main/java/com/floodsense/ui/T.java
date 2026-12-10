package com.floodsense.ui;

import com.floodsense.core.Json;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Translations (same message catalogue as the web app: the English text is the key). */
public final class T {
  private T() {}

  public static String lang = "en";
  private static final Map<String, Map<String, Object>> CATALOGUES = new HashMap<>();
  private static List<Object[]> templates;

  private static Map<String, Object> catalogue(String l) {
    return CATALOGUES.computeIfAbsent(l, k -> {
      try (InputStream in = T.class.getResourceAsStream("/com/floodsense/i18n/" + k + ".json")) {
        return in == null ? new HashMap<>() : Json.obj(Json.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
      } catch (Exception e) {
        return new HashMap<>();
      }
    });
  }

  /** Translate an English UI string. Dynamic strings are matched against templates. */
  public static String t(String en) {
    if (en == null || lang.equals("en") || en.isEmpty()) return en;
    Map<String, Object> c = catalogue(lang);
    Object hit = c.get(en);
    if (hit instanceof String s) return s;
    for (Object[] tpl : templates()) {
      Matcher m = ((Pattern) tpl[1]).matcher(en);
      if (m.matches()) {
        Object tr = c.get((String) tpl[0]);
        if (!(tr instanceof String out)) break;
        @SuppressWarnings("unchecked")
        List<String> names = (List<String>) tpl[2];
        for (int i = 0; i < names.size(); i++) out = out.replace("{" + names.get(i) + "}", t(m.group(i + 1)));
        return out;
      }
    }
    return en;
  }

  /** Format a template: f("Updated {time}", "time", "10:30"). The template itself is translated. */
  public static String f(String template, Object... kv) {
    String out = lang.equals("en") ? template : t(template);
    for (int i = 0; i + 1 < kv.length; i += 2) out = out.replace("{" + kv[i] + "}", String.valueOf(kv[i + 1]));
    return out;
  }

  private static synchronized List<Object[]> templates() {
    if (templates != null) return templates;
    templates = new ArrayList<>();
    try (InputStream in = T.class.getResourceAsStream("/com/floodsense/i18n/templates.json")) {
      for (Object o : Json.arr(Json.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)))) {
        String tpl = (String) o;
        List<String> names = new ArrayList<>();
        StringBuilder re = new StringBuilder();
        Matcher m = Pattern.compile("\\{(\\w+)\\}").matcher(tpl);
        int last = 0;
        while (m.find()) {
          re.append(Pattern.quote(tpl.substring(last, m.start()))).append("(.+?)");
          names.add(m.group(1));
          last = m.end();
        }
        re.append(Pattern.quote(tpl.substring(last)));
        templates.add(new Object[] {tpl, Pattern.compile(re.toString(), Pattern.DOTALL), names});
      }
    } catch (Exception ignored) {
      // no templates
    }
    return templates;
  }
}
