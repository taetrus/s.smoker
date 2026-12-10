package smoker.core.report;

import smoker.core.model.RunResult;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * JUnit XML for GitLab's test-report widget (R-40). One testsuite per scenario, one testcase per step, and one for the error of the
 * scenario when no step shows it (F-30).
 */
public final class JUnitXmlWriter {

    private JUnitXmlWriter() {}

    public static void write(Path file, List<RunResult> runs) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Writer w = new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8);
        try {
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<testsuites>\n");
            for (RunResult r : runs) {
                int failures = 0, errors = 0;
                int skipped = r.status == RunResult.Status.SKIPPED ? 1 : 0;
                for (RunResult.StepResult s : r.steps) {
                    if (s.status == RunResult.Status.SKIPPED || s.status == RunResult.Status.NO_GOLDEN) skipped++;
                    if (s.status == RunResult.Status.FAIL || s.status == RunResult.Status.HANG) failures++;
                    else if (s.status == RunResult.Status.ERROR) errors++;
                }
                boolean own = scenarioTestCase(r);
                boolean ownSkipped = r.status == RunResult.Status.SKIPPED;
                boolean ownError = !ownSkipped && r.status != RunResult.Status.HANG && r.status != RunResult.Status.FAIL;
                if (own && ownSkipped) { /* a skip is no failure */ }
                else if (own && ownError) errors++;
                else if (own) failures++;
                w.write(String.format(Locale.ROOT, "  <testsuite name=\"%s\" tests=\"%d\" failures=\"%d\" errors=\"%d\" skipped=\"%d\" time=\"%.3f\">\n",
                        esc(r.scenarioName), r.steps.size() + (own ? 1 : 0), failures, errors, skipped,
                        (r.finishedAt - r.startedAt) / 1000.0));
                for (RunResult.StepResult s : r.steps) {
                    w.write(String.format(Locale.ROOT, "    <testcase name=\"%s\" classname=\"%s\" time=\"%.3f\">\n",
                            esc(s.stepId + " " + s.stepName), esc(r.scenarioName), s.durationMs / 1000.0));
                    StringBuilder body = new StringBuilder();
                    for (String d : s.differences) body.append(d).append('\n');
                    for (RunResult.LogHit h : s.logHits) body.append("[log:").append(h.source).append("] ").append(h.text != null ? h.text : h.line).append('\n');
                    if (s.error != null) body.append(s.error).append('\n');
                    if (s.threadDump != null) body.append("\n--- thread dump ---\n").append(s.threadDump);
                    switch (s.status) {
                        case FAIL:
                        case HANG:
                            w.write("      <failure message=\"" + esc(s.status + ": " + firstLine(body)) + "\">" + esc(body.toString()) + "</failure>\n");
                            break;
                        case ERROR:
                            w.write("      <error message=\"" + esc(firstLine(body)) + "\">" + esc(body.toString()) + "</error>\n");
                            break;
                        case SKIPPED:
                            w.write("      <skipped" + (s.skipReason != null ? " message=\"" + esc(s.skipReason) + "\"" : "") + "/>\n");
                            break;
                        case NO_GOLDEN:
                            w.write("      <skipped message=\"no golden snapshot yet — run approve\"/>\n");
                            break;
                        default:
                            break;
                    }
                    w.write("    </testcase>\n");
                }
                if (own) {
                    String text = r.error != null ? r.error : String.valueOf(r.status);
                    w.write("    <testcase name=\"" + (r.steps.isEmpty() && !ownSkipped ? "startup" : "scenario") + "\" classname=\"" + esc(r.scenarioName) + "\">\n");
                    if (ownSkipped) w.write("      <skipped" + (r.skipReason != null ? " message=\"" + esc(r.skipReason) + "\"" : "") + "/>\n");
                    else if (ownError) w.write("      <error message=\"" + esc(firstLine(text)) + "\">" + esc(text) + "</error>\n");
                    else w.write("      <failure message=\"" + esc(r.status + ": " + firstLine(text)) + "\">" + esc(text) + "</failure>\n");
                    w.write("    </testcase>\n");
                }
                if (r.note != null) w.write("    <system-out>" + esc(r.note) + "</system-out>\n");
                w.write("  </testsuite>\n");
            }
            w.write("</testsuites>\n");
        } finally {
            w.close();
        }
    }

    /**
     * True when the steps do not show why the scenario did not pass: no step, an error of the scenario that no bad step has
     * (the CLI can add the exit code to the error of the step), or a bad status without a bad step.
     */
    private static boolean scenarioTestCase(RunResult r) {
        if (r.status == RunResult.Status.SKIPPED || r.steps.isEmpty()) return true;
        boolean badStep = false;
        for (RunResult.StepResult s : r.steps) {
            if (!bad(s.status)) continue;
            badStep = true;
            if (r.error != null && s.error != null && !s.error.isEmpty() && r.error.startsWith(s.error)) return false;
        }
        return r.error != null || bad(r.status) && !badStep;
    }

    private static boolean bad(RunResult.Status s) {
        return s == RunResult.Status.FAIL || s == RunResult.Status.HANG || s == RunResult.Status.ERROR;
    }

    private static String firstLine(CharSequence text) {
        String s = text.toString().trim();
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                default:
                    if (c < 0x20 && c != '\n' && c != '\t' && c != '\r') sb.append(' ');
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}
