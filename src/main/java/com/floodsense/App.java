package com.floodsense;

import com.floodsense.server.ApiServer;
import com.floodsense.server.Database;
import com.floodsense.ui.Api;
import com.floodsense.ui.OverviewPage;
import com.floodsense.ui.Pages;
import com.floodsense.ui.Shell;
import com.floodsense.ui.Store;
import java.awt.Dimension;
import java.nio.file.Path;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** FloodSense desktop app: starts the embedded Java REST backend and opens the Swing window. */
public final class App {
  private App() {}

  /** Folder holding the database and the generated reviewer login. */
  public static Path DATA_DIR;

  public static void main(String[] args) throws Exception {
    System.setProperty("apple.awt.application.name", "FloodSense");
    System.setProperty("apple.awt.application.appearance", "system");
    System.setProperty("apple.laf.useScreenMenuBar", "true");
    System.setProperty("awt.useSystemAAFontSettings", "on");
    boolean synthetic = "synthetic".equalsIgnoreCase(System.getenv("DATA_MODE"));
    String dataProp = System.getProperty("floodsense.data");
    Path dataDir = dataProp != null ? Path.of(dataProp) : Path.of(System.getProperty("user.home"), "Library", "Application Support", "FloodSense");
    DATA_DIR = dataDir;
    Database db = new Database(dataDir.resolve("floodsense-db.json"));
    ApiServer server = new ApiServer(db, synthetic);
    int port;
    try {
      port = server.start(ApiServer.DEFAULT_PORT);
    } catch (java.net.BindException e) {
      port = server.start(0);
    }
    Api.base = "http://127.0.0.1:" + port + "/api";
    System.out.println("FloodSense API listening on " + Api.base);
    if (args.length > 1 && args[0].equals("--promote")) {
      // Equivalent of `npm run admin -- you@example.com` in the web backend.
      System.out.println(ApiServer.promote(db, args[1]) ? "Promoted " + args[1] + " to reviewer." : "No account with that email.");
      System.exit(0);
    }
    if (args.length > 0 && args[0].equals("--server")) {
      Thread.currentThread().join();
      return;
    }
    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
    try {
      if (java.awt.Taskbar.isTaskbarSupported()) java.awt.Taskbar.getTaskbar().setIconImage(com.floodsense.ui.AppIcon.render(512));
    } catch (UnsupportedOperationException | SecurityException ignored) {
      // Dock icon not supported here.
    }
    SwingUtilities.invokeLater(() -> {
      JFrame f = new JFrame("FloodSense");
      f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
      f.getRootPane().putClientProperty("apple.awt.fullWindowContent", false);
      f.setMinimumSize(new Dimension(1024, 680));
      f.setSize(1440, 900);
      f.setLocationRelativeTo(null);
      Pages.registerAll();
      Shell.open(f);
      Shell.navigate(args.length > 1 && args[0].equals("--page") ? args[1] : "Overview");
      f.setVisible(true);
      Store.start();
      Pages.afterStart();
    });
  }
}
