package com.floodsense.ui;

import com.floodsense.core.Demo;
import java.util.List;
import javax.swing.JComponent;

/** City overview (components/views/OverviewView.tsx). */
public final class OverviewPage implements Shell.Page {
  final W.RiskMap map = new W.RiskMap(380, false);

  @Override
  public String key() {
    return "Overview";
  }

  @Override
  public String icon() {
    return "LayoutDashboard";
  }

  @Override
  public JComponent build() {
    List<Store.Ranked> list = Store.riskList();
    long high = list.stream().filter(z -> z.risk() >= 65).count();
    long watch = list.stream().filter(z -> z.risk() >= 35 && z.risk() < 65).count();
    Store.Ranked top = list.get(0);
    double rain = Store.displayRain();
    Demo.Scenario sc = Store.userScenario;
    String when = Store.live() ? T.t("right now") : sc.minute() == 0 ? T.t("now") : T.f("in {m} minutes", "m", sc.minute());
    String highText = high == 0 ? T.t("No high-risk locations") : high == 1 ? T.t("1 location at high risk") : T.f("{n} locations at high risk", "n", high);
    String headline = high + watch == 0 ? T.f("All {n} monitored locations are low risk {when}.", "n", Demo.ZONES.size(), "when", when)
        : watch > 0 ? T.f("{high} and {n} under watch {when}.", "high", highText, "n", watch, "when", when)
        : T.f("{high} {when}.", "high", highText, "when", when);
    String area = Store.area;

    Ui.Btn report = Ui.primary("Report a condition", "Plus", ReportDialog::open);
    report.disabled(Store.reportsLoading || !Store.reportError.isEmpty());
    Ui.Box page = Ui.col(20);
    page.add(W.pageHeader("City overview", "Flood exposure across sample Bengaluru locations, down to your route.",
        Ui.secondary("Export snapshot", "Download", W::exportSnapshot), report));

    // Headline + scenario.
    Ui.Box most = Ui.row(4, Ui.text("Most exposed:", Theme.font(14, 400), W.SLATE600),
        Ui.raw(T.t(top.zone().name()), Theme.font(14, 700), W.SLATE600), Ui.raw("(" + top.risk() + "/100).", Theme.font(14, 400), W.SLATE600),
        underline(W.link("See every location", null, () -> Shell.navigate("Risk explorer"))));
    page.add(Ui.panel(16, Ui.col(4,
        Ui.kicker(Store.live() ? T.f("Live inputs · average {mm} mm/h rainfall", "mm", W.f1(rain)) : T.f("Simulation · {mm} mm/h rainfall", "mm", W.f1(rain))),
        Ui.raw(headline, Theme.heading(20, 800), W.SLATE800).lh(1.35), most), W.scenarioControls(false)));

    String foot = Store.live() ? Store.liveSource().equals("open-meteo") ? "mm/h · average · Open-Meteo"
        : Store.liveSample ? "mm/h · average · sample data" : "mm/h · average of live readings" : "mm/h · scenario";
    page.add(Ui.grid(Ui.bp(2, 950, 4), 12,
        W.metric("TriangleAlert", T.t("High-risk locations"), W.pad2((int) high), T.t("Score 65 or more"), "red"),
        W.metric("Activity", T.t("Under watch"), W.pad2((int) watch), T.t("Score 35 to 64"), "amber"),
        W.metric("CloudRain", T.t("Rainfall"), W.f1(rain), T.t(foot), "blue"),
        W.metric("Users", T.t("Community reports"), W.pad2(Store.reports.size()), T.t("Unverified observations"), "green")));

    page.add(W.weatherPanel(area, Store::setArea));

    // Map + observations | assessment.
    Ui.Surface mapPanel = Ui.panel(0);
    mapPanel.pad(0);
    mapPanel.add(Ui.col(0, Ui.row(12, "start", "between", Ui.flex(Ui.col(4, Ui.text("Flood risk map", Theme.heading(14, 800), Theme::text),
        Ui.text("Select a marker to see why it scores that way", Theme.font(12, 400), W.SLATE600)), 1),
        W.link("Expand map", "ArrowUpRight", () -> Shell.navigate("Risk explorer")))).pad(20, 20, 16, 20));
    mapPanel.add(map.view(area, Store::setArea, null, null, true));
    clip(mapPanel);

    Ui.Surface obs = Ui.panel(0, W.heading(T.t("Recent observations"), T.t("Sample entries and community observations"),
        W.link("View all", "ArrowRight", () -> Shell.navigate("Community reports"))));
    if (Store.reports.isEmpty()) {
      obs.add(Ui.row(4, Ui.text("No observations yet.", Theme.font(14, 400), W.SLATE600),
          underline(W.link("Report a condition", null, ReportDialog::open))));
    } else {
      int i = 0;
      for (Store.Report r : Store.reports.subList(0, Math.min(3, Store.reports.size()))) {
        if (i++ > 0) obs.add(Ui.divider());
        obs.add(Ui.col(0, Ui.row(12, "start", "start", Ui.depth(r.cm()), Ui.flex(Ui.col(2, Ui.text(Demo.zone(r.zone()).name(), Theme.font(14, 700), Theme::text),
            Ui.raw(r.note(), Theme.font(12, 400), W.SLATE600).lines(2)), 1), Ui.raw(W.ago(r.timestamp()), Theme.font(12, 400), W.SLATE600))).pad(12, 0, 12, 0));
      }
    }

    page.add(Ui.grid(Ui.bp(1, 950, 2), 20, Ui.col(20, mapPanel, obs), Ui.col(0, assessment(area))));
    // Note: the web grid is 1.55fr / 1fr; set a span-based approximation below.
    Ui.Box two = (Ui.Box) page.getComponent(page.getComponentCount() - 1);
    two.setLayout(new Ratio(1.55, 1, 20, 950));

    // Most exposed.
    Ui.Box cards = Ui.grid(Ui.bp(1, 700, 3), 12);
    for (Store.Ranked z : list.subList(0, 3)) {
      Ui.Surface c = Ui.card(() -> null, W.BORDER, 12, 0, 12,
          Ui.rowBetween(8, Ui.text(z.zone().name(), Theme.font(14, 700), Theme::text), Ui.icon("ArrowUpRight", 15, W.SLATE500)),
          Ui.rowBetween(8, W.risk(z.risk()), Ui.row(0, "end", "start", Ui.raw(String.valueOf(z.risk()), Theme.heading(18, 800), Theme::text),
              Ui.raw("/100", Theme.font(12, 500), W.SLATE600))));
      c.pad(12, 16, 12, 16);
      Ui.hoverable(c);
      c.fill = () -> Ui.hover(c) ? Theme.ld(new java.awt.Color(239, 246, 255, 77), Theme.alpha(Theme.tw("blue-500"), 0.08)) : null;
      c.stroke = () -> Ui.hover(c) ? Theme.ld(Theme.tw("blue-300"), Theme.alpha(Theme.tw("blue-400"), 0.5)) : W.BORDER.get();
      Ui.onClick(c, () -> {
        Store.setArea(z.zone().id());
        Shell.navigate("Risk explorer");
      });
      cards.add(c);
    }
    page.add(Ui.panel(0, W.heading(T.t("Most exposed locations"), T.t("Rankings update with the rainfall shown above"),
        W.link("Explore all", "ArrowRight", () -> Shell.navigate("Risk explorer"))), cards));
    return page;
  }

