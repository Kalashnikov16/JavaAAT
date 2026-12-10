package com.floodsense.ui;

import com.floodsense.core.Demo;
import com.floodsense.core.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;

/** City operations (components/views/OperationsView.tsx). */
public final class OperationsPage implements Shell.Page {
  boolean devOpen;

  @Override
  public String key() {
    return "City operations";
  }

  @Override
  public String icon() {
    return "Activity";
  }

  void toggle(String id, String name) {
    boolean was = Store.assigned.contains(id);
    Runnable flip = () -> {
      if (!Store.assigned.remove(id)) Store.assigned.add(id);
      Store.changed();
    };
    flip.run();
    Store.notify(was ? T.f("Demo team recalled from {place}.", "place", T.t(name))
        : T.f("Demo team assigned to {place}. No real team was dispatched.", "place", T.t(name)), T.t("Undo"), flip);
  }

  @Override
  public JComponent build() {
    List<Store.Ranked> list = Store.riskList();
    List<Store.Report> reps = Store.scoreReports();
    long attention = list.stream().filter(z -> z.risk() >= 35).count();
    Ui.Box page = Ui.col(20);
    page.add(W.pageHeader("City operations", "A conceptual workspace for planning response coordination. No real dispatch.",
        Ui.secondary("Export snapshot", "Download", W::exportSnapshot)));
    page.add(Ui.grid(Ui.bp(2, 950, 4), 12, W.metric("MapPin", T.t("Monitored locations"), String.valueOf(Demo.ZONES.size()), T.t("Sample Bengaluru corridors"), "blue"),
        W.metric("TriangleAlert", T.t("Need attention"), String.valueOf(attention), T.t("Score 35 or more"), "amber"),
        W.metric("ShieldCheck", T.t("Demo teams assigned"), String.valueOf(Store.assigned.size()), T.t("Local UI state only"), "green"),
        W.metric("FileText", T.t("Incident reports"), String.valueOf(reps.size()), T.t("Community observations"), "blue")));
    List<JComponent[]> rows = new ArrayList<>();
    for (Store.Ranked z : list) {
      String id = z.zone().id();
      boolean on = Store.assigned.contains(id);
      Ui.Btn act = Ui.btn(on ? "Recall team" : "Assign demo team", null, Ui.Kind.GHOST, () -> toggle(id, z.zone().name()));
      act.customText = on ? W.SLATE700 : W.BLUE700;
      act.customFill = () -> Ui.hover(act) ? on ? Theme.ld("#f1f5f9", "#1b2c46") : Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.12)) : null;
      boolean blocked = reps.stream().anyMatch(r -> r.zone().equals(id) && r.blocked());
      rows.add(new JComponent[] {Ui.text(z.zone().name(), Theme.font(14, 700), Theme::text), Ui.align(W.risk(z.risk()), "start"),
        Ui.text(blocked ? "Blockage reported" : "None flagged", Theme.font(14, 400), Theme::text),
        Ui.text(on ? "Demo team assigned" : "Unassigned", Theme.font(14, 400), Theme::text), Ui.align(act, "start")});
    }
    Ui.Surface reg = Ui.panel(0);
    reg.pad(0);
    reg.add(Ui.col(0, W.heading(T.t("Operational zone register"), T.t("Response status is separate from modelled flood exposure"), null)).pad(20, 20, 4, 20));
    reg.add(W.table(new String[] {T.t("Zone"), T.t("Risk level"), T.t("Drain status"), T.t("Response status"), T.t("Action")}, new double[] {1.2, 1, 1, 1, 1},
        rows, null, null, 20));
    OverviewPage.clip(reg);
    page.add(reg);

    Ui.Surface dev = Ui.panel(0);
    dev.pad(0);
    Ui.Box head = Ui.row(8, Ui.icon("Code2", 17, W.SLATE600), Ui.text("Developer preview: example API response", Theme.font(14, 700), W.SLATE800));
    Ui.Box headWrap = Ui.col(0, head).pad(20);
    Ui.onClick(headWrap, () -> {
      devOpen = !devOpen;
      Shell.rebuild();
    });
    dev.add(headWrap);
    if (devOpen) {
      List<Object> avoid = new ArrayList<>();
      for (Store.Ranked z : list)
        if (z.risk() >= 35)
          avoid.add(Json.map("zone_id", z.zone().id(), "latitude", z.zone().lat(), "longitude", z.zone().lng(), "risk", z.risk(), "level", Demo.severity(z.risk())));
      List<Object> blockedRoads = new ArrayList<>();
      for (String[] r : Demo.ROADS) if (Math.max(Store.risk(r[1]), Store.risk(r[2])) >= 65) blockedRoads.add(r[0]);
      Map<String, Object> ex = Json.map("mode", Store.live() ? "live-inputs" : "simulation", "forecast_minutes", Store.live() ? 0 : Store.userScenario.minute(),
          "rain_mm_hr", Math.round(Store.displayRain() * 10) / 10.0, "avoid_zones", avoid, "blocked_roads", blockedRoads);
      Ui.Surface pre = Ui.card(() -> Theme.hex("#132238"), null, 12, 20, 0,
          new Ui.Text(Json.pretty(ex), new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12), () -> Theme.tw("sky-200")).lh(2));
      dev.add(Ui.col(12, pre, Ui.text("Frontend-only example of a future contract. No endpoint is called.", Theme.font(12, 400), W.SLATE600)).pad(0, 20, 20, 20));
    }
    page.add(dev);
    return page;
  }
}
