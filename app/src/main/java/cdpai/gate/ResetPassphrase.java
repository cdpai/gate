package cdpai.gate;

import module java.base;

import cdpai.gate.browser.GateSettings;
import cdpai.gate.client.GateClient;

/// `cdpgate reset-passphrase`, for a forgotten passphrase. cdpgate keeps only its hash and no secret
/// under it, so a reset loses nothing. After the person confirms, the hash file is moved aside (kept
/// as `<name>.reset-<time>`), a cdpgate still waiting at its unlock box is stopped, and cdpgate is
/// started again, which asks for a new passphrase. An unlocked cdpgate is left alone: its tray has
/// "Reset passphrase…". The trial options of GateApp are taken too and passed on when it starts.
public final class ResetPassphrase {

    static final Path HOME = Path.of(System.getProperty("user.home"), "cdpai", "gate");
    static final Set<String> OPTIONS = Set.of("--user-data-dir", "--pipe", "--passphrase-store", "--keyed-store");

    public static int run(List<String> args) {
        if (args.size() % 2 != 0 || !IntStream.range(0, args.size()).filter(i -> i % 2 == 0).allMatch(i -> OPTIONS.contains(args.get(i)))) {
            System.err.println("usage: cdpgate reset-passphrase");
            return 2;
        }
        var store = option(args, "--passphrase-store").map(Path::of).orElse(HOME.resolve("passphrase.json"));
        var pipe = option(args, "--pipe").orElseGet(() -> GateSettings.load().pipe());
        var files = Stream.of(store, pbkdf2(store)).filter(Files::exists).toList();
        if (files.isEmpty()) {
            System.out.println("cdpgate has no passphrase set: it asks for one when it starts.");
            return 0;
        }
        if (unlockedGateRuns(pipe)) {
            System.out.println("cdpgate is running and unlocked: use its tray menu, Reset passphrase..., or quit cdpgate and run this again.");
            return 1;
        }
        var waiting = UnlockWaiting.process(store);
        System.out.println("Reset cdpgate's passphrase?");
        System.out.println("  It protects no stored secret, so nothing else is lost. cdpgate then starts and asks for a new one.");
        waiting.ifPresent(p -> System.out.println("  The cdpgate waiting for the old passphrase (pid " + p.pid() + ") is closed first."));
        System.out.println("  The old file is kept beside it, renamed to " + files.getFirst().getFileName() + ".reset-<time>.");
        System.out.print("Type yes to reset: ");
        System.out.flush();
        if (!"yes".equalsIgnoreCase(Objects.requireNonNullElse(answer(), "").trim())) {
            System.out.println("Not reset.");
            return 1;
        }
        waiting.ifPresent(ResetPassphrase::stop);
        UnlockWaiting.clear(store);
        var stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        for (var f : files) {
            var kept = f.resolveSibling(f.getFileName() + ".reset-" + stamp);
            try { Files.move(f, kept); } catch (IOException e) { System.err.println("could not move " + f + ": " + e.getMessage()); return 1; }
            System.out.println("moved " + f.getFileName() + " to " + kept.getFileName());
        }
        System.out.println(start(args, store.resolveSibling("reset-start.log")) ? "cdpgate is starting: set the new passphrase in its window."
            : "Start cdpgate: it asks for a new passphrase.");
        return 0;
    }

    static Optional<String> option(List<String> args, String name) {
        var i = args.indexOf(name);
        return i < 0 ? Optional.empty() : Optional.of(args.get(i + 1));
    }

    /// PassphraseGate keeps its PBKDF2 hash beside the store file, never in it.
    static Path pbkdf2(Path store) {
        return store.resolveSibling(store.getFileName().toString().replaceFirst("\\.json$", "") + ".pbkdf2.json");
    }

    static boolean unlockedGateRuns(String pipe) {
        try { GateClient.profiles(pipe); return true; } catch (Exception e) { return false; }
    }

    static String fileName(String command) {
        return Path.of(command).getFileName().toString().toLowerCase(Locale.ROOT);
    }

    static void stop(ProcessHandle p) {
        p.destroy();
        try { p.onExit().get(5, TimeUnit.SECONDS); } catch (Exception e) { p.destroyForcibly(); }
        System.out.println("closed the cdpgate that was waiting for the old passphrase (pid " + p.pid() + ")");
    }

    static String answer() {
        var c = System.console();
        if (c != null) return c.readLine();
        try { return new BufferedReader(new InputStreamReader(System.in)).readLine(); } catch (IOException e) { return null; }
    }

    /// Only from the cdpgate launcher itself: a trial run from a jar has no program to start again.
    static boolean start(List<String> args, Path log) {
        var exe = ProcessHandle.current().info().command().filter(c -> fileName(c).startsWith("cdpgate"));
        if (exe.isEmpty()) return false;
        var cmd = new ArrayList<>(List.of(exe.get()));
        cmd.addAll(args);
        var nul = new File(System.getProperty("os.name").startsWith("Windows") ? "NUL" : "/dev/null");
        try {
            new ProcessBuilder(cmd).redirectInput(ProcessBuilder.Redirect.from(nul)).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start();
            return true;
        } catch (IOException e) {
            System.err.println("could not start cdpgate: " + e.getMessage());
            return false;
        }
    }

    private ResetPassphrase() {}
}
