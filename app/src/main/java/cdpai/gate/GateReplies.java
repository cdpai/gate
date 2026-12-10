package cdpai.gate;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.node.ObjectNode;

import cdpai.gate.access.CdpScope;
import cdpai.gate.browser.BrowserSupervisor;
import cdpai.gate.browser.ProfileMap;
import leasegate.core.LeaseEngine;
import leasegate.core.Replies;

import static leasegate.core.Replies.M;

/// The `{"gate":{..}}` frames cdpgate sends a v2 client before any CDP flows, beyond leasegate's
/// generic ones. Every approval of an unscoped request says how a scoped one would have fared --
/// the nudge towards narrow requests lives in the protocol itself.
final class GateReplies {

    static String approved(String mode, Instant expiresAt, CdpScope scope, ProfileMap profiles) {
        var g = M.createObjectNode();
        if (scope.domains() != null) scope.domains().forEach(g.putArray("domains")::add);
        if (scope.profiles() != null) {
            var arr = g.putArray("profiles");
            for (var dir : scope.profiles())
                arr.addObject().put("dir", dir).put("name", profiles.nameOf(dir)).put("contextId", profiles.contextOf(dir).orElse(null));
        }
        return Replies.approved(mode, expiresAt, g, hint(mode, scope));
    }

    static String hint(String mode, CdpScope scope) {
        if (mode.equals("trusted")) return "every program started by the trusted process passes without a window until expiresAt, within this scope";
        if (scope.narrowness() == 2) return "scoped to profiles and domains: the longest approvals are available";
        var missing = !scope.profilesScoped() && !scope.domainsScoped() ? "profiles and domains"
            : !scope.profilesScoped() ? "profiles" : "domains";
        return "not narrowed by " + missing + ", so this approval is short; name the " + missing
            + " you need (see `cdpg profiles`) and " + (mode.equals("keyed") ? "use a key" : "the approval can run longer")
            + " -- a keyed app scoped both ways can be approved for up to 30 days";
    }

    static String profiles(String browser, boolean running, List<ProfileMap.Entry> entries, BrowserSupervisor.Census census) {
        var g = M.createObjectNode().put("ok", true).put("browser", browser).put("running", running);
        var arr = g.putArray("profiles");
        for (var e : entries) {
            var n = arr.addObject().put("dir", e.dir()).put("name", e.name()).put("loaded", e.contextId() != null)
                .put("contextId", e.contextId()).put("inferred", e.inferred());
            if (census != null && census.diskLoaded() != null) n.put("open", census.diskLoaded().contains(e.dir()));
        }
        if (census != null) {
            g.put("contexts", census.contexts()).put("unboundContexts", census.unboundContexts());
            var note = note(entries, census);
            if (note != null) g.put("note", note);
        }
        g.put("hint", "request profiles by name or dir; a profile that is not loaded is opened when the request is approved");
        return Replies.wrap(g);
    }

    /// Why a running browser shows no (or fewer) bound profiles than are open; null when nothing is amiss.
    static String note(List<ProfileMap.Entry> entries, BrowserSupervisor.Census c) {
        var bound = entries.stream().filter(e -> e.contextId() != null).count();
        var open = c.diskLoaded() == null ? List.<String>of()
            : entries.stream().filter(e -> e.contextId() == null && c.diskLoaded().contains(e.dir())).map(ProfileMap.Entry::name).toList();
        if (bound == 0 && c.contexts() == 0)
            return "the browser is running but cdpgate has seen no window of it (0 contexts): its link to the browser is stale or the browser is still starting."
                + " Choose Start in the cdpgate tray; if that does not help, quit the browser and start it again from the tray.";
        if (!open.isEmpty())
            return "open in the browser but not yet tied to a browser context by cdpgate: " + String.join(", ", open) + " (" + c.unboundContexts() + " unbound context(s))."
                + (bound == 0 ? " No profile is bound at all." : "")
                + " Each is tied when a request names it: cdpgate then opens one blank tab in that profile to learn which context it is, and closes it again."
                + " Nothing else is opened.";
        if (bound == 0)
            return "the browser has " + c.contexts() + " context(s) but none is bound to a profile and the disk shows no profile open;"
                + " a profile is opened, and bound, when a request that names it is approved.";
        return null;
    }

    /// Who has access right now, as the access window shows it. No key material: public keys stay
    /// in cdpgate, only their fingerprints are listed.
    static String grants(LeaseEngine<CdpScope> engine, ProfileMap profiles) {
        var g = M.createObjectNode().put("ok", true);
        var arr = g.putArray("grants");
        for (var x : engine.activeGrants()) {
            var n = arr.addObject().put("mode", x.anyClient() ? "trusted" : "attested").put("id", x.id()).put("client", x.clientImagePath()).put("anyClient", x.anyClient())
                .put("anchor", x.anchorImagePath()).put("anchorPid", x.anchorPid()).put("minutes", x.durationMinutes())
                .put("expiresAt", x.expiresAt().toString()).put("live", engine.liveConnections(x.id()));
            scopeInto(n, x.scope(), profiles);
        }
        var now = Instant.now();
        for (var k : engine.keyedApps()) {
            if (k.expired(now)) continue;
            var n = arr.addObject().put("mode", "keyed").put("id", k.id()).put("app", k.app()).put("key", k.fingerprint())
                .put("lastSeen", k.lastSeenImagePath()).put("flagged", k.flagged()).put("expiresAt", k.expiresAt().toString())
                .put("live", engine.liveConnections(k.id()));
            scopeInto(n, k.scope(), profiles);
        }
        return Replies.wrap(g);
    }

    static void scopeInto(ObjectNode n, CdpScope s, ProfileMap profiles) {
        if (s.domains() != null) s.domains().forEach(n.putArray("domains")::add);
        if (s.profiles() != null) s.profiles().forEach(d -> n.withArray("profiles").add(profiles.nameOf(d)));
    }

    private GateReplies() {}
}
