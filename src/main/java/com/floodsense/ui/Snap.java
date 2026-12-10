package com.floodsense.ui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Developer aid: -Dfloodsense.snap=DIR [-Dfloodsense.pages=Overview,Navigator] [-Dfloodsense.scroll=0]
 * renders each page of the window to DIR/<page>.png and exits. Used to compare with the web app.
 */
final class Snap {
  private Snap() {}

  static void maybeRun() {
    String dir = System.getProperty("floodsense.snap");
    if (dir == null) return;
    String theme = System.getProperty("floodsense.theme");
    if (theme != null) {
      Shell.themePref = theme;
      Shell.applyThemeAndRefresh();
    }
    String[] pages = System.getProperty("floodsense.pages", "Overview").split(",");
    int scroll = Integer.getInteger("floodsense.scroll", 0);
    int delay = Integer.getInteger("floodsense.delay", 7000);
    if (Boolean.getBoolean("floodsense.login"))
      Api.async(() -> Api.post("/auth/login", com.floodsense.core.Json.map("email", com.floodsense.server.Seed.REVIEWER_EMAIL, "password",
          String.valueOf(com.floodsense.server.Seed.reviewerPassword(com.floodsense.App.DATA_DIR)))), r -> {
            Api.token = (String) com.floodsense.core.Json.get(r, "token");
            Api.user = com.floodsense.core.Json.obj(com.floodsense.core.Json.get(r, "user"));
          }, e -> System.out.println("login failed: " + e.getMessage()));
    int[] i = {0};
    Timer t = new Timer(delay, null);
    t.addActionListener(e -> {
      if (i[0] > 0) save(dir, pages[i[0] - 1]);
      if (i[0] >= pages.length) {
        t.stop();
        System.exit(0);
      }
      Shell.navigate(pages[i[0]].trim());
      String dlg = System.getProperty("floodsense.open", "");
      if (dlg.equals("report")) ReportDialog.open();
      if (dlg.equals("intro")) Intro.open();
      if (dlg.equals("auth")) AuthDialog.open(u -> {});
      if (Boolean.getBoolean("floodsense.navfind") && Shell.current instanceof NavigatorPage np) np.findRoutes();
      SwingUtilities.invokeLater(() -> Shell.scroll.getVerticalScrollBar().setValue(scroll));
      i[0]++;
    });
    t.setInitialDelay(delay);
    t.start();
  }

  static void save(String dir, String name) {
    Shell.scroll.getVerticalScrollBar().setValue(Integer.getInteger("floodsense.scroll", 0));
    Shell.frame.getRootPane().validate();
    System.out.println("snap " + name + " scroll=" + Shell.scroll.getVerticalScrollBar().getValue() + " view=" + Shell.scroll.getViewport().getViewPosition()
        + " content=" + Shell.content.getSize() + " focus=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
    JComponent root = Shell.frame.getRootPane();
    BufferedImage img = new BufferedImage(root.getWidth() * 2, root.getHeight() * 2, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = img.createGraphics();
    g.scale(2, 2);
    root.paint(g);
    g.dispose();
    try {
      ImageIO.write(img, "png", new File(dir, name.replace(' ', '_') + ".png"));
    } catch (Exception ex) {
      ex.printStackTrace();
    }
  }
}
