package smoker.cli;

import java.io.IOException;

/** The base of each write of the web UI to the files of a session (WP-12, R-59 to R-62). */
final class SessionWrite {

    /** A write that the server refuses (status 409). The text is for the user. */
    static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;

        Refused(String message) {
            super(message);
        }
    }

    private SessionWrite() {
    }

    /**
     * The run rule: a write needs a session without a run in progress. The caller holds the lock {@code changes}.
     *
     * @param area {@code approve}, {@code scenario}, {@code names} or {@code undo}
     * @throws Refused when a run of the session is in progress
     */
    static void noRun(SessionFile s, UiRuns runs, String area) throws Refused {
        if (runs.sessionRunning(SessionFile.runs(s.folder))) throw new Refused(area + ": a run of this session is in progress");
    }
}
