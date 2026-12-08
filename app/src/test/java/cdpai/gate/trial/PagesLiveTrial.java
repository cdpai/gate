package cdpai.gate.trial;

import java.nio.file.*;

import com.fasterxml.jackson.databind.ObjectMapper;

import cdpai.gate.GateServer;
import cdpai.gate.browser.*;
import cdpai.gate.client.*;

import static cdpai.gate.trial.Checks.check;

/// `cdpg admin pages`, as built, against a live gate on a new scratch profile folder (never the real one).
/// java --enable-native-access=ALL-UNNAMED -cp <cp> cdpai.gate.trial.PagesLiveTrial <vivaldi.exe> <empty-scratch-dir> <cdpg.jar>
public class PagesLiveTrial {

    public static void main(String[] a) throws Exception {
        var udd = Path.of(a[1]).toAbsolutePath();
        Files.createDirectories(udd);
        Files.writeString(udd.resolve("Local State"),
            "{\"profile\":{\"info_cache\":{\"Default\":{\"name\":\"Work\"}},\"last_active_profiles\":[\"Default\"],\"last_used\":\"Default\"}}");
        var pipe = "cdpai-gate-pagestrial";
        var browser = new BrowserSupervisor(new GateSettings(a[0], udd.toString(), pipe));
        var keyed = Files.createTempFile("keyed", ".json");
        Files.writeString(keyed, "[]");
        var server = new GateServer(browser, pipe, new ScriptedApproval(), keyed);
        Thread.ofPlatform().daemon().start(server::run);
        check("scratch browser started", browser.start(b -> BrowserSupervisor.ExistingBrowserPrompt.Choice.CANCEL));
        try (var c = GateClient.connect(pipe, "trial", ScopeRequest.UNSCOPED, null)) {
            c.send("{\"id\":1,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"https://example.com/\"}}");
            Thread.sleep(4000);
            var p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "--enable-native-access=ALL-UNNAMED", "-jar", a[2],
                "admin", "pages", "--profiles", "Work", "--pipe", pipe).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            var out = new String(p.getInputStream().readAllBytes());
            check("exit 0", p.waitFor() == 0);
            System.out.println(out);
            var named = false;
            for (var row : new ObjectMapper().readTree(out))
                for (var t : row.path("tabs"))
                    named |= t.path("url").asText().equals("https://example.com/") && t.path("title").asText().equals("Example Domain")
                        && ProcessHandle.of(row.path("pid").asLong()).isPresent();
            check("the tab is named on a live pid", named);
            check("no internals page is left or listed", !out.contains("process-internals"));
        } finally {
            browser.quitBrowser();
            Thread.sleep(1500);
        }
        System.exit(Checks.summary());
    }
}
