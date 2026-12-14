package cdpai.gate;

import java.util.Arrays;

import cdpai.gate.ui.GateApp;

/// Plain launcher, deliberately NOT the Application subclass: JavaFX refuses to launch from a
/// shaded jar when main() lives directly on the class that extends Application (see the java
/// guidelines: a second, plain Main is needed for reflection to see the JavaFX modules properly).
/// `reset-passphrase` is a command line verb and never starts the window.
public final class GateMain {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("reset-passphrase")) System.exit(ResetPassphrase.run(Arrays.asList(args).subList(1, args.length)));
        GateApp.main(args);
    }
}
