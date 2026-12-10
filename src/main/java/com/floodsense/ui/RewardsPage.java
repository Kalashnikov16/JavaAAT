package com.floodsense.ui;

import com.floodsense.core.Json;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JComponent;

/** Rewards (components/views/RewardsView.tsx). */
public final class RewardsPage implements Shell.Page {
  String state = "loading", error = "", busy = "";
  Map<String, Object> data;

  @Override
  public String key() {
    return "Rewards";
  }

  @Override
  public String icon() {
    return "Gift";
  }

  @Override
  public void shown() {
    load();
  }

  void load() {
    if (Api.token == null) {
      state = "signed-out";
      Shell.queueRebuild();
      return;
    }
    Api.async(() -> Api.get("/rewards"), d -> {
      data = Json.obj(d);
      state = "ready";
      Shell.queueRebuild();
    }, e -> {
      if (e instanceof Api.ApiException a && a.status == 401) state = "signed-out";
      else {
        error = e.getMessage() == null ? "Rewards are unavailable right now." : e.getMessage();
        state = "error";
      }
      Shell.queueRebuild();
    });
  }

  static String rupees(Object n) {
    Double d = Json.num(n);
    return "₹" + java.text.NumberFormat.getIntegerInstance(new java.util.Locale("en", "IN")).format(d == null ? 0 : Math.round(d));
  }

  static int i(Object o) {
    Double d = Json.num(o);
    return d == null ? 0 : d.intValue();
  }

  static Ui.Pill tierChip(String id, String name) {
    String[] c = switch (id) {
      case "bronze" -> new String[] {"amber-100", "amber-900"};
      case "silver" -> new String[] {"slate-200", "slate-800"};
      case "gold" -> new String[] {"yellow-100", "yellow-900"};
      case "platinum" -> new String[] {"indigo-100", "indigo-900"};
      default -> new String[] {"slate-100", "slate-700"};
    };
    String f = c[0].substring(0, c[0].indexOf('-'));
    return new Ui.Pill(name, () -> Theme.ld(Theme.tw(c[0]), Theme.alpha(Theme.tw(f + "-500"), 0.18)), () -> Theme.ld(Theme.tw(c[1]), Theme.tw(f + "-200")))
        .font(Theme.font(12, 700)).size(8, 22).rounded(6);
  }

  void redeem(Object item, Object option) {
    busy = Json.get(item, "partner") + "-" + Json.get(option, "units");
    Shell.rebuild();
    Api.async(() -> Api.post("/rewards/redeem", Json.map("partner", Json.get(item, "partner"), "units", Json.get(option, "units"))), r -> {
      busy = "";
      Object d = Json.get(r, "redemption");
      Ui.Box body = Ui.col(8, Ui.text("Your simulated code:", Theme.font(14, 400), Theme::text),
          Ui.card(() -> Theme.ld("#f1f5f9", "#1e293b"), null, 8, 12, 0, Ui.align(Ui.raw(String.valueOf(Json.get(d, "code")), Theme.heading(18, 800), Theme::text), "center")),
          Ui.raw(T.f("This code has no value and cannot be used with any partner. {p} points were deducted.", "p", i(Json.get(d, "points"))), Theme.font(12, 400), W.SLATE600).lh(1.5));
      Shell.Modal[] m = new Shell.Modal[1];
      body.add(Ui.gap(8), Ui.primary("Done", null, () -> m[0].close()));
      m[0] = Shell.modal("Simulation", "Reward redeemed", T.t(String.valueOf(Json.get(d, "name"))) + " · " + rupees(Json.get(d, "valueInr")), body, 420);
      load();
    }, e -> {
      busy = "";
      Store.notify(T.t(e.getMessage()));
      Shell.rebuild();
    });
  }

  @Override
  public JComponent build() {
    Ui.Box page = Ui.col(24);
    page.add(W.pageHeader("Rewards", "Earn points when moderators confirm your reports, then redeem them for simulated vouchers."));
    Supplier<Color> amberInk = () -> Theme.ld(Theme.tw("amber-900"), Theme.tw("amber-100"));
    page.add(Ui.card(() -> Theme.ld(Theme.tw("amber-50"), Theme.alpha(Theme.tw("amber-500"), 0.12)), () -> Theme.ld(Theme.tw("amber-200"), Theme.alpha(Theme.tw("amber-400"), 0.3)),
        12, 0, 0, Ui.raw(T.t("Simulation.") + " " + T.t("Redemptions show how a reward scheme could work. No money moves, codes have no value, and the partners named are examples, not sponsors."),
            Theme.font(14, 400), amberInk).lh(1.5)).pad(12, 16, 12, 16));
    switch (state) {
      case "loading" -> page.add(Ui.text("Loading rewards…", Theme.font(14, 400), W.SLATE600));
      case "error" -> page.add(Ui.panel(0, Ui.text(error, Theme.font(14, 400), () -> Theme.tw("rose-700"))));
      case "signed-out" -> page.add(Ui.panel(0, Ui.text("Sign in to collect points", Theme.heading(18, 800), Theme::text), Ui.gap(8),
          Ui.text("Points are tied to your neighbourhood account so moderators can confirm your reports. Report from My neighbourhood after signing in.", Theme.font(14, 400), W.SLATE600).lh(1.5),
          Ui.gap(16), Ui.flow(12, Ui.primary("Sign in or register", null, () -> AuthDialog.open(u -> {
            Store.notify(T.f("Signed in as {name}.", "name", u.get("name")));
            state = "loading";
            load();
          })), Ui.secondary("Go to My neighbourhood", null, () -> Shell.navigate("My neighbourhood")))).pad(24));
      default -> ready(page);
    }
    return page;
  }

