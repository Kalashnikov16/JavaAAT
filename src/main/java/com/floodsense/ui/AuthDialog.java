package com.floodsense.ui;

import com.floodsense.core.Json;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.JPasswordField;

/** Sign in / create account dialog (components/AuthDialog.tsx). */
public final class AuthDialog {
  boolean register, busy;
  String error = "";
  final Ui.Field name = new Ui.Field("", null), email = new Ui.Field("", null);
  final JPasswordField password = new JPasswordField();
  final Ui.Box body = Ui.col(16);
  Shell.Modal modal;
  final Consumer<Map<String, Object>> onSignedIn;

  AuthDialog(Consumer<Map<String, Object>> onSignedIn) {
    this.onSignedIn = onSignedIn;
    password.setOpaque(false);
    password.setBorder(new Ui.FieldBorder(11, 14, 12));
    password.setFont(Theme.font(14, 400));
    password.setForeground(Theme.fieldText());
    password.setCaretColor(Theme.fieldText());
    password.addActionListener(e -> submit());
    email.addActionListener(e -> submit());
  }

  public static void open(Consumer<Map<String, Object>> onSignedIn) {
    AuthDialog d = new AuthDialog(onSignedIn);
    d.render();
    d.modal = Shell.modal("Report a condition", "Sign in to report", "Reports are reviewed before they change street conditions.", d.body, 440);
  }

  void render() {
    body.removeAll();
    if (register) body.add(Ui.labelled("Name", name, null));
    body.add(Ui.labelled("Email", email, null));
    Ui.Box pw = Ui.col(8, Ui.fieldLabel("Password"), password);
    if (register) pw.add(Ui.text("At least 12 characters.", Theme.font(12, 400), W.SLATE600));
    body.add(pw);
    if (!error.isEmpty()) body.add(Ui.text(error, Theme.font(14, 600), () -> Theme.tw("rose-700")));
    body.add(Ui.primary(busy ? "Please wait…" : register ? "Create account" : "Sign in", null, this::submit).disabled(busy));
    Ui.Btn toggle = Ui.btn(register ? "Already registered? Sign in" : "New contributor? Create an account", null, Ui.Kind.GHOST, () -> {
      register = !register;
      error = "";
      rerender();
    });
    toggle.customText = W.BLUE700;
    body.add(Ui.align(toggle, "center"));
  }

  void rerender() {
    render();
    body.revalidate();
    body.repaint();
    if (modal != null) {
      modal.overlay.revalidate();
      modal.overlay.repaint();
    }
  }

  void submit() {
    if (busy) return;
    String pw = new String(password.getPassword());
    if (register && pw.length() < 12) {
      error = T.t("Use at least 12 characters for your password");
      rerender();
      return;
    }
    busy = true;
    error = "";
    rerender();
    Map<String, Object> req = register ? Json.map("name", name.getText().trim(), "email", email.getText().trim(), "password", pw)
        : Json.map("email", email.getText().trim(), "password", pw);
    String path = register ? "/auth/register" : "/auth/login";
    Api.async(() -> Api.post(path, req), res -> {
      Api.token = (String) Json.get(res, "token");
      Api.user = Json.obj(Json.get(res, "user"));
      password.setText("");
      modal.close();
      onSignedIn.accept(Api.user);
    }, e -> {
      busy = false;
      error = T.t(e.getMessage());
      rerender();
    });
  }
}
