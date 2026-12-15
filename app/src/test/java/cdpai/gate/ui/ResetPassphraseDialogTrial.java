package cdpai.gate.ui;

import module java.base;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.stage.*;

import leasegate.core.access.PassphraseGate;
import leasegate.frame.*;

/// PRP 0012: the tray's "Reset passphrase…" on a scratch gate. Esc on the question keeps the old
/// passphrase; F2 then two different entries keeps it too; F2 then matching entries sets the new one,
/// and a gate read again from the file has it.
/// java -cp <test classpath> cdpai.gate.ui.ResetPassphraseDialogTrial
public final class ResetPassphraseDialogTrial {

    public static void main(String[] args) throws Exception {
        Platform.startup(() -> {});
        Platform.setImplicitExit(false);
        var store = Files.createTempDirectory("cdpgate-reset").resolve("passphrase.json");
        var gate = new PassphraseGate(store);
        gate.setInitialPassphrase("old-pass");
        var brand = new Brand("cdpgate", "#E5383B", new GateIcons(GateApp.class, "cdpgate"));

        var run = open(gate, brand);
        press(window("reset the passphrase"), KeyCode.ESCAPE);
        run.get(10, TimeUnit.SECONDS);
        check(gate.verify("old-pass"), "Esc on the question keeps the old passphrase");

        run = open(gate, brand);
        press(window("reset the passphrase"), KeyCode.F2);
        var set = window("set a new passphrase");
        fill(set, "new-pass", "other-pass", "", true);
        check(gate.verify("old-pass") && set.isShowing(), "two different entries change nothing and the window stays");
        var told = noticed("The new passphrase is set.");
        fill(set, "new-pass", "new-pass", "in the office vault", false);
        enter(set);
        for (var i = 0; i < 100 && !(told.isDone() && gate.verify("new-pass")); i++) Thread.sleep(100);
        check(told.isDone(), "the notice says the new passphrase is set");
        check(gate.verify("new-pass") && !gate.verify("old-pass"), "matching entries set the new passphrase");
        var reread = new PassphraseGate(store);
        check(reread.verify("new-pass") && reread.hint().equals("in the office vault"), "the new passphrase and its hint are on disk");
        System.out.println("PASS");
        System.exit(0);
    }

    /// Completes when a window showing `text` appears. The notice then waits for a person's Esc, inside
    /// the window that opened it, where no queued work of this trial runs any more: so the trial checks
    /// what it needs (the notice, the gate, the file) and ends without answering it.
    static CompletableFuture<Void> noticed(String text) throws Exception {
        var seen = new CompletableFuture<Void>();
        fx(() -> {
            Window.getWindows().addListener((javafx.collections.ListChangeListener<Window>) c -> {
                while (c.next()) c.getAddedSubList().forEach(w -> w.addEventHandler(WindowEvent.WINDOW_SHOWN, e -> {
                    if (w.getScene() != null && texts(w.getScene().getRoot()).contains(text)) seen.complete(null);
                }));
            });
            return null;
        });
        return seen;
    }

    static CompletableFuture<Void> open(PassphraseGate gate, Brand brand) {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> { ResetPassphraseDialog.show(gate, brand); done.complete(null); });
        return done;
    }

    /// The showing window whose scene mentions the subtitle; waits for it, then for the keys to arm.
    static Stage window(String subtitle) throws Exception {
        for (var i = 0; i < 100; i++) {
            var found = fx(() -> Window.getWindows().stream().filter(Window::isShowing).filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(s -> s.getScene() != null && texts(s.getScene().getRoot()).contains(subtitle)).reduce((a, b) -> b).orElse(null));
            if (found != null) { Thread.sleep(3000); return found; }
            Thread.sleep(100);
        }
        throw new IllegalStateException("no window: " + subtitle);
    }

    static Set<String> texts(Node n) {
        var out = new HashSet<String>();
        if (n instanceof Labeled l && l.getText() != null) out.add(l.getText());
        if (n instanceof Parent p) p.getChildrenUnmodifiable().forEach(c -> out.addAll(texts(c)));
        return out;
    }

    static void press(Stage s, KeyCode key) throws Exception {
        fx(() -> {
            var target = s.getScene().getFocusOwner() != null ? s.getScene().getFocusOwner() : s.getScene().getRoot();
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", key, false, false, false, false));
            return null;
        });
        Thread.sleep(500);
    }

    /// `submit` presses the button from here; that is only safe when it opens no further window.
    static void fill(Stage s, String fresh, String again, String hint, boolean submit) throws Exception {
        fx(() -> {
            var secrets = all(s.getScene().getRoot(), SecretField.class);
            secrets.get(0).setText(fresh);
            secrets.get(1).setText(again);
            all(s.getScene().getRoot(), TextField.class).stream().filter(t -> t.getPromptText() != null && t.getPromptText().startsWith("e.g."))
                .findFirst().orElseThrow().setText(hint);
            if (submit) all(s.getScene().getRoot(), Button.class).stream().filter(b -> b.getText().contains("Set passphrase")).findFirst().orElseThrow().fire();
            return null;
        });
        Thread.sleep(500);
    }

    /// A real Enter through the operating system's input queue, for the default button. Pressed from
    /// queued FX work, a button that opens a window waiting for its answer stops all further queued work
    /// (pulses included); a key from the input queue does not.
    static void enter(Stage s) throws Exception {
        fx(() -> { s.toFront(); s.requestFocus(); return null; });
        Thread.sleep(700);
        fx(() -> {
            if (!s.isFocused()) throw new IllegalStateException("the window does not have the focus: no key is sent, it would go to another program");
            var robot = new javafx.scene.robot.Robot();
            robot.keyPress(KeyCode.ENTER);
            robot.keyRelease(KeyCode.ENTER);
            return null;
        });
        Thread.sleep(1500);
    }

    static <T> List<T> all(Node n, Class<T> type) {
        var out = new ArrayList<T>();
        if (type.isInstance(n)) out.add(type.cast(n));
        if (n instanceof Parent p) p.getChildrenUnmodifiable().forEach(c -> out.addAll(all(c, type)));
        return out;
    }

    static <T> T fx(Callable<T> c) throws Exception {
        var f = new CompletableFuture<T>();
        Platform.runLater(() -> { try { f.complete(c.call()); } catch (Exception e) { f.completeExceptionally(e); } });
        return f.get(10, TimeUnit.SECONDS);
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) { System.out.println("FAIL"); System.exit(1); }
    }
}
