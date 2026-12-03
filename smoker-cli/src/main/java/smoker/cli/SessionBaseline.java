package smoker.cli;

import java.io.IOException;
import java.util.Collections;

/** The write of the lint baseline for the web UI (WP-12, R-61). The caller holds the lock {@code changes}. */
final class SessionBaseline {

    private SessionBaseline() {
    }

    /**
     * Writes the baseline of the lint entries of the session to the file of {@code session.json}, as
     * {@code lint --session --write-baseline} does. The undo store keeps the old file.
     *
     * @throws SessionWrite.Refused (409) for a run or a recording in progress and for a session without lint data
     * @throws IOException for a lint file that cannot be read; nothing is written then
     */
    static void write(SessionFile s, String sessionId, SessionUndo undo, UiRuns runs) throws IOException {
        SessionWrite.noRun(s, runs, "names");
        SessionWrite.noRecording(s, runs, "names");
        Lint.Loaded loaded = Lint.loadSessionStrict(s);
        if (loaded.files == 0) throw new SessionWrite.Refused("names: no lint data. Record a scenario or run the session.");
        SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.BASELINE, "baseline", "wrote the baseline",
                Collections.singletonList(s.lintBaseline));
        try {
            LintBaseline.write(s.lintBaseline, loaded.entries);
            pending.commit();
        } catch (IOException | RuntimeException e) {
            try {
                pending.rollback();
            } catch (RuntimeException second) {
                e.addSuppressed(second);
            }
            throw e;
        }
    }
}
