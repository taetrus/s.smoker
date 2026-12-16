package smoker.cli;

import java.io.IOException;

/** The base of each write of the web UI to the files of a session (WP-12, R-59 to R-62). */
final class SessionWrite {

    /** A write that the server refuses (status 409). The text is for the user. */
    static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;
        /** The field of the request that the refusal names, or null. */
        final String field;

        Refused(String message) {
            this(message, null);
        }

        Refused(String message, String field) {
            super(message);
            this.field = field;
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
        noRun(s.folder, runs, area);
    }

    /** As {@link #noRun(SessionFile, UiRuns, String)}, for a session folder whose {@code session.json} is not read yet. */
    static void noRun(java.nio.file.Path folder, UiRuns runs, String area) throws Refused {
        if (runs.sessionRunning(SessionFile.runs(folder))) throw new Refused(area + ": a run of this session is in progress");
    }

    /**
     * The record rule (WP-13, spec section 8.7): a write needs a session without a recording in progress. The caller
     * holds the lock {@code changes} and calls it directly after {@link #noRun}.
     *
     * @param area {@code approve}, {@code scenario}, {@code names} or {@code undo}
     * @throws Refused when a recording of the session is in progress
     */
    static void noRecording(SessionFile s, UiRuns runs, String area) throws Refused {
        noRecording(s.folder, runs, area);
    }

    /** As {@link #noRecording(SessionFile, UiRuns, String)}, for a session folder. */
    static void noRecording(java.nio.file.Path folder, UiRuns runs, String area) throws Refused {
        if (runs.sessionRecording(folder)) throw new Refused(recordingText(area));
    }

    /** The text of the record rule, for a refusal and for the states of the pages. */
    static String recordingText(String area) {
        return area + ": a recording of this session is in progress";
    }
}
