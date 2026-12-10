package com.floodsense.ui;

import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;

/** Risk explorer (components/views/RiskView.tsx). */
public final class RiskPage implements Shell.Page {
  final W.RiskMap map = new W.RiskMap(560, false);

  @Override
  public String key() {
    return "Risk explorer";
  }

  @Override
  public String icon() {
    return "Map";
  }

  @Override
  public JComponent build() {
    int vh = Shell.frame.getHeight();
    map.map.setHeight(Math.min((int) (vh * 0.65), 560));
    Ui.Box page = Ui.col(20);
    page.add(W.pageHeader("Risk explorer", "Compare modelled flood exposure across sample Bengaluru locations.",
        Ui.secondary("Export snapshot", "Download", W::exportSnapshot)));
    Ui.Surface mp = Ui.panel(0);
    mp.pad(0);
    mp.add(Ui.col(4, Ui.text("Geospatial risk map", Theme.heading(14, 800), Theme::text),
        Ui.text("Marker positions are approximate, not verified flood boundaries. BBMP reference layers can be switched on from the map.",
            Theme.font(12, 400), W.SLATE600)).pad(20, 20, 16, 20));
    mp.add(map.view(Store.area, Store::setArea, null, null, true));
    mp.add(Ui.divider(), Ui.col(0, W.scenarioControls(false)).pad(20));
    OverviewPage.clip(mp);
    page.add(mp);

    List<Store.Ranked> list = Store.riskList();
    List<JComponent[]> rows = new ArrayList<>();
    for (Store.Ranked z : list) {
      long n = Store.scoreReports().stream().filter(r -> r.zone().equals(z.zone().id())).count();
      Ui.Btn name = W.link(z.zone().name(), null, () -> Store.setArea(z.zone().id()));
      name.fontSize = 14;
      name.customText = () -> Theme.ld(Theme.tw("blue-800"), Theme.tw("blue-300"));
      name.h(44);
      rows.add(new JComponent[] {Ui.align(name, "start"), Ui.raw(z.risk() + "/100", Theme.font(14, 400), Theme::text),
        Ui.align(W.risk(z.risk()), "start"), Ui.raw(String.valueOf(n), Theme.font(14, 400), Theme::text)});
    }
    Ui.Surface reg = Ui.panel(0);
    reg.pad(0);
    reg.add(Ui.col(0, W.heading(T.t("Location risk register"), T.t("Select a location to focus its marker on the map"), null)).pad(20, 20, 4, 20));
    reg.add(W.table(new String[] {T.t("Location"), T.t("Risk score"), T.t("Risk level"), T.t("Community reports")}, new double[] {1.4, 1, 1, 1}, rows,
        i -> list.get(i).zone().id().equals(Store.area), i -> Store.setArea(list.get(i).zone().id()), 20));
    OverviewPage.clip(reg);
    page.add(reg);
    return page;
  }
}
