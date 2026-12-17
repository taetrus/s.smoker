package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;
import smoker.core.io.ScenarioCheck;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/**
 * Sets or takes away the root skip of a scenario (F-38, R-88). It changes only {@code skip} and {@code skipReason}
 * of the tree of the file. The caller holds the lock {@code changes}.
 */
final class SessionScenarioSkip {

    /** The text of the refusal for the reset scenario of the suite. */
    static final String RESET = "the reset scenario cannot be skipped";

    private SessionScenarioSkip() {
    }

    /**
     * @param skip true sets {@code skip}; false removes it and keeps {@code skipReason}
     * @param reason the new {@code skipReason}; null keeps the old one, an empty text removes it
     * @throws SessionData.NotFound (404) when the key is not in the suite
     * @throws SessionWrite.Refused (409) for a run or a recording in progress, or for the reset scenario
     */
    static void set(SessionFile s, String sessionId, String key, boolean skip, String reason, SessionUndo undo,
                    UiRuns runs) throws IOException {
        SessionWrite.noRun(s, runs, "skip");
        SessionWrite.noRecording(s, runs, "skip");
        Path file = ScenarioViews.keyedFiles(s).get(key);
        if (file == null) throw new SessionData.NotFound("skip: no scenario " + key);
        if (skip && file.toAbsolutePath().normalize().equals(s.resetScenarioFile())) {
            throw new SessionWrite.Refused("skip: " + RESET);
        }
        JsonObject old = treeOf(file);
        JsonObject next = old.deepCopy();
        if (skip) next.addProperty("skip", true);
        else next.remove("skip");
        if (reason != null) {
            if (reason.isEmpty()) next.remove("skipReason");
            else next.addProperty("skipReason", reason);
        }
        if (next.equals(old)) return;
        List<ScenarioCheck.Problem> problems = ScenarioCheck.check(old, next);
        if (!problems.isEmpty()) throw new SessionScenarioEdit.Invalid("skip", problems);
        SessionUndo.Pending pending = undo.begin(sessionId, SessionUndo.scenarioSlot(key), "skip",
                skip ? "skipped the scenario" : "took the skip away", Collections.singletonList(file));
        try {
            Json.writeAtomic(file, next);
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

    private static JsonObject treeOf(Path file) throws IOException {
        try {
            JsonElement tree = Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (tree != null && tree.isJsonObject()) return tree.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new SessionWrite.Refused("skip: " + file.getFileName() + ": " + e.getMessage());
        }
        throw new SessionWrite.Refused("skip: " + file.getFileName() + ": not a JSON object.");
    }
}
