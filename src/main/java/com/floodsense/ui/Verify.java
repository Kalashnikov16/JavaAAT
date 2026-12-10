package com.floodsense.ui;

import com.floodsense.core.Json;
import java.awt.Color;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JComponent;

/** Automated-check verdict chip and itemised details (components/VerificationBadge.tsx). */
public final class Verify {
  private Verify() {}

  static Supplier<Color>[] verdictStyle(String verdict) {
    String f = switch (verdict) {
      case "likely_genuine" -> "emerald";
      case "suspicious" -> "rose";
      default -> "amber";
    };
    String ink = f.equals("amber") ? "-900" : "-800";
    @SuppressWarnings("unchecked")
    Supplier<Color>[] s = new Supplier[] {() -> Theme.ld(Theme.tw(f + "-50"), Theme.alpha(Theme.tw(f + "-500"), 0.12)),
      () -> Theme.ld(Theme.tw(f + "-200"), Theme.alpha(Theme.tw(f + "-400"), 0.35)), () -> Theme.ld(Theme.tw(f + ink), Theme.tw(f + "-200"))};
    return s;
  }

  static String label(String verdict) {
    return switch (verdict) {
      case "likely_genuine" -> "Likely genuine";
      case "suspicious" -> "Suspicious";
      default -> "Needs review";
    };
  }

  public static JComponent badge(Map<String, Object> v) {
    Supplier<Color> grayBg = () -> Theme.ld("#f1f5f9", "#1e293b"), grayFg = W.SLATE600;
    if (v == null) return chip(Ui.pill("Not checked", grayBg, grayFg).icon("ShieldQuestion"));
    String state = String.valueOf(v.get("state"));
    if (state.equals("running"))
      return chip(Ui.pill("Checking…", () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15)), W.BLUE700).icon("Loader2"));
    Object verdict = v.get("verdict");
    if (state.equals("failed") || verdict == null) return chip(Ui.pill("Check failed", grayBg, grayFg).icon("ShieldQuestion"));
    Supplier<Color>[] st = verdictStyle((String) verdict);
    Double score = Json.num(v.get("score"));
    boolean ai = "ok".equals(Json.get(v, "ai", "status"));
    Ui.Pill p = new Ui.Pill(T.t(label((String) verdict)) + (score != null ? " · " + score.intValue() : ""), st[0], st[2]).stroke(st[1])
        .icon(ai ? "Bot" : "ShieldQuestion");
    return chip(p);
  }

  static Ui.Pill chip(Ui.Pill p) {
    return p.font(Theme.font(12, 600)).size(8, 24).rounded(6);
  }

  public static JComponent details(Map<String, Object> v, boolean[] open) {
    if (v == null || !"done".equals(v.get("state"))) return null;
    String ais = String.valueOf(Json.get(v, "ai", "status"));
    String aiNote = ais.equals("not_configured") ? T.t("AI review not configured on the server; rule checks only")
        : ais.equals("skipped") ? T.t("Checked in your browser (rules only); AI review unavailable")
        : T.t("AI review unavailable") + "; " + T.t("rule checks only");
    Ui.Surface s = Ui.card(Theme::subtle, W.BORDER, 8, 12, 6);
    Ui.Box head = Ui.row(6, Ui.icon(open[0] ? "ChevronDown" : "ChevronRight", 14, W.SLATE700), Ui.text("Why this verdict?", Theme.font(12, 600), W.SLATE700));
    head.setPreferredSize(new java.awt.Dimension(head.getPreferredSize().width, 28));
    Ui.onClick(head, () -> {
      open[0] = !open[0];
      Shell.queueRebuild();
    });
    s.add(head);
    if (open[0]) {
      List<Object> checks = Json.arr(v.get("checks"));
      if (checks != null)
        for (Object c : checks) {
          String r = String.valueOf(Json.get(c, "result"));
          String icon = switch (r) {
            case "pass" -> "CheckCircle2";
            case "warn" -> "CircleAlert";
            case "fail" -> "CircleX";
            default -> "Info";
          };
          Supplier<Color> col = switch (r) {
            case "pass" -> () -> Theme.ld(Theme.tw("emerald-700"), Theme.tw("emerald-400"));
            case "warn" -> () -> Theme.ld(Theme.tw("amber-700"), Theme.tw("amber-400"));
            case "fail" -> () -> Theme.ld(Theme.tw("rose-700"), Theme.tw("rose-400"));
            default -> W.SLATE500;
          };
          s.add(Ui.rowTop(8, Ui.col(0, Ui.gap(2), Ui.icon(icon, 14, col)),
              Ui.flex(Ui.raw(T.t(String.valueOf(Json.get(c, "label"))) + ". " + T.t(String.valueOf(Json.get(c, "detail"))), Theme.font(12, 400), W.SLATE600), 1)));
        }
      s.add(Ui.raw(aiNote + ". " + T.t("Automated checks support moderators; they never confirm or reject a report on their own."), Theme.font(12, 400), W.SLATE600));
    }
    return s;
  }
}