  void ready(Ui.Box page) {
    Map<String, Object> d = data;
    int unit = i(d.get("unitPoints")), toNext = i(d.get("pointsToNextUnit")), per = Math.max(1, i(d.get("pointsPerVerified")));
    double progress = unit == 0 ? 0 : (unit - toNext) / (double) unit;
    Ui.Box next = Ui.col(8, Ui.text("Next reward", Theme.font(12, 400), W.SLATE600), Ui.gap(4), new Ui.Bar(progress, () -> Theme.tw("blue-600"), 10),
        Ui.raw(T.f("{n} more points (about {r} verified reports)", "n", toNext, "r", (int) Math.ceil(toNext / (double) per)), Theme.font(12, 400), W.SLATE600));
    if (d.get("nextTier") != null)
      next.add(Ui.raw(T.f("{n} more verified reports to reach {tier}", "n", i(Json.get(d, "nextTier", "reportsNeeded")), "tier", T.t(String.valueOf(Json.get(d, "nextTier", "name")))),
          Theme.font(12, 400), W.SLATE600));
    page.add(Ui.grid(Ui.bp(1, 700, 3), 16,
        Ui.panel(4, Ui.text("Points balance", Theme.font(12, 400), W.SLATE600), Ui.raw(String.valueOf(i(d.get("points"))), Theme.heading(30, 800), Theme::text),
            Ui.raw(T.f("{n} rewards ready to redeem", "n", i(d.get("unitsAvailable"))), Theme.font(12, 400), W.SLATE600)),
        Ui.panel(4, Ui.text("Verified reports", Theme.font(12, 400), W.SLATE600), Ui.raw(String.valueOf(i(d.get("verifiedReports"))), Theme.heading(30, 800), Theme::text),
            Ui.align(tierChip(String.valueOf(Json.get(d, "tier", "id")), T.f("{tier} tier", "tier", T.t(String.valueOf(Json.get(d, "tier", "name"))))), "start")),
        Ui.panel(0, next)));

    List<Object> tiers = Json.arr(d.get("tiers"));
    Ui.Box cat = Ui.grid(Ui.bp(1, 700, 3), 16);
    for (Object item : Json.arr(d.get("catalogue"))) {
      boolean unlocked = Boolean.TRUE.equals(Json.get(item, "unlocked"));
      Ui.Box head = Ui.rowTop(8, Ui.flex(Ui.text(String.valueOf(Json.get(item, "name")), Theme.font(14, 700), Theme::text), 1));
      if (!unlocked) head.add(Ui.icon("Lock", 16, W.SLATE500));
      Ui.Surface c = Ui.card(() -> null, unlocked ? W.BORDER : () -> Theme.ld("#cbd5e1", "#475569"), 12, 16, 0, head);
      c.dashed = !unlocked;
      if (!unlocked) {
        String min = String.valueOf(Json.get(item, "minTier"));
        String tn = min;
        for (Object t : tiers) if (min.equals(Json.get(t, "id"))) tn = String.valueOf(Json.get(t, "name"));
        c.add(Ui.gap(4), Ui.raw(T.f("Unlocks at {tier}", "tier", T.t(tn)), Theme.font(12, 400), W.SLATE600));
      }
      Ui.Box opts = Ui.col(8);
      for (Object o : Json.arr(Json.get(item, "options"))) {
        String key = Json.get(item, "partner") + "-" + Json.get(o, "units");
        Ui.Box lbl = Ui.row(4, Ui.raw(unlocked ? rupees(Json.get(o, "valueInr")) : "—", Theme.font(14, 700), Theme::text),
            Ui.raw("· " + T.f("{p} points", "p", i(Json.get(o, "points"))), Theme.font(12, 400), W.SLATE600));
        if (i(Json.get(o, "units")) > 1) lbl.add(Ui.raw(T.t("+10% bundle"), Theme.font(12, 400), () -> Theme.ld(Theme.tw("emerald-700"), Theme.tw("emerald-400"))));
        opts.add(Ui.rowBetween(8, Ui.flex(lbl, 1), Ui.secondary(busy.equals(key) ? "Redeeming…" : "Redeem", null, () -> redeem(item, o)).small()
            .disabled(!Boolean.TRUE.equals(Json.get(o, "affordable")) || !busy.isEmpty())));
      }
      c.add(Ui.gap(12), opts);
      cat.add(c);
    }
    page.add(Ui.panel(0, Ui.row(8, Ui.icon("Gift", 18, W.BLUE700), Ui.text("Redeem", Theme.heading(18, 800), Theme::text)), Ui.gap(4),
        Ui.raw(T.f("Every {u} points (3 verified reports) is one reward. Its value grows with your tier.", "u", unit), Theme.font(14, 400), W.SLATE600), Ui.gap(16), cat));

    Ui.Box how = Ui.col(8);
    for (String s : new String[] {T.f("{p} points for each report a moderator confirms.", "p", per), T.f("+{p} bonus when the automated check finds photo evidence.", "p", i(d.get("photoBonus"))),
      T.t("Rejected or unreviewed reports earn nothing. Reports expire after 24 hours.")})
      how.add(Ui.raw(s, Theme.font(14, 400), W.SLATE700).lh(1.5));
    List<JComponent[]> rows = new ArrayList<>();
    String cur = String.valueOf(Json.get(d, "tier", "id"));
    for (Object t : tiers) {
      boolean me = cur.equals(Json.get(t, "id"));
      rows.add(new JComponent[] {Ui.align(tierChip(String.valueOf(Json.get(t, "id")), T.t(String.valueOf(Json.get(t, "name")))), "start"),
        Ui.raw(i(Json.get(t, "minVerified")) + "+", Theme.font(14, me ? 700 : 400), Theme::text),
        Ui.raw(i(Json.get(t, "rupeesPerUnit")) > 0 ? rupees(Json.get(t, "rupeesPerUnit")) : "—", Theme.font(14, me ? 700 : 400), Theme::text)});
    }
    Ui.Surface tiersP = Ui.panel(0, Ui.row(8, Ui.icon("Award", 18, W.BLUE700), Ui.text("How points work", Theme.heading(18, 800), Theme::text)), Ui.gap(12), how, Ui.gap(16),
        W.table(new String[] {T.t("Tier"), T.t("Verified reports"), T.t("Value per reward")}, new double[] {1, 1, 1}, rows, null, null, 0));

    Ui.Surface hist = Ui.panel(0, Ui.text("History", Theme.heading(18, 800), Theme::text), Ui.gap(8));
    List<Object> h = Json.arr(d.get("history"));
    if (h == null || h.isEmpty())
      hist.add(Ui.text("No points yet. Submit a report in My neighbourhood; points arrive when a moderator confirms it.", Theme.font(14, 400), W.SLATE600).lh(1.5));
    int n = 0;
    if (h != null) for (Object e : h) {
      if (n++ > 0) hist.add(Ui.divider());
      boolean earn = "earn".equals(Json.get(e, "type"));
      String title;
      if (earn) title = T.t("Verified report") + (Json.get(e, "streetName") != null ? " · " + Json.get(e, "streetName") : "");
      else {
        String name = "Reward";
        for (Object c : Json.arr(d.get("catalogue"))) if (String.valueOf(c instanceof Map<?, ?> ? Json.get(c, "partner") : "").equals(String.valueOf(Json.get(e, "partner")))) name = String.valueOf(Json.get(c, "name"));
        title = T.t(name) + " · " + rupees(Json.get(e, "valueInr")) + "  " + Json.get(e, "code");
      }
      int pts = i(Json.get(e, "points"));
      hist.add(Ui.col(0, Ui.rowBetween(12, Ui.flex(Ui.col(2, Ui.row(6, Ui.icon(earn ? "CheckCircle2" : "Ticket", 14, earn ? () -> Theme.tw("emerald-700") : W.BLUE700),
          Ui.flex(Ui.raw(title, Theme.font(14, 400), Theme::text), 1)), Ui.raw(W.relative(NeighbourhoodPage.ts(Json.get(e, "createdAt"))), Theme.font(12, 400), W.SLATE600)), 1),
          Ui.raw(pts > 0 ? "+" + pts : String.valueOf(pts), Theme.font(14, 700), pts > 0 ? () -> Theme.ld(Theme.tw("emerald-700"), Theme.tw("emerald-400")) : W.SLATE700))).pad(10, 0, 10, 0));
    }
    Ui.Box two = new Ui.Box(new OverviewPage.Ratio(1, 1.2, 24, 950));
    two.add(tiersP, hist);
    page.add(two);
  }
}
