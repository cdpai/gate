package cdpai.gate.trial;

import javafx.application.Platform;

import leasegate.frame.GateIcons;
import leasegate.frame.TrayGlow;
import littlejlib.fxtray.FxTray;

/// On a runner: the gates' tray as TrayShell makes it (the state drawing, the icon, a notification), on
/// whatever platform runs it. Exits non-zero when the tray cannot be installed or anything throws.
public final class TrayMacTrial {

    public static void main(String[] args) throws Exception {
        var failed = new java.util.concurrent.atomic.AtomicBoolean();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { e.printStackTrace(); failed.set(true); });
        Platform.startup(() -> {});
        Platform.setImplicitExit(false);
        var icons = GateIcons.leasegate();
        var tray = new FxTray[1];
        run(() -> {
            tray[0] = FxTray.of("trial").icon((size, theme) -> TrayGlow.picture(icons.tray(false, size), size, "#2e6da8", TrayGlow.State.OPEN, false, 3))
                .status(() -> "trial").items(() -> java.util.List.of(FxTray.item("Nothing", () -> {}))).enterRuns(false);
            if (!tray[0].install()) throw new IllegalStateException("no system tray");
        });
        Thread.sleep(3000);
        tray[0].balloon("trial", "a notification", true, null);
        tray[0].refresh();
        Thread.sleep(3000);
        tray[0].remove();
        Thread.sleep(1000);
        System.out.println(failed.get() ? "FAILED" : "tray installed, drawn, notified and removed");
        System.exit(failed.get() ? 1 : 0);
    }

    static void run(Runnable r) throws Exception {
        var done = new java.util.concurrent.CompletableFuture<Void>();
        Platform.runLater(() -> { try { r.run(); done.complete(null); } catch (Throwable e) { done.completeExceptionally(e); } });
        done.get();
    }
}
