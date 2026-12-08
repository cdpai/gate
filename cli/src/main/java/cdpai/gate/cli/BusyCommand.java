package cdpai.gate.cli;

import java.util.concurrent.Callable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import cdpai.gate.client.GateClient;
import cdpai.gate.client.GateDeniedException;

/// For a program about to disturb the browser (a memory trimmer, say): is anything driving it through
/// cdpgate now? Built on the two ungated questions, so it never opens a window, a tray or a browser.
@Command(name = "busy", description = {"Is a program connected to the browser through cdpgate right now? (no approval needed)",
    "Exit 0 = not busy, 10 = busy, 3 = cdpgate cannot say (not running, or that browser is not under it), 4 = no answer in time."})
final class BusyCommand implements Callable<Integer> {

    static final int IDLE = 0, BUSY = 10, UNKNOWN = 3, LATE = 4;
    static final ObjectMapper M = new ObjectMapper();

    @Parameters(index = "0", paramLabel = "<browser>", description = "the browser asked about, e.g. vivaldi") String browser;
    @Option(names = "--pipe", defaultValue = GateClient.PIPE_NAME) String pipe;
    @Option(names = "--timeout", defaultValue = "3000", description = "ms to wait for cdpgate (default: ${DEFAULT-VALUE})") long timeoutMs;
    @Option(names = "--json", description = "Print one JSON object") boolean json;

    @Override public Integer call() {
        var watchdog = Thread.ofVirtual().start(() -> {
            try { Thread.sleep(timeoutMs); } catch (InterruptedException e) { return; }
            System.exit(print(unknown(browser, "no answer from cdpgate within " + timeoutMs + " ms"), LATE));
        });
        try {
            var answer = judge(browser, GateClient.profiles(pipe), GateClient.grants(pipe));
            watchdog.interrupt();
            return print(answer, !answer.has("busy") ? UNKNOWN : answer.get("busy").asBoolean() ? BUSY : IDLE);
        } catch (RuntimeException e) {
            watchdog.interrupt();
            return print(unknown(browser, e instanceof GateDeniedException ? e.getMessage() : e.toString()), UNKNOWN);
        }
    }

    /// No "busy" field means cdpgate does not know: the caller then decides by its own rules.
    static ObjectNode judge(String browser, JsonNode profiles, JsonNode grants) {
        var managed = profiles.path("browser").asText();
        if (!managed.equalsIgnoreCase(browser)) return unknown(browser, "cdpgate manages " + managed + ", not " + browser);
        if (!profiles.path("running").asBoolean()) return unknown(browser, browser + " is not running under cdpgate");
        if (!grants.path("grants").isArray()) return unknown(browser, "cdpgate did not list its approvals");
        var live = 0;
        for (var g : grants.path("grants")) live += g.path("live").asInt();
        return M.createObjectNode().put("app", browser).put("busy", live > 0).put("connections", live)
            .put("reason", live > 0 ? live + " live connection(s) through cdpgate" : "nothing is connected through cdpgate");
    }

    static ObjectNode unknown(String browser, String reason) { return M.createObjectNode().put("app", browser).put("reason", reason); }

    int print(ObjectNode answer, int code) {
        var state = !answer.has("busy") ? "unknown" : answer.get("busy").asBoolean() ? "busy" : "not busy";
        System.out.println(json ? answer.toString() : state + ": " + answer.path("reason").asText());
        return code;
    }
}
