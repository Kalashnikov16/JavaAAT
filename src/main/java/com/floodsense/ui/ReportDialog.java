package com.floodsense.ui;

import com.floodsense.core.Demo;
import com.floodsense.core.Json;
import java.awt.Color;
import java.awt.FileDialog;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.swing.JComponent;

/** Report a condition dialog (components/ReportDialog.tsx). */
public final class ReportDialog {
  static final int NOTE_LIMIT = 400;
  String zone = Store.area, depth = "25", photo, photoName, imageError = "", error = "", stage = "";
  boolean blocked, busy;
  final Ui.Area note = new Ui.Area("", "Describe the water and road, without personal details.", 3);
  Shell.Modal modal;
  final Ui.Box body = Ui.col(16);

  public static void open() {
    ReportDialog d = new ReportDialog();
    d.render();
    d.modal = Shell.modal("Community contribution", "Report a condition", "Submitted as an unverified observation.", d.body, 520);
  }

  void render() {
    body.removeAll();
    body.add(Ui.labelled("Location", W.areaSelect(zone, v -> zone = v, false, null), null));
    Ui.Box depths = Ui.grid(n -> 3, 8);
    String[][] opts = {{"10", "Ankle", "≈ 10 cm"}, {"25", "Knee", "≈ 25 cm"}, {"50", "Thigh+", "≈ 50 cm"}};
    for (String[] o : opts) {
      boolean on = depth.equals(o[0]);
      Supplier<Color> ink = on ? () -> Theme.ld(Theme.tw("blue-900"), Theme.tw("blue-100")) : W.SLATE700;
      Ui.Surface c = Ui.card(on ? () -> Theme.ld(Theme.tw("blue-50"), Theme.alpha(Theme.tw("blue-500"), 0.15)) : () -> null,
          on ? () -> Theme.tw("blue-500") : W.BORDER, 12, 8, 0, Ui.align(Ui.text(o[1], Theme.font(14, on ? 700 : 400), ink), "center"),
          Ui.align(Ui.raw(o[2], Theme.font(12, 400), ink), "center"));
      Ui.onClick(c, () -> {
        depth = o[0];
        rerender();
      });
      depths.add(c);
    }
    body.add(Ui.col(8, Ui.fieldLabel("Estimated water depth"), depths));
    body.add(new Ui.Check("Storm drain appears blocked", blocked, v -> blocked = v));
    int len = note.getText().trim().length();
    boolean over = len > NOTE_LIMIT;
    Ui.Text count = Ui.raw(over ? T.f("{n} characters over the {limit} limit", "n", len - NOTE_LIMIT, "limit", NOTE_LIMIT) : note.getText().length() + "/" + NOTE_LIMIT,
        Theme.font(12, over ? 600 : 400), over ? () -> Theme.tw("rose-700") : W.SLATE600).right();
    if (note.getClientProperty("listening") == null) {
      note.putClientProperty("listening", true);
      note.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
        void u() {
          int l = note.getText().trim().length();
          note.putClientProperty("invalid", l > NOTE_LIMIT);
          countRef[0].setText(l > NOTE_LIMIT ? T.f("{n} characters over the {limit} limit", "n", l - NOTE_LIMIT, "limit", NOTE_LIMIT) : note.getText().length() + "/" + NOTE_LIMIT);
          countRef[0].color(l > NOTE_LIMIT ? () -> Theme.tw("rose-700") : W.SLATE600);
        }

        public void insertUpdate(javax.swing.event.DocumentEvent e) {
          u();
        }

        public void removeUpdate(javax.swing.event.DocumentEvent e) {
          u();
        }

        public void changedUpdate(javax.swing.event.DocumentEvent e) {
          u();
        }
      });
    }
    countRef[0] = count;
    body.add(Ui.col(8, Ui.fieldLabel("What did you see? (optional)"), note, count));
    Ui.Box photoBox = Ui.col(8, Ui.fieldLabel("Photo (optional, preview only)"),
        Ui.text("Each report gets an automated check: rainfall at the location, the description and, if attached, a Gemini review of the photo. The photo is resized and sent once for the check; avoid faces and number plates.",
            Theme.font(12, 400), W.SLATE600).lh(1.5));
    if (photo != null) {
      JComponent thumb = ReportsPage.photo(photo);
      if (thumb != null) thumb.setPreferredSize(new java.awt.Dimension(64, 64));
      Ui.IconBtn rm = new Ui.IconBtn("Trash2", 44, 16, () -> {
        photo = null;
        rerender();
      });
      photoBox.add(Ui.card(() -> null, W.BORDER, 12, 8, 0, Ui.row(12, thumb, Ui.flex(Ui.col(2, Ui.raw(photoName, Theme.font(14, 400), W.SLATE700).lines(1),
          Ui.text("A smaller copy is saved with the report", Theme.font(12, 400), W.SLATE600)), 1), rm)));
    } else {
      Ui.Btn choose = Ui.btn("Choose a photo", "ImageIcon", Ui.Kind.SECONDARY, this::pickPhoto);
      choose.customStroke = () -> Theme.ld("#cbd5e1", "#475569");
      Ui.Surface dashed = Ui.card(() -> null, () -> Theme.ld("#cbd5e1", "#475569"), 12, 0, 0, choose);
      dashed.dashed = true;
      choose.customStroke = () -> null;
      choose.customFill = () -> Ui.hover(choose) ? Theme.subtle() : null;
      dashed.pad(1);
      photoBox.add(dashed);
    }
    if (!imageError.isEmpty()) photoBox.add(Ui.text(imageError, Theme.font(12, 600), () -> Theme.tw("rose-700")));
    body.add(photoBox);
    body.add(Ui.card(() -> Theme.ld(Theme.tw("amber-50"), Theme.alpha(Theme.tw("amber-500"), 0.12)), null, 12, 12, 0,
        Ui.text("Reports are unverified and are not sent to emergency services. Only observe from a safe place.", Theme.font(12, 400),
            () -> Theme.ld(Theme.tw("amber-950"), Theme.tw("amber-100"))).lh(1.65)));
    if (!error.isEmpty()) body.add(Ui.text(error, Theme.font(14, 600), () -> Theme.tw("rose-700")));
    Ui.Btn cancel = Ui.secondary("Cancel", null, () -> modal.close()).disabled(busy);
    Ui.Btn save = Ui.primary(busy ? (stage.isEmpty() ? "Saving…" : stage) : "Check and save", "Plus", this::submit).disabled(busy);
    body.add(Ui.grid(n -> 2, 12, cancel, save));
  }

  final Ui.Text[] countRef = new Ui.Text[1];

  void rerender() {
    render();
    body.revalidate();
    body.repaint();
    if (modal != null) {
      modal.overlay.doLayout();
      modal.overlay.revalidate();
    }
  }

  void pickPhoto() {
    FileDialog fd = new FileDialog(Shell.frame, T.t("Choose a photo"), FileDialog.LOAD);
    fd.setFilenameFilter((dir, name) -> name.toLowerCase().matches(".*\\.(jpe?g|png|webp)$"));
    fd.setVisible(true);
    if (fd.getFile() == null) return;
    File f = new File(fd.getDirectory(), fd.getFile());
    imageError = "";
    try {
      if (f.length() > 5 * 1024 * 1024) throw new IllegalArgumentException();
      BufferedImage img = ImageIO.read(f);
      if (img == null) throw new IllegalArgumentException();
      photo = shrink(img);
      photoName = f.getName();
      if (photo == null) imageError = "Choose a JPG, PNG or WebP image under 5 MB.";
    } catch (Exception e) {
      imageError = "Choose a JPG, PNG or WebP image under 5 MB.";
    }
    rerender();
  }

  /** Downscale to at most 640 px and re-encode as JPEG (≤ 200 000 characters). */
  static String shrink(BufferedImage src) throws Exception {
    double sc = Math.min(1, 640.0 / Math.max(src.getWidth(), src.getHeight()));
    BufferedImage out = new BufferedImage((int) Math.round(src.getWidth() * sc), (int) Math.round(src.getHeight() * sc), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, out.getWidth(), out.getHeight());
    g.drawImage(src, 0, 0, out.getWidth(), out.getHeight(), null);
    g.dispose();
    for (float q : new float[] {0.75f, 0.6f, 0.45f}) {
      Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("jpeg");
      ImageWriter w = it.next();
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (MemoryCacheImageOutputStream os = new MemoryCacheImageOutputStream(bytes)) {
        w.setOutput(os);
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(q);
        w.write(null, new IIOImage(out, null, null), p);
      }
      w.dispose();
      String url = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
      if (url.length() <= 200_000) return url;
    }
    return null;
  }

  void submit() {
    error = "";
    String text = note.getText().trim();
    if (text.length() > NOTE_LIMIT || !imageError.isEmpty()) return;
    if (text.matches("(?s).*[<>].*")) {
      error = T.t("Remove angle brackets from the description.");
      rerender();
      return;
    }
    busy = true;
    stage = photo != null ? "Checking photo and report…" : "Checking report…";
    rerender();
    Demo.Zone z = Demo.zone(zone);
    Map<String, Object> check = Json.map("reportType", "FLOODING", "depthCm", Integer.parseInt(depth), "description", text, "lat", z.lat(), "lng", z.lng(),
        "blocked", blocked, "photo", photo == null ? null : Json.map("mime", "image/jpeg", "data", photo.substring(photo.indexOf(',') + 1)));
    Api.async(() -> Json.obj(Json.get(Api.post("/ai/verify", check), "data")), verification -> {
      stage = "Saving…";
      rerender();
      Store.addReport(Json.map("zone", zone, "cm", Integer.parseInt(depth), "blocked", blocked, "note", text, "photo", photo, "verification", verification),
          () -> modal.close(), msg -> {
            busy = false;
            stage = "";
            error = msg;
            rerender();
          });
    }, e -> {
      busy = false;
      stage = "";
      error = e.getMessage();
      rerender();
    });
  }
}
