package smoker.core.report;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import smoker.core.model.RunResult;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class JUnitXmlWriterTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void timeAttributesUseAPointInEachLocale() throws Exception {
        RunResult r = new RunResult();
        r.scenarioName = "greet <1>";
        r.startedAt = 1000;
        r.finishedAt = 2500;
        RunResult.StepResult s = new RunResult.StepResult();
        s.stepId = "s001";
        s.stepName = "enter \"name\"";
        s.status = RunResult.Status.FAIL;
        s.durationMs = 1234;
        s.differences.add("CHANGED [Demo]/#demo.result .text: expected=\"a\" actual=\"b\"");
        r.steps.add(s);

        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(r));

        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        Element suite = (Element) doc.getElementsByTagName("testsuite").item(0);
        assertEquals("greet <1>", suite.getAttribute("name"));
        assertEquals("1.500", suite.getAttribute("time"));
        Element tc = (Element) doc.getElementsByTagName("testcase").item(0);
        assertEquals("1.234", tc.getAttribute("time"));
        NodeList failures = tc.getElementsByTagName("failure");
        assertEquals(1, failures.getLength());
    }

    @Test
    public void failureBodyHasTheFullTextOfAHit() throws Exception {
        RunResult r = new RunResult();
        r.scenarioName = "x";
        RunResult.StepResult s = new RunResult.StepResult();
        s.stepId = "s001";
        s.stepName = "n";
        s.status = RunResult.Status.FAIL;
        RunResult.LogHit h = new RunResult.LogHit();
        h.source = "stdout";
        h.line = "ERROR first";
        h.text = "ERROR first\nCaused by: second";
        s.logHits.add(h);
        RunResult.LogHit old = new RunResult.LogHit();
        old.source = "stderr";
        old.line = "ERROR only line";
        s.logHits.add(old);
        r.steps.add(s);
        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(r));
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        String body = doc.getElementsByTagName("failure").item(0).getTextContent();
        org.junit.Assert.assertTrue(body, body.contains("[log:stdout] ERROR first\nCaused by: second\n"));
        org.junit.Assert.assertTrue(body, body.contains("[log:stderr] ERROR only line\n"));
    }

    @Test
    public void noteGoesToSystemOut() throws Exception {
        RunResult r = new RunResult();
        r.scenarioName = "greet";
        r.note = "failed in a shared JVM <&> x";
        RunResult.StepResult s = new RunResult.StepResult();
        s.stepId = "s001";
        s.stepName = "one";
        r.steps.add(s);
        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(r));
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        NodeList out = doc.getElementsByTagName("system-out");
        assertEquals(1, out.getLength());
        assertEquals("failed in a shared JVM <&> x", out.item(0).getTextContent());
    }

    // ---- F-30: the error of a scenario that has steps

    @Test
    public void theErrorOfAScenarioWithPassedStepsIsAnErrorOfTheTestCaseScenario() throws Exception {
        Element suite = suiteOf(run(RunResult.Status.ERROR, "the application stopped during step s002; exit code 3 <x>",
                step("startup", RunResult.Status.PASS, null), step("s001", RunResult.Status.PASS, null)));
        assertCounts(suite, 3, 0, 1);
        Element tc = last(suite);
        assertEquals("scenario", tc.getAttribute("name"));
        assertEquals("greet", tc.getAttribute("classname"));
        Element error = (Element) tc.getElementsByTagName("error").item(0);
        assertEquals("the application stopped during step s002; exit code 3 <x>", error.getAttribute("message"));
        assertEquals("the application stopped during step s002; exit code 3 <x>", error.getTextContent());
    }

    @Test
    public void aHangOfAScenarioWithPassedStepsIsAFailure() throws Exception {
        Element suite = suiteOf(run(RunResult.Status.HANG, "the application stopped during step s002; killed after 9 ms",
                step("s001", RunResult.Status.PASS, null)));
        assertCounts(suite, 2, 1, 0);
        Element failure = (Element) last(suite).getElementsByTagName("failure").item(0);
        assertEquals("HANG: the application stopped during step s002; killed after 9 ms", failure.getAttribute("message"));
    }

    @Test
    public void anErrorThatAStepShowsGivesNoSecondTestCase() throws Exception {
        String e = "the application exited during step s001";
        assertCounts(suiteOf(run(RunResult.Status.ERROR, e, step("s001", RunResult.Status.ERROR, e))), 1, 0, 1);
        assertCounts(suiteOf(run(RunResult.Status.ERROR, e + "; exit code 4", step("s001", RunResult.Status.ERROR, e))), 1, 0, 1);
    }

    @Test
    public void anotherErrorBesideAFailedStepIsShown() throws Exception {
        Element suite = suiteOf(run(RunResult.Status.ERROR, "run stopped by the user",
                step("s001", RunResult.Status.FAIL, "a difference"), step("s002", RunResult.Status.PASS, null)));
        assertCounts(suite, 3, 1, 1);
        assertEquals("scenario", last(suite).getAttribute("name"));
    }

    @Test
    public void aBadStatusWithoutAnErrorAndWithoutABadStepIsShown() throws Exception {
        Element suite = suiteOf(run(RunResult.Status.ERROR, null, step("s001", RunResult.Status.PASS, null)));
        assertCounts(suite, 2, 0, 1);
        assertEquals("ERROR", ((Element) last(suite).getElementsByTagName("error").item(0)).getAttribute("message"));
    }

    @Test
    public void aScenarioWhoseStepsGiveItsStatusHasNoExtraTestCase() throws Exception {
        assertCounts(suiteOf(run(RunResult.Status.PASS, null, step("s001", RunResult.Status.PASS, null))), 1, 0, 0);
        assertCounts(suiteOf(run(RunResult.Status.FAIL, null, step("s001", RunResult.Status.FAIL, null))), 1, 1, 0);
        assertCounts(suiteOf(run(RunResult.Status.HANG, null, step("s001", RunResult.Status.HANG, "x"))), 1, 1, 0);
        assertCounts(suiteOf(run(RunResult.Status.NO_GOLDEN, null, step("s001", RunResult.Status.NO_GOLDEN, null))), 1, 0, 0);
    }

    @Test
    public void aScenarioWithoutStepsHasTheTestCaseStartupAndRightCounts() throws Exception {
        Element suite = suiteOf(run(RunResult.Status.ERROR, "no run-result.json produced"));
        assertCounts(suite, 1, 0, 1);
        assertEquals("startup", last(suite).getAttribute("name"));
        suite = suiteOf(run(RunResult.Status.HANG, "application did not exit within 5 ms (killed)"));
        assertCounts(suite, 1, 1, 0);
        assertEquals("startup", last(suite).getAttribute("name"));
    }

    private static RunResult run(RunResult.Status status, String error, RunResult.StepResult... steps) {
        RunResult r = new RunResult();
        r.scenarioName = "greet";
        r.status = status;
        r.error = error;
        r.steps.addAll(Arrays.asList(steps));
        return r;
    }

    private static RunResult.StepResult step(String id, RunResult.Status status, String error) {
        RunResult.StepResult s = new RunResult.StepResult();
        s.stepId = id;
        s.stepName = id;
        s.status = status;
        s.error = error;
        return s;
    }

    private Element suiteOf(RunResult r) throws Exception {
        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(r));
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        return (Element) doc.getElementsByTagName("testsuite").item(0);
    }

    private static Element last(Element suite) {
        NodeList all = suite.getElementsByTagName("testcase");
        return (Element) all.item(all.getLength() - 1);
    }

    /** The attributes of the test suite agree with its elements. */
    private static void assertCounts(Element suite, int tests, int failures, int errors) {
        assertEquals("testcase", tests, suite.getElementsByTagName("testcase").getLength());
        assertEquals("failure", failures, suite.getElementsByTagName("failure").getLength());
        assertEquals("error", errors, suite.getElementsByTagName("error").getLength());
        assertEquals("tests", String.valueOf(tests), suite.getAttribute("tests"));
        assertEquals("failures", String.valueOf(failures), suite.getAttribute("failures"));
        assertEquals("errors", String.valueOf(errors), suite.getAttribute("errors"));
    }

    private static RunResult.StepResult skippedStep(String id, String reason) {
        RunResult.StepResult s = new RunResult.StepResult();
        s.stepId = id;
        s.stepName = "n";
        s.status = RunResult.Status.SKIPPED;
        s.skipReason = reason;
        return s;
    }

    @Test
    public void skippedStepAndScenario() throws Exception {
        RunResult a = new RunResult();
        a.scenarioName = "a";
        RunResult.StepResult ok = new RunResult.StepResult();
        ok.stepId = "s001";
        ok.stepName = "n";
        a.steps.add(ok);
        a.steps.add(skippedStep("s002", "ticket 7"));
        a.steps.add(skippedStep("s003", null));
        RunResult b = new RunResult();
        b.scenarioName = "b";
        b.status = RunResult.Status.SKIPPED;
        b.skipReason = "fails until ticket 123 is fixed";

        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(a, b));
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        NodeList suites = doc.getElementsByTagName("testsuite");
        Element sa = (Element) suites.item(0);
        assertEquals("3", sa.getAttribute("tests"));
        assertEquals("0", sa.getAttribute("failures"));
        assertEquals("0", sa.getAttribute("errors"));
        assertEquals("2", sa.getAttribute("skipped"));
        NodeList sk = sa.getElementsByTagName("skipped");
        assertEquals(2, sk.getLength());
        assertEquals("ticket 7", ((Element) sk.item(0)).getAttribute("message"));
        assertEquals(false, ((Element) sk.item(1)).hasAttribute("message"));
        Element sb = (Element) suites.item(1);
        assertEquals("1", sb.getAttribute("tests"));
        assertEquals("0", sb.getAttribute("failures"));
        assertEquals("0", sb.getAttribute("errors"));
        assertEquals("1", sb.getAttribute("skipped"));
        NodeList cases = sb.getElementsByTagName("testcase");
        assertEquals(1, cases.getLength());
        assertEquals("scenario", ((Element) cases.item(0)).getAttribute("name"));
        assertEquals(1, sb.getElementsByTagName("skipped").getLength());
        assertEquals("fails until ticket 123 is fixed", ((Element) sb.getElementsByTagName("skipped").item(0)).getAttribute("message"));
    }

    @Test
    public void skipReasonIsEscaped() throws Exception {
        RunResult a = new RunResult();
        a.scenarioName = "a";
        a.steps.add(skippedStep("s001", "a<b & \"c\""));
        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(a));
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        assertEquals("a<b & \"c\"", ((Element) doc.getElementsByTagName("skipped").item(0)).getAttribute("message"));
        assertEquals(true, new String(java.nio.file.Files.readAllBytes(f), java.nio.charset.StandardCharsets.UTF_8).contains("a&lt;b &amp; &quot;c&quot;"));
    }

    @Test
    public void skippedAttributeEqualsTheSkippedElements() throws Exception {
        RunResult a = new RunResult();
        a.scenarioName = "a";
        RunResult.StepResult ng = new RunResult.StepResult();
        ng.stepId = "s001";
        ng.stepName = "n";
        ng.status = RunResult.Status.NO_GOLDEN;
        a.steps.add(ng);
        a.steps.add(skippedStep("s002", null));
        RunResult b = new RunResult();
        b.scenarioName = "b";
        b.status = RunResult.Status.SKIPPED;

        Path f = tmp.getRoot().toPath().resolve("junit.xml");
        JUnitXmlWriter.write(f, Arrays.asList(a, b));
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f.toFile());
        NodeList suites = doc.getElementsByTagName("testsuite");
        int sum = 0;
        for (int i = 0; i < suites.getLength(); i++) {
            Element suite = (Element) suites.item(i);
            int attr = Integer.parseInt(suite.getAttribute("skipped"));
            assertEquals(suite.getElementsByTagName("skipped").getLength(), attr);
            sum += attr;
        }
        assertEquals(3, sum);
    }
}
