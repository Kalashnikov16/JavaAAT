package com.floodsense.ui;

import com.floodsense.core.Demo;
import com.floodsense.core.Nav;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;

/** Route intelligence (components/views/RoutesView.tsx). */
public final class RoutesPage implements Shell.Page {
  String from = "hebbal", to = "bellandur";
  boolean scenarioOpen, howOpen;
  final W.RiskMap map = new W.RiskMap(600, false);
  final Map<String, Object> roads = new HashMap<>();
  final java.util.Set<String> loading = new java.util.HashSet<>();
  static final Object NONE = new Object();

  @Override
  public String key() {
    return "Route intelligence";
  }

  @Override
  public String icon() {
    return "Route";
  }

  Nav.Route road(List<String> path) {
    String k = String.join(",", path);
    Object v = roads.get(k);
    if (v == null && loading.add(k)) {
      List<Nav.LatLng> pts = new ArrayList<>();
      for (String id : path) pts.add(new Nav.LatLng(Demo.zone(id).lat(), Demo.zone(id).lng()));
      Api.async(() -> {
        Nav.Route r = Nav.roadRoute(pts);
        return r == null ? NONE : r;
      }, r -> {
        roads.put(k, r);
        loading.remove(k);
        if (Shell.current == this) Shell.queueRebuild();
      }, e -> loading.remove(k));
    }
    return v instanceof Nav.Route r ? r : null;
  }

  boolean pending(List<String> path) {
    return !roads.containsKey(String.join(",", path));
  }

  static List<double[]> straight(List<String> ids) {
    List<double[]> out = new ArrayList<>();
    for (String id : ids) out.add(new double[] {Demo.zone(id).lat(), Demo.zone(id).lng()});
    return out;
  }