  static Ui.Btn underline(Ui.Btn b) {
    b.putClientProperty("underline", true);
    return b;
  }

  /** Clips children (the map) to the panel's rounded corners. */
  static void clip(Ui.Surface s) {
    s.putClientProperty("clip", true);
  }

  static JComponent assessment(String area) {
    int risk = Store.risk(area);
    String level = Demo.severity(risk);
    Ui.Surface p = Ui.panel(0, Ui.text("Location assessment", Theme.heading(14, 800), Theme::text), Ui.gap(16),
        W.areaSelect(area, Store::setArea, false, null), Ui.gap(20));
    p.add(Ui.row(20, W.gauge(risk, 105), Ui.flex(Ui.col(0, Ui.align(W.risk(risk), "start"), Ui.gap(12),
        Ui.text(level.equals("high") ? "Potential flooding" : level.equals("watch") ? "Monitor conditions" : "Relatively stable", Theme.font(14, 700), W.SLATE800),
        Ui.gap(4), Ui.text(Store.live() ? "Calculated from live rainfall and reports." : "Calculated from the selected scenario.", Theme.font(12, 400), W.SLATE600).lh(1.6)), 1)));
    p.add(Ui.gap(20), Ui.divider(), Ui.gap(16));
    Ui.Box dl = Ui.col(8);
    if (Store.live()) {
      Demo.LiveRain lr = Store.liveRainFor(area);
      Store.ZoneRain zr = Store.liveRain.get(area);
      Ui.Box dd = Ui.col(0, Ui.align(Ui.raw(lr != null ? W.f1(lr.rateMmHr()) + " mm/h" : zr != null && zr.rainfall() != null ? W.f1(zr.rainfall()) + " mm/h"
          : T.t("Unavailable"), Theme.font(14, 700), Theme::text), "end"));
      if (lr != null)
        dd.add(Ui.raw(T.t("Open-Meteo at this location") + " · " + T.f("{mm} mm in past 3 h", "mm", W.f1(lr.accumulatedMm())), Theme.font(12, 400), W.SLATE600).right());
      else if (zr != null && !zr.from().isEmpty())
        dd.add(Ui.raw(zr.km() < 1 ? T.f("{place} reading", "place", T.t(zr.from())) : T.f("Nearest reading: {place}, {km} km", "place", T.t(zr.from()), "km", Math.round(zr.km())),
            Theme.font(12, 400), W.SLATE600).right());
      dl.add(Ui.row(12, "start", "between", Ui.text("Rainfall used", Theme.font(14, 400), W.SLATE600), Ui.flex(dd, 1)));
    }
    List<Store.Report> reps = Store.scoreReports();
    dl.add(dt("Ground elevation", T.t(Demo.zone(area).ground())),
        dt("Reported drain blockage", T.t(reps.stream().anyMatch(r -> r.zone().equals(area) && r.blocked()) ? "Yes" : "None flagged")),
        dt("Area reports", String.valueOf(reps.stream().filter(r -> r.zone().equals(area)).count())));
    p.add(dl, Ui.gap(20), W.explanation(area));
    return Ui.col(0, p);
  }

