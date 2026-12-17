package smoker.cli;

import smoker.core.io.Json;
import smoker.core.model.JobResult;
import smoker.core.model.RunResult;
import smoker.core.model.Scenario;
import smoker.cli.SessionData.NotFound;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.Consumer;

/**
 * The reading of the run folders and of their result files for the web UI (WP-10, R-53): {@code job-result.json},
 * {@code job-progress.json}, {@code suite-result.json}, {@code run-result.json} and the screenshots. A file that is
 * missing or damaged gives null.
 */
final class RunFiles {

    private RunFiles() {
    }

    /**
     * The files that one request reads (R-68). A file is read one time; the next call for the same path gives the first
     * value, also null and an error. {@link #mostReadsOfOneFile} is for the tests.
     */
    static final class Reads {
        private final Map<Path, JobResult> jobs = new HashMap<Path, JobResult>();
        private final Map<Path, RunResult> results = new HashMap<Path, RunResult>();
        private final Map<Path, Object> scenarios = new HashMap<Path, Object>();
        private final Map<Path, Integer> counts = new HashMap<Path, Integer>();

        JobResult job(Path runFolder) {
            Path k = key(runFolder);
            if (!jobs.containsKey(k)) {
                count(k);
                jobs.put(k, readJob(runFolder));
            }
            return jobs.get(k);
        }

        RunResult runResult(Path runFolder, String dir) {
            Path k = key(runFolder.resolve(dir));
            if (!results.containsKey(k)) {
                count(k);
                results.put(k, readRunResult(runFolder, dir));
            }
            return results.get(k);
        }

        /** The scenario, or null when the file is missing, damaged or has the wrong form. */
        Scenario scenario(Path file) {
            try {
                return scenarioOrThrow(file);
            } catch (IOException e) {
                return null;
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** The scenario with the error of the reader (the same error at each call). */
        Scenario scenarioOrThrow(Path file) throws IOException {
            Path k = key(file);
            if (!scenarios.containsKey(k)) {
                count(k);
                Object v;
                try {
                    v = ScenarioViews.readScenarioStrict(file);
                } catch (IOException e) {
                    v = e;
                } catch (RuntimeException e) {
                    v = e;
                }
                scenarios.put(k, v);
            }
            Object v = scenarios.get(k);
            if (v instanceof IOException) throw (IOException) v;
            if (v instanceof RuntimeException) throw (RuntimeException) v;
            return (Scenario) v;
        }

        /** The highest number of reads of one file through this object. */
        int mostReadsOfOneFile() {
            int most = 0;
            for (int n : counts.values()) most = Math.max(most, n);
            return most;
        }

        private void count(Path k) {
            Integer n = counts.get(k);
            counts.put(k, n == null ? 1 : n + 1);
        }

        private static Path key(Path p) {
            return p.toAbsolutePath().normalize();
        }
    }

    /**
     * The file of a screenshot: a {@code .png} file directly in {@code runs/<runId>/<dir>/}.
     *
     * @throws NotFound for each other name, for a path that leaves {@code runs/}, and for a missing file
     */
    static Path screenshot(SessionFile s, String runId, String dir, String file) {
        Path folder = runFolder(s, runId);
        if (!singleName(dir) || !singleName(file) || !file.toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw new NotFound("no such file");
        }
        try {
            Path p = folder.resolve(dir).resolve(file);
            if (!Files.isRegularFile(p)) throw new NotFound("no such file");
            if (!p.toRealPath().startsWith(s.runs().toRealPath())) throw new NotFound("no such file");
            return p;
        } catch (IOException e) {
            throw new NotFound("no such file");
        } catch (InvalidPathException e) {
            throw new NotFound("no such file");
        }
    }

    static boolean isFailure(RunResult.Status st) {
        return st == RunResult.Status.FAIL || st == RunResult.Status.HANG || st == RunResult.Status.ERROR;
    }

    /** A name without a separator: not empty, not {@code .} or {@code ..}, no {@code /}, {@code \}, {@code :} or NUL. */
    static boolean singleName(String n) {
        if (n == null || n.isEmpty() || n.equals(".") || n.equals("..")) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == 0) return false;
        }
        return true;
    }

    static Path runFolder(SessionFile s, String runId) {
        if (!singleName(runId)) throw new NotFound("no run " + runId);
        for (Path p : SessionRuns.list(s.runs())) {
            if (p.getFileName().toString().equals(runId)) return p;
        }
        throw new NotFound("no run " + runId);
    }