  @Override
  public JComponent build() {
    map.map.setHeight(Math.min((int) (Shell.frame.getHeight() * 0.7), 600));
    List<String> normal = Demo.findRoute(from, to, false, Store::risk), safer = Demo.findRoute(from, to, true, Store::risk);
    boolean same = normal.equals(safer);
    Ui.Box page = Ui.col(0);
    page.add(W.pageHeader("Route intelligence", "Compare example paths across the demo road network using modelled flood exposure."));

    Ui.IconBtn swap = new Ui.IconBtn("ArrowDownUp", 44, 16, () -> {
      String f = from;
      from = to;
      to = f;
      Shell.rebuild();
    }).radius(22);
    swap.fill = Theme::secondary;
    swap.stroke = Theme::fieldBorder;
    Ui.Surface plan = Ui.panel(16, W.heading(T.t("Plan a journey"), T.t("Locations in the six-zone demo network"), null),
        Ui.labelled("Start", W.areaSelect(from, v -> {
          from = v;
          Shell.rebuild();
        }, false, to), null), Ui.align(swap, "center"), Ui.labelled("Destination", W.areaSelect(to, v -> {
          to = v;
          Shell.rebuild();
        }, false, from), null));
    if (!Store.live()) {
      Ui.Box head = Ui.row(6, Ui.icon(scenarioOpen ? "ChevronDown" : "ChevronRight", 14, W.SLATE700), Ui.text("Change rainfall scenario", Theme.font(14, 600), W.SLATE700));
      head.setPreferredSize(new java.awt.Dimension(10, 44));
      Ui.onClick(head, () -> {
        scenarioOpen = !scenarioOpen;
        Shell.rebuild();
      });
      Ui.Surface d = Ui.card(() -> null, W.BORDER, 12, 12, 0, head);
      if (scenarioOpen) d.add(Ui.gap(12), W.scenarioControls(true));
      plan.add(d);
    }

    Ui.Surface cmp = Ui.panel(0, W.heading(T.t(same ? "Route" : "Route comparison"), T.t("Relative estimates, not real travel times"), null));
    if (same) cmp.add(Ui.text("Both models pick the same path: the demo network has no lower-exposure detour for this trip.", Theme.font(14, 400), W.SLATE700), Ui.gap(12));
    Object[][] cards = same ? new Object[][] {{"Recommended network path", safer, false}} : new Object[][] {{"Flood-aware path", safer, false}, {"Shortest path", normal, true}};
    for (Object[] c : cards) {
      @SuppressWarnings("unchecked")
      List<String> path = (List<String>) c[1];
      boolean dashed = (Boolean) c[2];
      Ui.Surface card = Ui.card(dashed ? () -> null : () -> Theme.ld(new Color(239, 246, 255, 102), Theme.alpha(Theme.tw("blue-500"), 0.08)),
          dashed ? W.BORDER : () -> Theme.ld(Theme.tw("blue-200"), Theme.alpha(Theme.tw("blue-400"), 0.3)), 12, 16, 0);
      card.add(Ui.rowBetween(12, Ui.text((String) c[0], Theme.font(14, 700), Theme::text),
          Ui.row(4, "end", "start", Ui.raw(String.valueOf(Demo.routeEstimate(path, Store::risk)), Theme.heading(18, 800), Theme::text),
              Ui.raw(T.t("min") + "*", Theme.font(12, 500), W.SLATE600))));
      card.add(Ui.gap(12), stops(path, dashed));
      Nav.Route r = road(path);
      card.add(Ui.gap(8), pending(path) ? Ui.text("Loading road distance…", Theme.font(12, 400), W.SLATE600)
          : r == null ? Ui.text("Road distance unavailable; the map shows straight lines between stops.", Theme.font(12, 400), W.SLATE600)
          : Ui.raw(T.t("By road:") + " " + W.f1(r.km()) + " km · " + T.f("about {m} min without traffic", "m", Math.round(r.minutes())), Theme.font(12, 400), W.SLATE700));
      int worst = 0;
      long highs = 0;
      for (String id : path) {
        worst = Math.max(worst, Store.risk(id));
        if (Store.risk(id) >= 65) highs++;
      }
      card.add(Ui.gap(12), Ui.raw(T.f("Peak exposure {n}/100", "n", worst) + " · " + (highs == 1 ? T.t("1 high-risk stop") : T.f("{n} high-risk stops", "n", highs)),
          Theme.font(12, 400), W.SLATE600));
      cmp.add(card, Ui.gap(12));
    }
    Ui.Box how = Ui.row(6, Ui.icon(howOpen ? "ChevronDown" : "ChevronRight", 13, W.SLATE700), Ui.text("How routes are compared", Theme.font(12, 600), W.SLATE700));
    how.setPreferredSize(new java.awt.Dimension(10, 44));
    Ui.onClick(how, () -> {
      howOpen = !howOpen;
      Shell.rebuild();
    });
    cmp.add(how);
    if (howOpen)
      cmp.add(Ui.text("Each connection costs its straight-line distance. The flood-aware model adds 70% of the distance for watch-level locations and 500 cost units for high-risk locations, so it avoids them where the graph allows. Start and destination can still be high risk.",
          Theme.font(12, 400), W.SLATE600).lh(1.65));
    cmp.add(Ui.gap(8), Ui.rowTop(8, Ui.col(0, Ui.gap(2), Ui.icon("Info", 14, W.SLATE600)), Ui.flex(Ui.raw("*" + T.t(
        "Minutes are a synthetic relative estimate over an illustrative six-zone graph. Road lines and distances come from the public OSRM router using OpenStreetMap data (only the demo locations are sent). Do not use for navigation or emergency decisions."),
        Theme.font(12, 400), W.SLATE600).lh(1.5), 1)));

    Nav.Route rs = road(safer), ru = same ? null : road(normal);
    List<double[]> saferCoords = rs != null ? rs.coords() : straight(safer);
    List<double[]> usualCoords = same ? null : ru != null ? ru.coords() : straight(normal);
    Ui.Surface mp = Ui.panel(0);
    mp.pad(0);
    mp.add(Ui.col(0, W.heading(T.t("Route map"), T.t(same ? "Blue line: recommended path" : "Blue line: flood-aware path · dashed grey: shortest path"), null)).pad(20, 20, 0, 20));
    mp.add(map.view(null, null, usualCoords, saferCoords, false));
    OverviewPage.clip(mp);

    Ui.Box two = new Ui.Box(new OverviewPage.Ratio(0.85, 1.4, 20, 950));
    two.add(Ui.col(20, plan, cmp), Ui.col(0, mp));
    page.add(two);
    return page;
  }

  static JComponent stops(List<String> path, boolean dashed) {
    Ui.Box list = Ui.col(0);
    for (int i = 0; i < path.size(); i++) {
      String id = path.get(i);
      boolean last = i == path.size() - 1;
      final int n = i + 1;
      JComponent num = new JComponent() {
        @Override
        protected void paintComponent(Graphics g0) {
          Graphics2D g = (Graphics2D) g0.create();
          Ui.antialias(g);
          if (!last) {
            g.setColor(dashed ? Theme.tw("slate-400") : Theme.tw("blue-500"));
            g.setStroke(dashed ? new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] {4, 4}, 0) : new BasicStroke(2));
            g.drawLine(12, 24, 12, getHeight() + 2);
          }
          g.setColor(dashed ? Theme.ld("#e2e8f0", "#334155") : Theme.tw("blue-600"));
          g.fillOval(0, 0, 24, 24);
          g.setFont(Theme.font(12, 700));
          g.setColor(dashed ? Theme.ld("#1e293b", "#e2e8f0") : Color.WHITE);
          String s = String.valueOf(n);
          g.drawString(s, 12 - g.getFontMetrics().stringWidth(s) / 2, 16);
          g.dispose();
        }
      };
      num.setPreferredSize(new java.awt.Dimension(24, 24));
      Ui.Box row = new Ui.Box(new Ui.Row(12, "stretch", "start")).with(num,
          Ui.flex(Ui.col(0, Ui.rowBetween(8, Ui.text(Demo.zone(id).name(), Theme.font(14, 600), Theme::text), W.risk(Store.risk(id)))).pad(0, 0, last ? 0 : 12, 0), 1));
      list.add(row);
    }
    return list;
  }
}