  static JComponent dt(String label, String value) {
    return Ui.rowBetween(12, Ui.text(label, Theme.font(14, 400), W.SLATE600), Ui.raw(value, Theme.font(14, 700), Theme::text));
  }

  /** Two columns in a fixed ratio above a breakpoint, stacked below it. */
  static class Ratio extends Ui.Lay {
    final double a, b;
    final int gap, breakpoint;

    Ratio(double a, double b, int gap, int breakpoint) {
      this.a = a;
      this.b = b;
      this.gap = gap;
      this.breakpoint = breakpoint;
    }

    int[] widths(int w) {
      int first = (int) Math.round((w - gap) * a / (a + b));
      return new int[] {first, w - gap - first};
    }

    @Override
    public int heightFor(java.awt.Container c, int w) {
      List<java.awt.Component> ks = kids(c);
      if (w < breakpoint) {
        int t = 0;
        for (java.awt.Component k : ks) t += Ui.h(k, w) + gap;
        return Math.max(0, t - gap);
      }
      int[] ws = widths(w);
      int m = 0;
      for (int i = 0; i < ks.size() && i < 2; i++) m = Math.max(m, Ui.h(ks.get(i), ws[i]));
      return m;
    }

    @Override
    public int prefWidth(java.awt.Container c) {
      return 400;
    }

    @Override
    public void layoutContainer(java.awt.Container c) {
      java.awt.Insets in = c.getInsets();
      int w = c.getWidth() - in.left - in.right;
      List<java.awt.Component> ks = kids(c);
      if (w < breakpoint) {
        int y = in.top;
        for (java.awt.Component k : ks) {
          int h = Ui.h(k, w);
          k.setBounds(in.left, y, w, h);
          y += h + gap;
        }
        return;
      }
      int[] ws = widths(w);
      int x = in.left;
      for (int i = 0; i < ks.size() && i < 2; i++) {
        ks.get(i).setBounds(x, in.top, ws[i], Ui.h(ks.get(i), ws[i]));
        x += ws[i] + gap;
      }
    }
  }
}
