package com.floodsense.ui;

/** Registers every page in navigation order. */
public final class Pages {
  private Pages() {}

  public static void registerAll() {
    Shell.register(new OverviewPage());
    Shell.register(new NeighbourhoodPage());
    Shell.register(new RiskPage());
    Shell.register(new NavigatorPage());
    Shell.register(new RoutesPage());
    Shell.register(new ReportsPage());
    Shell.register(new OperationsPage());
    Shell.register(new RewardsPage());
    Shell.register(new AboutPage());
  }

  public static void afterStart() {
    if (System.getProperty("floodsense.snap") == null && Intro.firstVisit()) Intro.open();
    Snap.maybeRun();
  }
}
