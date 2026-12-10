package com.floodsense.ui;

import com.floodsense.core.Demo;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.JComponent;

/** Community reports (components/views/ReportsView.tsx). */
public final class ReportsPage implements Shell.Page {
  static final int PAGE = 10;
  String zone = "all", depth = "all", sort = "newest";
  int limit = PAGE;
  boolean confirmReset;
  final Map<String, boolean[]> open = new HashMap<>();

  @Override
  public String key() {
    return "Community reports";
  }

  @Override
  public String icon() {
    return "Users";
  }

  @Override
  public JComponent build() {
    List<Store.Report> reports = Store.reports;
    Ui.Btn report = Ui.primary("Report a condition", "Plus", ReportDialog::open).disabled(Store.reportsLoading || !Store.reportError.isEmpty());
    Ui.Box page = Ui.col(0);
    page.add(W.pageHeader("Community reports", "Local observations that add context to a changing city.", report));

    String status = Store.reportsLoading ? T.t("Loading reports…") : !Store.reportError.isEmpty() ? T.t("Report storage needs attention.")
        : T.f("{n} reports", "n", reports.size()) + " · " + T.t("connected report service");
    Ui.Btn refresh = Ui.btn("Refresh", "RefreshCw", Ui.Kind.GHOST, Store::loadReports);
    refresh.customText = W.BLUE700;
    Ui.Box actions = Ui.row(4, refresh);
    if (confirmReset) {
      Ui.Btn reset = Ui.btn("Reset", null, Ui.Kind.GHOST, () -> {
        confirmReset = false;
        Store.resetReports(null);
      });
      reset.customText = () -> Theme.ld(Theme.tw("rose-700"), Theme.tw("rose-300"));
      actions.add(Ui.text("Remove your reports?", Theme.font(14, 400), W.SLATE700), reset, Ui.btn("Cancel", null, Ui.Kind.GHOST, () -> {
        confirmReset = false;
        Shell.rebuild();
      }));
    } else
      actions.add(Ui.btn("Reset demo reports", null, Ui.Kind.GHOST, () -> {
        confirmReset = true;
        Shell.rebuild();
      }));
    Ui.Surface bar = Ui.card(Theme::panel, W.BORDER, 12, 0, 0, Ui.rowBetween(8, Ui.flex(Ui.raw(status, Theme.font(14, 400), W.SLATE700), 1), actions));
    bar.pad(8, 16, 8, 16);
    page.add(bar, Ui.gap(20));
    if (!Store.reportError.isEmpty()) {
      page.add(Ui.card(() -> Theme.ld(Theme.tw("rose-50"), Theme.alpha(Theme.tw("rose-500"), 0.12)), () -> Theme.ld(Theme.tw("rose-200"), Theme.alpha(Theme.tw("rose-400"), 0.3)),
          12, 16, 0, Ui.raw(T.t(Store.reportError) + " " + T.t(reports.isEmpty() ? "Scores currently exclude report contributions."
              : "Previously loaded observations remain visible and may be stale.") + " " + T.t("Use Refresh to retry."), Theme.font(14, 400),
              () -> Theme.ld(Theme.tw("rose-800"), Theme.tw("rose-200")))), Ui.gap(20));
    }

    List<Store.Report> filtered = new ArrayList<>();
    for (Store.Report r : reports)
      if ((zone.equals("all") || zone.equals(r.zone())) && (depth.equals("all") || (depth.equals("minor") && r.cm() < 20)
          || (depth.equals("moderate") && r.cm() >= 20 && r.cm() < 40) || (depth.equals("severe") && r.cm() >= 40))) filtered.add(r);
    boolean filtering = !zone.equals("all") || !depth.equals("all");
    List<Store.Report> sorted = new ArrayList<>(filtered);
    sorted.sort((a, b) -> sort.equals("deepest") ? (b.cm() != a.cm() ? b.cm() - a.cm() : Long.compare(b.timestamp(), a.timestamp()))
        : sort.equals("oldest") ? Long.compare(a.timestamp(), b.timestamp()) : Long.compare(b.timestamp(), a.timestamp()));
    List<Store.Report> visible = sorted.subList(0, Math.min(limit, sorted.size()));

    Ui.Surface feed = Ui.panel(0);
    feed.pad(0);
    feed.add(Ui.col(4, Ui.text("Incident feed", Theme.heading(16, 800), Theme::text),
        Ui.text("Unverified observations from the report service", Theme.font(12, 400), W.SLATE600)).pad(20, 20, 4, 20), Ui.gap(16));
    Ui.Select zoneSel = W.areaSelect(zone, v -> {
      zone = v;
      limit = PAGE;
      Shell.rebuild();
    }, true, null);
    Ui.Select depthSel = new Ui.Select(depth, v -> {
      depth = v;
      limit = PAGE;
      Shell.rebuild();
    }).opt("all", "All depths").opt("minor", "Under 20 cm").rawOpt("moderate", "20–39 cm").opt("severe", "40 cm or more");
    Ui.Select sortSel = new Ui.Select(sort, v -> {
      sort = v;
      Shell.rebuild();
    }).opt("newest", "Newest first").opt("oldest", "Oldest first").opt("deepest", "Deepest water");
    Ui.Box filters = new Ui.Box(new Ui.Row(12, "center", "start")) {
      @Override
      protected void paintComponent(java.awt.Graphics g) {
        g.setColor(Theme.ld(new java.awt.Color(248, 250, 252, 153), new java.awt.Color(15, 26, 43)));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(Theme.ld("#f1f5f9", "#1f2e45"));
        g.fillRect(0, 0, getWidth(), 1);
        g.fillRect(0, getHeight() - 1, getWidth(), 1);
      }
    }.with(Ui.flex(zoneSel, 1), Ui.width(depthSel, 180), Ui.width(sortSel, 170));
    filters.pad(16, 20, 16, 20);
    feed.add(filters);
    feed.add(Ui.col(0, Ui.raw(filtering ? T.f("Showing {shown} of {n} matching ({total} total) reports", "shown", visible.size(), "n", filtered.size(), "total", reports.size())
        : T.f("Showing {shown} of {n} reports", "shown", visible.size(), "n", filtered.size()), Theme.font(12, 400), W.SLATE600)).pad(16, 20, 0, 20));
    Ui.Box list = Ui.col(0).pad(0, 20, 0, 20);
    if (filtered.isEmpty()) {
      Ui.Box btns = Ui.row(8, "center", "center");
      if (filtering) btns.add(Ui.secondary("Clear filters", null, () -> {
        zone = "all";
        depth = "all";
        Shell.rebuild();
      }));
      btns.add(new Ui.Btn("Report a condition", "Plus", filtering ? Ui.Kind.SECONDARY : Ui.Kind.PRIMARY, ReportDialog::open));
      list.add(Ui.col(16, Ui.align(Ui.text(filtering ? "No reports match these filters." : "No reports yet.", Theme.font(14, 600), W.SLATE700), "center"), btns).pad(48, 0, 48, 0));
    }
    int i = 0;
    for (Store.Report r : visible) {
      if (i++ > 0) list.add(Ui.divider());
      Ui.Box art = Ui.col(0).pad(20, 0, 20, 0);
      Ui.Box left = Ui.col(8, Ui.row(8, Ui.icon("MapPin", 15, () -> Theme.ld(Theme.tw("blue-700"), Theme.tw("blue-300"))),
          Ui.text(Demo.zone(r.zone()).name(), Theme.font(14, 700), Theme::text)), Ui.raw(r.note(), Theme.font(14, 400), W.SLATE700).lh(1.65));
      JComponent photo = photo(r.photo());
      if (photo != null) left.add(Ui.align(photo, "start"));
      art.add(Ui.row(16, "start", "between", Ui.flex(left, 1), Ui.raw(W.ago(r.timestamp()), Theme.font(12, 400), W.SLATE600)));
      Ui.Box tags = Ui.flow(8, Ui.depth(r.cm()));
      if (r.blocked()) tags.add(new Ui.Pill(T.t("Blocked drain"), () -> Theme.ld("#f1f5f9", "#1e293b"), W.SLATE700).font(Theme.font(12, 600)).size(8, 22).rounded(6));
      tags.add(new Ui.Pill(T.t("sample".equals(r.source()) ? "Sample observation" : "Community · unverified"), () -> null, W.SLATE700)
          .stroke(W.BORDER).font(Theme.font(12, 600)).size(8, 22).rounded(6));
      if (r.verification() != null) tags.add(Verify.badge(r.verification()));
      art.add(Ui.gap(12), tags);
      JComponent det = Verify.details(r.verification(), open.computeIfAbsent(r.id(), k -> new boolean[1]));
      if (det != null) art.add(Ui.gap(8), det);
      list.add(art);
    }
    feed.add(list);
    if (sorted.size() > visible.size()) {
      feed.add(Ui.divider(), Ui.col(0, Ui.align(Ui.secondary(T.f("Show {n} more", "n", Math.min(PAGE, sorted.size() - visible.size())), null, () -> {
        limit += PAGE;
        Shell.rebuild();
      }), "center")).pad(16));
    }
    OverviewPage.clip(feed);

    Ui.Box what = Ui.col(12);
    for (String item : new String[] {"Approximate water depth", "The nearest listed location", "Whether a storm drain looks blocked", "An optional photo (checked automatically)"})
      what.add(Ui.rowTop(8, Ui.col(0, Ui.gap(2), Ui.icon("Check", 15, () -> Theme.ld(Theme.tw("emerald-700"), Theme.tw("emerald-400")))),
          Ui.flex(Ui.text(item, Theme.font(14, 400), W.SLATE700), 1)));
    Ui.Box side = Ui.col(20,
        Ui.panel(0, W.heading(T.t("Local knowledge matters"), null, null), Ui.raw(T.t("Observations help people understand changing street-level conditions.") + " "
            + T.t("Reports are stored by the configured report service."), Theme.font(14, 400), W.SLATE600).lh(1.7)),
        Ui.panel(0, W.heading(T.t("What to report"), null, null), what));
    Ui.Box two = new Ui.Box(new OverviewPage.Ratio(1.4, 0.75, 20, 950));
    two.add(feed, side);
    page.add(two);
    return page;
  }

  static final Map<String, Image> PHOTOS = new HashMap<>();

  static JComponent photo(String dataUrl) {
    if (dataUrl == null || !dataUrl.startsWith("data:image/")) return null;
    Image img = PHOTOS.computeIfAbsent(dataUrl, k -> {
      try {
        BufferedImage b = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(k.substring(k.indexOf(',') + 1))));
        if (b == null) return null;
        double sc = Math.min(1, 192.0 / b.getHeight());
        return b.getScaledInstance((int) (b.getWidth() * sc), (int) (b.getHeight() * sc), Image.SCALE_SMOOTH);
      } catch (Exception e) {
        return null;
      }
    });
    if (img == null) return null;
    JComponent c = new JComponent() {
      @Override
      protected void paintComponent(java.awt.Graphics g0) {
        java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
        Ui.antialias(g);
        g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 16, 16));
        g.drawImage(img, 0, 0, getWidth(), getHeight(), null);
        g.dispose();
      }
    };
    c.setPreferredSize(new java.awt.Dimension(img.getWidth(null), img.getHeight(null)));
    return c;
  }
}