    /** The job result, or null when the file is missing, damaged or has the wrong form. */
    static JobResult readJob(Path runFolder) {
        return readJobFile(runFolder, JobResult.FILE);
    }

    /** A file in the shape of the job result ({@code job-result.json}, {@code job-progress.json}), or null. */
    static JobResult readJobFile(Path runFolder, String name) {
        try {
            Path f = runFolder.resolve(name);
            if (!Files.isRegularFile(f)) return null;
            seen(f);
            JobResult j = Json.read(f, JobResult.class);
            return j == null || j.scenarios == null ? null : j;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static SuiteResult readSuite(Path runFolder) {
        try {
            Path f = runFolder.resolve("suite-result.json");
            return Files.isRegularFile(f) ? Json.read(f, SuiteResult.class) : null;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The run result of a scenario folder, or null when the file is missing or damaged. {@code dir} is a single name. */
    static RunResult readRunResult(Path runFolder, String dir) {
        try {
            Path d = runFolder.resolve(dir);
            if (!Files.isDirectory(d, LinkOption.NOFOLLOW_LINKS)) return null;
            Path f = d.resolve("run-result.json");
            if (!Files.isRegularFile(f)) return null;
            seen(f);
            RunResult r = Json.read(f, RunResult.class);
            return r == null || r.steps == null ? null : r;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static boolean usable(JobResult.Scenario js) {
        return js != null && js.key != null;
    }

    /** A result that counts for the last status and for an approve: a key, and no stop request (WP-12). */
    static boolean usableResult(JobResult.Scenario js) {
        return usable(js) && !stopped(js);
    }

    static boolean stopped(JobResult.Scenario js) {
        return Boolean.TRUE.equals(js.stopped);
    }

    static RunResult.Status statusOf(JobResult.Scenario js) {
        return js.status == null ? RunResult.Status.ERROR : js.status;
    }

    static List<String> warnings(JobResult.Scenario js) {
        List<String> out = new ArrayList<String>();
        if (js.warnings != null) {
            for (String w : js.warnings) {
                if (w != null) out.add(w);
            }
        }
        return out;
    }

    static List<JobResult.Step> jobSteps(JobResult.Scenario js) {
        List<JobResult.Step> out = new ArrayList<JobResult.Step>();
        if (js.steps != null) {
            for (JobResult.Step st : js.steps) {
                if (st != null) out.add(st);
            }
        }
        return out;
    }

    static List<RunResult.StepResult> steps(RunResult rr) {
        List<RunResult.StepResult> out = new ArrayList<RunResult.StepResult>();
        for (RunResult.StepResult st : rr.steps) {
            if (st != null) out.add(st);
        }
        return out;
    }

    static RunResult.StepResult firstFailedStep(RunResult rr) {
        if (rr == null) return null;
        for (RunResult.StepResult st : steps(rr)) {
            if (isFailure(stepStatus(st))) return st;
        }
        return null;
    }

    /** The status of a step. A null status counts as ERROR. */
    static RunResult.Status stepStatus(RunResult.StepResult sr) {
        return sr.status == null ? RunResult.Status.ERROR : sr.status;
    }

    static List<String> differences(RunResult.StepResult sr) {
        List<String> out = new ArrayList<String>();
        if (sr.differences != null) {
            for (String d : sr.differences) {
                if (d != null) out.add(d);
            }
        }
        return out;
    }

    static List<RunResult.LogHit> logHits(RunResult.StepResult sr) {
        List<RunResult.LogHit> out = new ArrayList<RunResult.LogHit>();
        if (sr.logHits != null) {
            for (RunResult.LogHit h : sr.logHits) {
                if (h != null) out.add(h);
            }
        }
        return out;
    }

    /** The time of a run id {@code yyyyMMdd-HHmmss} (UTC); a suffix is ignored. 0 when the id has another form. */
    static long startedFromId(String id) {
        if (id.length() < 15) return 0;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        f.setLenient(false);
        Date d = f.parse(id.substring(0, 15), new ParsePosition(0));
        return d == null ? 0 : d.getTime();
    }

    /** Test hook: gets the path of each read of a job file, a run result or a scenario file. Null in production. */
    static volatile Consumer<Path> readHook;

    static void seen(Path file) {
        Consumer<Path> h = readHook;
        if (h != null) h.accept(file);
    }
}
