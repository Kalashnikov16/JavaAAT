package com.floodsense.ui;

/** Three-step introduction shown on the first launch; reopen from About (components/Intro.tsx). */
public final class Intro {
  private Intro() {}

  static final String[][] STEPS = {
    {"ToggleRight", "Live or Simulation", "Use the switch at the top. Live scores use current rainfall and approved community reports. Simulation lets you choose a rainfall scenario and look up to an hour ahead."},
    {"Map", "Read the map", "Each circle is a sample location scored 0–100: green is low, amber is under watch, red with a ! is high. Select one to see why it scores that way. BBMP reference layers can be switched on from the map."},
    {"Megaphone", "Report what you see", "Use Report a condition to share water depth or a blocked drain. Reports are unverified and never go to emergency services. In an emergency, call 112."}};

  static boolean firstVisit() {
    return !Store.PREFS.getBoolean("introDone", false);
  }

  public static void open() {
    show(0);
  }

  static void show(int step) {
    String[] s = STEPS[step];
    boolean last = step == STEPS.length - 1;
    Shell.Modal[] m = new Shell.Modal[1];
    Ui.Box dots = Ui.row(8, "center", "center");
    for (int i = 0; i < STEPS.length; i++) {
      boolean on = i == step;
      javax.swing.JComponent d = new javax.swing.JComponent() {
        @Override
        protected void paintComponent(java.awt.Graphics g0) {
          java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
          Ui.antialias(g);
          g.setColor(on ? Theme.tw("blue-600") : Theme.ld("#cbd5e1", "#475569"));
          g.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
          g.dispose();
        }
      };
      d.setPreferredSize(new java.awt.Dimension(on ? 24 : 8, 8));
      d.setMaximumSize(d.getPreferredSize());
      dots.add(d);
    }
    Ui.Btn left = step == 0 ? Ui.secondary("Skip", null, () -> m[0].close()) : Ui.secondary("Back", null, () -> {
      m[0].onClose = null;
      m[0].close();
      show(step - 1);
    });
    Ui.Btn right = Ui.primary(last ? "Get started" : "Next", null, () -> {
      if (last) m[0].close();
      else {
        m[0].onClose = null;
        m[0].close();
        show(step + 1);
      }
    });
    Ui.Box body = Ui.col(20, Ui.rowTop(16, Ui.iconTile(s[0], 48, 24, () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15)), W.BLUE700), Ui.flex(Ui.text(s[2], Theme.font(14, 400), W.SLATE700).lh(1.7), 1)), dots,
        Ui.grid(n -> 2, 12, left, right));
    m[0] = Shell.modal(T.f("Welcome · step {n} of {total}", "n", step + 1, "total", STEPS.length), s[1], null, body, 480);
    m[0].onClose = () -> Store.PREFS.putBoolean("introDone", true);
  }
}
