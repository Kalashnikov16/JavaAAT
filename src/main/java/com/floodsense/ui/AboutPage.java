package com.floodsense.ui;

import javax.swing.JComponent;

/** About this prototype (components/AboutContent.tsx), adapted where the desktop app differs. */
public final class AboutPage implements Shell.Page {
  static final String[][] SECTIONS = {
    {"What FloodSense is", "A student prototype that explores how flood-risk information for Bengaluru could be presented to residents and city teams. It is not an emergency warning service. In an emergency, call 112."},
    {"Live and Simulation", "The switch in the header changes the rainfall used for risk scores. Live uses Open-Meteo model rainfall for each location (the current rate and the past 3 hours); if Open-Meteo is unavailable it uses the nearest neighbourhood-service reading. Simulation lets you pick a rainfall scenario and look up to 60 minutes ahead. My neighbourhood always shows live neighbourhood data."},
    {"Weather alerts", "Rain advisory, flood watch, flood warning and severe flood warning levels are prototype rules based on IMD rainfall categories, hourly intensity, thunderstorms and gusts. They are not official IMD, KSNDMC or BBMP warnings. Browser notifications are optional and only arrive while FloodSense is open."},
    {"What is simulated", "Risk scores use illustrative weights and sample location assumptions. They are not probabilities or validated forecasts. Route times are relative estimates over a six-location demo network, and team assignment in City operations dispatches nobody."},
    {"Languages", "The interface is available in English, Kannada and Hindi. Street names, landmarks, BBMP location names and people's report notes are shown as written. The Kannada and Hindi text has not yet been reviewed by native speakers."},
    {"Data sources", "Weather data by Open-Meteo.com (CC BY 4.0): model estimates, not rain-gauge readings. Map tiles © OpenStreetMap contributors. Road lines on Route intelligence come from the public OSRM demo router (OpenStreetMap data); only the demo locations' coordinates are sent, and flood avoidance still works at the level of the six demo locations. BBMP reference layers come from team-supplied KML exports whose publication date and licence are unverified; they mark reference locations, not current flooding. Community reports are unverified. Optional category suggestions use Google Gemini."},
    {"Desktop edition", "This Java desktop app bundles the FloodSense backend: accounts, reports, moderation, rewards and alerts are stored on this computer, in ~/Library/Application Support/FloodSense. Weather, map tiles, road routes and place search are fetched from the same public services as the web app. Category suggestions use local keyword rules instead of Gemini, and no emails are sent."}};

  @Override
  public String key() {
    return "About this prototype";
  }

  @Override
  public String icon() {
    return "Info";
  }

  @Override
  public JComponent build() {
    Ui.Box page = Ui.col(0, W.pageHeader("About this prototype", "What the data means and what it does not."));
    Ui.Box list = Ui.col(16);
    list.putClientProperty("maxW", 896);
    for (String[] s : SECTIONS)
      list.add(Ui.panel(8, Ui.text(s[0], Theme.heading(16, 800), W.SLATE800), Ui.text(s[1], Theme.font(14, 400), W.SLATE700).lh(1.7)));
    list.add(Ui.align(Ui.secondary("Show the introduction again", "HelpCircle", Intro::open), "start"));
    Ui.Btn back = Ui.btn("Back to the overview", null, Ui.Kind.LINK, () -> Shell.navigate("Overview"));
    list.add(Ui.align(back, "start"));
    page.add(list);
    return page;
  }
}
