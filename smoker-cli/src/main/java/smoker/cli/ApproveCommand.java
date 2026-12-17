package smoker.cli;

import smoker.core.model.Snapshot;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static smoker.cli.CommandOptions.req;
import static smoker.cli.CommandOptions.unknownOption;

/** {@code approve}: writes the golden file of a scenario from a run ({@link Approve}). */
final class ApproveCommand {

    private ApproveCommand() {
    }

    private static final java.util.Collection<String> APPROVE_OPTIONS = Arrays.asList("run", "scenario", "steps");

    static int run(Map<String, String> o) throws Exception {
        String error = unknownOption(o, "approve", APPROVE_OPTIONS);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        Path runDir = Paths.get(req(o, "run"));
        Path scFile = Paths.get(req(o, "scenario"));
        List<String> only = o.containsKey("steps") ? Arrays.asList(o.get("steps").split(",")) : null;
        Approve.Result res;
        try {
            res = Approve.run(runDir, scFile, only, false);
        } catch (Approve.Refused e) {
            for (String w : e.warnings) System.err.println("approve: warning: " + w);
            System.err.println(e.getMessage());
            return 2;
        }
        for (String w : res.warnings) System.err.println("approve: warning: " + w);
        for (String id : res.notInRun) System.err.println("approve: step " + id + " is not in the run");
        System.out.println("approved " + res.approved.size() + " step(s) into " + res.golden);
        System.out.println("changed " + res.changed.size() + " step(s)");
        for (Map.Entry<String, Integer> e : res.changed.entrySet()) {
            System.out.println("  " + e.getKey() + ": " + e.getValue() + " component(s) changed");
        }
        return 0;
    }

    /** Number of paths that were added, removed or changed. Without an old snapshot, all nodes count. */
    static int changedComponents(Snapshot before, Snapshot after) {
        return Approve.changedComponents(before, after);
    }
}
