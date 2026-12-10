package cdpai.gate.browser;

import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.ArrayList;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.sun.nio.file.ExtendedOpenOption;

import cdpai.gate.hub.TargetInventory;
import static cdpai.gate.trial.Checks.check;
import static cdpai.gate.trial.Checks.summary;

/// PRP 0002. Two profiles are open in the browser and two contexts are unbound: the disk cannot say which
/// context is which, so tryIdentify fails closed -- for good. A request naming one of the profiles must
/// still bind it, from the browser's own answer: a blank tab handed to that profile appears in its context.
/// The first check FAILS on the build before this change (open() answered false).
/// Windows only (the evidence is a held file); run: java -cp "target\classes;target\test-classes;<deps>" cdpai.gate.browser.ProfileBindByTabTrial
public final class ProfileBindByTabTrial {

    public static void main(String[] a) throws Exception {
        var udd = Files.createTempDirectory("cdpgate-bt");
        Files.writeString(udd.resolve("Local State"), """
            {"profile":{"info_cache":{"Default":{"name":"Work"},"Profile 1":{"name":"Home"}},
             "last_active_profiles":["Default","Profile 1"],"last_used":"Default"}}""");
        for (var d : new String[]{"Default", "Profile 1"}) {
            Files.createDirectories(udd.resolve(d).resolve("Network"));
            Files.writeString(udd.resolve(d).resolve("Network").resolve("Cookies"), "x");
        }
        var settings = new GateSettings("vivaldi.exe", udd.toString(), null);
        var profiles = new ProfileMap();
        profiles.setProfiles(LocalState.read(udd).profiles());
        var inv = new TargetInventory();
        var loader = new ProfileLoader(settings, profiles, inv);

        // Both profiles hold their cookie store; each has one window (a context) nobody has labelled.
        try (var work = hold(udd, "Default"); var home = hold(udd, "Profile 1")) {
            put(inv, "T-A1", "CTX-A");
            put(inv, "T-B1", "CTX-B");
            loader.tryIdentify("CTX-A");
            check("two open profiles, two unbound contexts: the disk alone binds nothing (fails closed)",
                !profiles.isBound("CTX-A") && !profiles.isBound("CTX-B"));

            // The "browser": a blank tab handed to Profile 1 appears in CTX-B.
            var commands = new ArrayList<java.util.List<String>>();
            var closed = new ArrayList<String>();
            loader.closeTab = closed::add;
            loader.launcher = cmd -> {
                commands.add(cmd);
                try { put(inv, "T-B2", "CTX-B"); } catch (Exception e) { throw new IllegalStateException(e); }
            };
            var ok = loader.open("Profile 1");
            check("open(Home) answers true", ok);
            check("Home is bound to CTX-B, the context the blank tab appeared in (got " + profiles.contextOf("Profile 1").orElse("none") + ")",
                "CTX-B".equals(profiles.contextOf("Profile 1").orElse(null)));
            check("Work stays unbound: nothing was guessed for it", profiles.contextOf("Default").isEmpty());
            check("the hand-off named Home and a blank page", commands.size() == 1
                && commands.getFirst().contains("--profile-directory=Profile 1") && commands.getFirst().contains("about:blank"));
            check("the helper tab is closed again, Home's own tab is not", closed.equals(java.util.List.of("T-B2")));

            // A tab that lands in a context already owned by another profile is not trusted.
            profiles.bind("CTX-A", "Default", false);
            profiles.unbind("CTX-B");
            put(inv, "T-C1", "CTX-C");   // CTX-B and CTX-C unbound: still ambiguous, so the tab route is taken
            loader.launcher = cmd -> { try { put(inv, "T-A2", "CTX-A"); } catch (Exception e) { throw new IllegalStateException(e); } };
            check("a blank tab that appears in a context owned by another profile binds nothing", !loader.open("Profile 1"));
            check("and Work keeps its own context", "CTX-A".equals(profiles.contextOf("Default").orElse(null)));
        }
        System.exit(summary());
    }

    static FileChannel hold(Path udd, String dir) throws Exception {
        return FileChannel.open(udd.resolve(dir).resolve("Network").resolve("Cookies"), StandardOpenOption.READ, StandardOpenOption.WRITE,
            ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE, ExtendedOpenOption.NOSHARE_DELETE);
    }

    static void put(TargetInventory inv, String id, String ctx) throws Exception {
        JsonNode info = JsonNodeFactory.instance.objectNode().put("targetId", id).put("type", "page")
            .put("url", "about:blank").put("title", "t").put("browserContextId", ctx);
        var m = TargetInventory.class.getDeclaredMethod("put", JsonNode.class);
        m.setAccessible(true);
        m.invoke(inv, info);
    }
}
