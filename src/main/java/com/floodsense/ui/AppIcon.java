package com.floodsense.ui;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** The FloodSense app icon (sidebar logo on a navy tile), drawn in code; also writes a macOS .iconset. */
public final class AppIcon {
  private AppIcon() {}

  public static BufferedImage render(int size) {
    BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = img.createGraphics();
    Ui.antialias(g);
    double pad = size * 0.09, s = size - 2 * pad;
    g.setPaint(new GradientPaint(0, (float) pad, Theme.hex("#13243d"), 0, (float) (pad + s), Theme.hex("#0b1628")));
    g.fill(new RoundRectangle2D.Double(pad, pad, s, s, s * 0.45, s * 0.45));
    g.setColor(new Color(59, 130, 246, 50));
    double inner = s * 0.62, ix = (size - inner) / 2;
    g.fill(new RoundRectangle2D.Double(ix, ix, inner, inner, inner * 0.5, inner * 0.5));
    double icon = s * 0.44;
    Icons.paint(g, "Droplets", (float) ((size - icon) / 2), (float) ((size - icon) / 2), (float) icon, Theme.tw("sky-300"), 2.2);
    g.dispose();
    return img;
  }

  /** java -cp FloodSense.jar com.floodsense.ui.AppIcon OUT.iconset */
  public static void main(String[] args) throws Exception {
    File dir = new File(args[0]);
    dir.mkdirs();
    for (int s : new int[] {16, 32, 128, 256, 512}) {
      ImageIO.write(render(s), "png", new File(dir, "icon_" + s + "x" + s + ".png"));
      ImageIO.write(render(s * 2), "png", new File(dir, "icon_" + s + "x" + s + "@2x.png"));
    }
  }
}
