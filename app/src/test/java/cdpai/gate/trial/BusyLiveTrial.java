package cdpai.gate.trial;

import java.nio.file.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import cdpai.gate.GateServer;
import cdpai.gate.browser.*;
import cdpai.gate.client.*;

import static cdpai.gate.trial.Checks.check;

/// `cdpg busy`, as built, against a live gate on a new scratch profile folder (never the real one).
/// java --enable-native-access=ALL-UNNAMED -cp <cp> cdpai.gate.trial.BusyLiveTrial <vivaldi.exe> <empty-scratch-dir> <cdpg.jar>
public class BusyLiveTrial {

    static final String PIPE = "cdpai-gate-busytrial";
    static String jar;

    record Answer(int exit, JsonNode json, long ms) {}

    public static void main(String[] a) throws Exception {
        var udd = Path.of(a[1]).toAbsolutePath();
        jar = a[2];
        Files.createDirectories(udd);
        Files.writeString(udd.resolve("Local State"),
            "{\"profile\":{\"info_cache\":{\"Default\":{\"name\":\"Work\"}},\"last_active_profiles\":[\"Default\"],\"last_used\":\"Default\"}}");

        var none = busy("vivaldi");
        check("no cdpgate: exit 3, no busy field " + none, none.exit() == 3 && !none.json().has("busy"));

        var browser = new BrowserSupervisor(new GateSettings(a[0], udd.toString(), PIPE));
        var keyed = Files.createTempFile("keyed", ".json");
        Files.writeString(keyed, "[]");
        var approval = new ScriptedApproval();
        var server = new GateServer(browser, PIPE, approval, keyed);
        Thread.ofPlatform().daemon().start(server::run);

        var stopped = busy("vivaldi");
        check("browser not started: exit 3 " + stopped, stopped.exit() == 3 && !stopped.json().has("busy"));
        check("asking did not start a browser", browser.state() == BrowserSupervisor.State.STOPPED);

        check("scratch browser started", browser.start(b -> BrowserSupervisor.ExistingBrowserPrompt.Choice.CANCEL));
        try {
            var idle = busy("vivaldi");
            check("nothing connected: exit 0, busy false " + idle, idle.exit() == 0 && !idle.json().path("busy").asBoolean(true));
            var other = busy("msedge");
            check("another browser: exit 3 " + other, other.exit() == 3 && !other.json().has("busy"));
            try (var c = GateClient.connect(PIPE, "trial", ScopeRequest.UNSCOPED, null)) {
                var held = busy("Vivaldi");
                check("one connection: exit 10, busy true " + held, held.exit() == 10 && held.json().path("busy").asBoolean());
            }
            Thread.sleep(1000);
            var after = busy("vivaldi");
            check("disconnected: exit 0 again " + after, after.exit() == 0);
            check("asking needed no approval", approval.asked.size() == 1);
        } finally {
            browser.quitBrowser();
            Thread.sleep(1500);
        }
        System.exit(Checks.summary());
    }

    static Answer busy(String name) throws Exception {
        var t = System.currentTimeMillis();
        var p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "--enable-native-access=ALL-UNNAMED", "-jar", jar,
            "busy", name, "--json", "--pipe", PIPE).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var out = new String(p.getInputStream().readAllBytes());
        return new Answer(p.waitFor(), new ObjectMapper().readTree(out), System.currentTimeMillis() - t);
    }
}
