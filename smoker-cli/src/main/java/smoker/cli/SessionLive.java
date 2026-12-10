package smoker.cli;

import smoker.core.io.Json;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.core.model.Step;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The live state of a run, read from the files of its run folder (WP-11, R-55). Another process writes these files.
 * So no read gives an exception for a file that is missing or half written.
 */
final class SessionLive {

    private static final int CLI_OUTPUT_BYTES = 8192;
    private static final int CLI_OUTPUT_LINES = 40;

    private SessionLive() {
    }

    /** The shape {@code RunLive} of the API. */
    static final class Live {
        String id;
        boolean running;
        boolean stopRequested;
        long startedAt;
        List<Scenario> scenarios = new ArrayList<Scenario>();

        static final class CurrentStep {
            String id;
            String name;
        }

        static final class Scenario {
            String key;
            String name;
            /** {@code waiting}, {@code running} or {@code done}. */
            String state;
            /** Only for {@code done}. */
            RunResult.Status status;
            int steps;
            int doneSteps;
            CurrentStep currentStep;
            String firstFailedStep;
            int attempt = 1;
        }
    }

    /**
     * The state of the run. The scenarios come from the suite as it is now; a suite that is damaged gives fewer scenarios,
     * not an exception. A scenario of the progress file that the suite does not have comes last, so no verdict is lost.
     * A run with {@code only} (F-38) shows only the named scenarios.
     *
     * @throws SessionData.NotFound without the run folder
     */
    static Live state(SessionFile s, String runId, SessionRuns.Running running) {
        Path folder = SessionData.runFolder(s, runId);
        Live l = new Live();
        l.id = runId;
        // First the lock, then the files: a run that ends gives its verdict before it releases the lock.
        l.running = running.is(folder);
        JobResult source = source(folder);
        l.stopRequested = Files.isRegularFile(folder.resolve(SessionRuns.STOP));
        l.startedAt = SessionData.startedFromId(runId);
        Set<String> keys = new HashSet<String>();
        List<String> only = source == null || source.only == null || source.only.isEmpty() ? null : source.only;
        for (Map.Entry<String, Path> e : SessionData.keyedFiles(s).entrySet()) {
            if (only != null && !only.contains(e.getKey())) continue; // F-38: a run of some scenarios shows only them
            keys.add(e.getKey());
            Scenario sc = SessionData.readScenario(e.getValue());
            l.scenarios.add(scenario(folder, e.getKey(), sc, entry(source, e.getKey())));
        }
        if (source != null) {
            for (JobResult.Scenario js : source.scenarios) {
                if (js == null || js.key == null || !keys.add(js.key)) continue;
                Live.Scenario o = scenario(folder, js.key, null, js);
                if (js.name != null && !js.name.trim().isEmpty()) o.name = js.name;
                o.steps = SessionData.jobSteps(js).size();
                o.doneSteps = Math.min(o.doneSteps, o.steps);
                l.scenarios.add(o);
            }
        }
        return l;
    }

    /**
     * The verdicts so far: {@code job-progress.json}, else {@code job-result.json}. The CLI writes the result, then deletes the
     * progress file. So the progress file is read first: when it is gone, the result file is there.
     */
    static JobResult source(Path runFolder) {
        JobResult j = SessionData.readJobFile(runFolder, SessionRuns.PROGRESS);
        return j != null ? j : SessionData.readJobFile(runFolder, JobResult.FILE);
    }

    private static JobResult.Scenario entry(JobResult source, String key) {
        if (source == null) return null;
        for (JobResult.Scenario js : source.scenarios) {
            if (js != null && key.equals(js.key)) return js;
        }
        return null;
    }

    private static Live.Scenario scenario(Path folder, String key, Scenario sc, JobResult.Scenario entry) {
        Live.Scenario o = new Live.Scenario();
        o.key = key;
        o.name = key;
        if (sc != null && sc.name != null && !sc.name.trim().isEmpty()) o.name = sc.name;
        o.steps = sc == null ? 0 : SessionData.steps(sc).size();
        boolean plain = SessionData.singleName(key);
        boolean sharedFolder = plain && Files.isDirectory(folder.resolve(key + ".shared"));
        if (entry != null) {
            o.state = "done";
            o.status = entry.status == null ? RunResult.Status.ERROR : entry.status;
            String dir = entry.dir;
            RunResult rr = SessionData.singleName(dir) ? SessionData.readRunResult(folder, dir) : null;
            o.doneSteps = rr != null ? ran(rr) : ranIn(entry);
            if (sc != null) o.doneSteps = Math.min(o.doneSteps, o.steps);
            o.firstFailedStep = firstFailed(rr);
            // A first attempt without a retry stays in <name>.shared: it is attempt 1.
            o.attempt = sharedFolder && !(key + ".shared").equals(dir) ? 2 : 1;
            return o;
        }
        o.attempt = sharedFolder ? 2 : 1;
        Path file = plain ? folder.resolve(key).resolve("run-result.json") : null;
        if (file == null || !Files.isRegularFile(file)) {
            o.state = "waiting";
            return o;
        }
        RunResult rr = null;
        try {
            rr = Json.read(file, RunResult.class);
        } catch (IOException e) {
            rr = null;
        } catch (RuntimeException e) {
            rr = null;
        }
        if (rr == null || rr.steps == null) {
            // The agent writes the file atomically: the next read gives it.
            o.state = "running";
            return o;
        }
        if (rr.finishedAt != 0) {
            o.state = "done";
            o.status = rr.status == null ? RunResult.Status.ERROR : rr.status;
            o.doneSteps = Math.min(ran(rr), o.steps);
            o.firstFailedStep = firstFailed(rr);
            return o;
        }
        o.state = "running";
        o.doneSteps = Math.min(ran(rr), o.steps);
        if (rr.currentStep != null) {
            o.currentStep = new Live.CurrentStep();
            o.currentStep.id = rr.currentStep;
            o.currentStep.name = stepName(sc, rr.currentStep);
        }
        return o;
    }

