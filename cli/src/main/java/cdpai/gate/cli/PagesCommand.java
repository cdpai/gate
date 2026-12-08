package cdpai.gate.cli;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import picocli.CommandLine.Command;

/// What each page process holds. Only the browser's own internals pages know it, and they speak for one
/// profile, so they are read in hidden targets (never in the tab bar). A hidden target can only be made
/// in the browser's last-used profile; for any other one cdpgate would open a window, so this refuses.
@Command(name = "pages", description = {"Tabs and extensions of each page (renderer) process of ONE profile, as JSON. Changes nothing, shows nothing.",
    "Needs exactly one --profiles, and works only while that profile is the one last used. Processes of other profiles come out empty."})
final class PagesCommand extends AdminBase {

    static final Pattern CONTENTS = Pattern.compile("^WebContents: (.*), \\d+ active frames?"),
        FRAME = Pattern.compile("Frame\\[(\\d+):\\d+\\].*\\| url: (\\S+)");
    static final String VIVALDI_UI = "chrome-extension://mpognobbkildjkofajifpdfhcoklimli/";
    static final String
        TEXT = "(()=>{const w=n=>{let t=n.shadowRoot?w(n.shadowRoot):'';for(const c of n.childNodes){if(c.nodeType===3){const s=c.textContent.trim();if(s)t+=s+'\\n'}"
            + "else if(c.nodeType===1&&c.tagName!=='STYLE'&&c.tagName!=='SCRIPT')t+=w(c)}return t};return w(document.body)})()",
        EXTENSIONS = "chrome.developerPrivate.getExtensionsInfo().then(l=>JSON.stringify(l.flatMap(e=>(e.views||[]).map(v=>({process:v.renderProcessId,name:e.name})))))";

    @Override JsonNode run(BrowserAdmin a) throws Exception {
        requireLastUsed(a);
        var rows = new TreeMap<Integer, ObjectNode>();
        var clients = clientIds(a);
        clients.forEach((client, pid) -> {
            var row = BrowserAdmin.M.createObjectNode().put("pid", pid).put("clientId", client);
            row.putArray("tabs");
            row.putArray("frames");
            row.putArray("extensions");
            rows.put(client, row);
        });
        addFrames(rows, read(a, "chrome://process-internals/#web-contents", TEXT, "WebContents:"));
        for (var v : BrowserAdmin.M.readTree(read(a, "chrome://extensions/", EXTENSIONS, "[")))
            if (rows.get(v.path("process").asInt()) instanceof ObjectNode row) addOnce(row, "extensions", v.path("name").asText());
        return BrowserAdmin.M.createArrayNode().addAll(rows.values());
    }

    @Override void print(JsonNode rows) { System.out.println(rows); }

    void requireLastUsed(BrowserAdmin a) throws IOException {
        var approved = a.client.grant().path("profiles");
        if (gate.profiles == null || approved.size() != 1) throw new IOException("pages needs exactly one profile: --profiles <name>");
        var current = a.browser("Target.getBrowserContexts").path("defaultBrowserContextId").asText("");
        if (!current.equals(approved.get(0).path("contextId").asText("-")))
            throw new IOException("profile " + approved.get(0).path("name").asText() + " is not the one last used, so it cannot be read without opening a window; nothing was opened");
    }

    /// The internals pages name a process by its client id, which is on that process's command line.
    static Map<Integer, Long> clientIds(BrowserAdmin a) throws Exception {
        var pids = new ArrayList<String>();
        for (var p : a.browser("SystemInfo.getProcessInfo").path("processInfo"))
            if (p.path("type").asText().equalsIgnoreCase("renderer")) pids.add(p.path("id").asText());
        var out = new HashMap<Integer, Long>();
        if (pids.isEmpty()) return out;
        var cmd = System.getProperty("os.name").toLowerCase().contains("win")
            ? new String[] {"powershell", "-NoProfile", "-Command", "Get-CimInstance Win32_Process -Filter 'ProcessId=" + String.join(" or ProcessId=", pids)
                + "' | % { [string]$_.ProcessId + ' ' + $_.CommandLine }"}
            : new String[] {"ps", "-ww", "-o", "pid=,command=", "-p", String.join(",", pids)};
        var p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        var id = Pattern.compile("^\\s*(\\d+) .*--renderer-client-id=(\\d+)");
        for (var line : new String(p.getInputStream().readAllBytes()).split("\\R")) {
            var m = id.matcher(line);
            if (m.find()) out.put(Integer.parseInt(m.group(2)), Long.parseLong(m.group(1)));
        }
        return out;
    }

    /// Opens a hidden target, waits until the expression's answer holds `marker`, and always closes it.
    static String read(BrowserAdmin a, String url, String expression, String marker) throws Exception {
        var target = a.call("Target.createTarget", BrowserAdmin.M.createObjectNode().put("url", url).put("hidden", true), null).path("targetId").asText();
        try {
            var session = a.call("Target.attachToTarget", BrowserAdmin.M.createObjectNode().put("targetId", target).put("flatten", true), null).path("sessionId").asText();
            var answer = "";
            for (var i = 0; i < 40 && !answer.contains(marker); i++) {
                Thread.sleep(150);
                answer = a.call("Runtime.evaluate", BrowserAdmin.M.createObjectNode().put("expression", expression).put("awaitPromise", true).put("returnByValue", true), session)
                    .path("result").path("value").asText("");
            }
            if (!answer.contains(marker)) throw new IOException("could not read " + url);
            return answer;
        } finally {
            a.call("Target.closeTarget", BrowserAdmin.M.createObjectNode().put("targetId", target), null);
        }
    }

    static void addFrames(Map<Integer, ObjectNode> rows, String text) {
        String title = null;
        for (var line : text.split("\\R")) {
            var c = CONTENTS.matcher(line);
            if (c.find()) { title = c.group(1); continue; }
            var f = FRAME.matcher(line);
            if (!f.find()) continue;
            var main = title;
            title = null;
            var row = rows.get(Integer.parseInt(f.group(1)));
            var url = f.group(2);
            if (row == null || url.startsWith("chrome://process-internals") || url.startsWith("chrome://extensions")) continue;
            if (url.startsWith(VIVALDI_UI)) addOnce(row, "extensions", "Vivaldi interface");
            if (url.startsWith("chrome-extension://")) continue;
            if (main != null) row.withArray("tabs").addObject().put("title", main).put("url", url);
            else addOnce(row, "frames", url);
        }
    }

    static void addOnce(ObjectNode row, String field, String value) {
        var list = row.withArray(field);
        for (var x : list) if (x.asText().equals(value)) return;
        list.add(value);
    }
}
