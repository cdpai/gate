package cdpai.gate.trial;

import java.nio.file.*;

import leasegate.core.access.PassphraseGate;

/// For a CI runner only: gives a machine with no cdpgate yet a passphrase, settings naming a browser and
/// a scratch profile folder with one profile, "Work". Refuses to touch an existing home.
/// Arguments: passphrase, browser exe, scratch user-data folder.
public final class PrepareTrialHome {

    public static void main(String[] args) throws Exception {
        var home = Path.of(System.getProperty("user.home"), "cdpai", "gate");
        if (Files.exists(home.resolve("settings.toml"))) throw new IllegalStateException("not on a machine that already has " + home);
        Files.createDirectories(home);
        var data = Files.createDirectories(Path.of(args[2]).toAbsolutePath());
        Files.createDirectories(data.resolve("Default"));
        Files.writeString(data.resolve("Local State"), "{\"profile\":{\"info_cache\":{\"Default\":{\"name\":\"Work\"}},\"last_active_profiles\":[\"Default\"],\"last_used\":\"Default\"}}");
        Files.writeString(home.resolve("settings.toml"), "[browser]\nexe = '" + args[1] + "'\nuserDataDir = '" + data + "'\n\n[gate]\npipe = 'cdpai-gate'\n");
        new PassphraseGate(home.resolve("passphrase.json")).setInitialPassphrase(args[0]);
        System.out.println("prepared " + home);
    }
}
