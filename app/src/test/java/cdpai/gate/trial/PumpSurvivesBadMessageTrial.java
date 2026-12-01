package cdpai.gate.trial;

import java.util.ArrayDeque;

import cdpai.gate.hub.CdpHub;
import cdpai.gate.hub.TargetInventory;
import leasegate.transport.FrameIo;

import static cdpai.gate.trial.Checks.check;

/// The browser link must end only when the pipe ends: a callback that throws while one message is
/// handled (here the new-profile callback) drops that message, never the link.
/// java -cp <classes> cdpai.gate.trial.PumpSurvivesBadMessageTrial
public class PumpSurvivesBadMessageTrial {

    public static void main(String[] args) {
        var frames = new ArrayDeque<String>();
        frames.add("{\"method\":\"Target.targetCreated\",\"params\":{\"targetInfo\":{\"targetId\":\"t1\",\"type\":\"page\",\"url\":\"about:blank\",\"browserContextId\":\"ctx1\"}}}");
        frames.add("{\"id\":1,\"result\":{}}");
        var pulled = new int[1];
        var io = new FrameIo() {
            public void writeFrame(String json) {}
            public String readFrame() { pulled[0]++; return frames.poll(); }
            public void cancelPendingIo() {}
            public void close() {}
        };
        var inventory = new TargetInventory();
        inventory.onContextAppeared(c -> { throw new IllegalStateException("callback bug"); });
        new CdpHub(io, inventory, d -> null, null).pumpBrowserMessages();
        check("both frames and the end of the stream were read (3 reads)", pulled[0] == 3);
        System.exit(Checks.summary());
    }
}