    private static boolean isScenarioStep(String id) {
        return id != null && !id.equals("startup") && !id.equals("reset");
    }

    /** The step results of the scenario, without {@code startup} and {@code reset}. */
    private static int ran(RunResult rr) {
        int n = 0;
        for (RunResult.StepResult st : rr.steps) {
            if (st != null && isScenarioStep(st.stepId)) n++;
        }
        return n;
    }

    /** The same for the steps of an entry of the progress file or the job result. */
    private static int ranIn(JobResult.Scenario js) {
        int n = 0;
        for (JobResult.Step st : SessionData.jobSteps(js)) {
            if (isScenarioStep(st.id)) n++;
        }
        return n;
    }

    private static String firstFailed(RunResult rr) {
        RunResult.StepResult st = SessionData.firstFailedStep(rr);
        return st == null ? null : st.stepId;
    }

    private static String stepName(Scenario sc, String id) {
        if ("startup".equals(id)) return "application start";
        if ("reset".equals(id)) return "reset";
        if (sc != null) {
            for (Step st : SessionData.steps(sc)) {
                if (!id.equals(st.id)) continue;
                if (st.name != null && !st.name.trim().isEmpty()) return st.name;
                if (st.action != null) return ActionText.of(st.action);
            }
        }
        return id;
    }

    /**
     * The last lines of {@code cli-output.log} of a run folder: at most 40 lines of the last 8 KB, or null when the file is
     * missing or empty. A cut inside a line starts at the next line. The bytes decode in the charset of this JVM, which
     * replaces what it cannot read, so a wrong charset gives no exception. The child writes its redirected output in the native
     * charset ({@code native.encoding}); the default charset of this JVM is UTF-8 on JDK 18 and later.
     */
    static String cliTail(Path runFolder) {
        return cliTail(runFolder, logCharset(System.getProperty("native.encoding")));
    }

    /** The charset {@code nativeEncoding} when it names a supported charset, else the default charset. */
    static Charset logCharset(String nativeEncoding) {
        if (nativeEncoding != null && !nativeEncoding.trim().isEmpty()) {
            try {
                return Charset.forName(nativeEncoding.trim());
            } catch (IllegalArgumentException e) {
                // an unknown or illegal name: the default charset
            }
        }
        return Charset.defaultCharset();
    }

    static String cliTail(Path runFolder, Charset charset) {
        Path file = runFolder.resolve(SessionRuns.CLI_OUTPUT);
        byte[] bytes;
        boolean cut;
        // A link or a special file (a FIFO would block) is not read.
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
        try (SeekableByteChannel ch = Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            long size = ch.size();
            int n = (int) Math.min(size, CLI_OUTPUT_BYTES);
            ch.position(size - n);
            ByteBuffer b = ByteBuffer.allocate(n);
            while (b.hasRemaining() && ch.read(b) >= 0) {
                // read until full or end
            }
            bytes = java.util.Arrays.copyOf(b.array(), b.position());
            cut = size > n;
        } catch (IOException e) {
            return null;
        }
        int from = 0;
        boolean lineBreak = false;
        if (cut) {
            for (int i = 0; i < bytes.length; i++) {
                if (bytes[i] == '\n') {
                    from = i + 1;
                    lineBreak = true;
                    break;
                }
            }
        }
        String text = new String(bytes, from, bytes.length - from, charset);
        if (cut && !lineBreak) {
            // The window starts inside a character: the decoder gives U+FFFD for its rest. Skip it.
            int skip = 0;
            while (skip < text.length() && text.charAt(skip) == '\ufffd') skip++;
            text = text.substring(skip);
        }
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) end--;
        text = text.substring(0, end);
        if (text.isEmpty()) return null;
        String[] lines = text.split("\r?\n", -1);
        int start = Math.max(0, lines.length - CLI_OUTPUT_LINES);
        StringBuilder out = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            if (out.length() > 0) out.append('\n');
            out.append(lines[i]);
        }
        return out.toString();
    }
}
