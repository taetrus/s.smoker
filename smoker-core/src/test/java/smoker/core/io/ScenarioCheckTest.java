package smoker.core.io;

import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ScenarioCheckTest {

    private static final String EMPTY = scenario("");

    private static String scenario(String steps) {
        return "{\"schemaVersion\":2,\"name\":\"t\",\"steps\":[" + steps + "]}";
    }

    private static String step(String id, String action) {
        return "{\"id\":\"" + id + "\",\"name\":\"n\",\"action\":" + action + "}";
    }

    private static JsonObject tree(String json) {
        return Json.parse(json).getAsJsonObject();
    }

    /** The checked step is new: the old file has no steps. */
    private static List<ScenarioCheck.Problem> checkAction(String action) {
        return ScenarioCheck.check(tree(EMPTY), tree(scenario(step("s001", action))));
    }

    private static void ok(String action) {
        List<ScenarioCheck.Problem> p = checkAction(action);
        assertTrue(p.toString(), p.isEmpty());
    }

    private static void bad(String action, String field) {
        List<ScenarioCheck.Problem> p = checkAction(action);
        assertEquals(p.toString(), 1, p.size());
        assertEquals(field, p.get(0).field);
        assertEquals("s001", p.get(0).step);
        assertTrue(p.get(0).message.length() > 0);
    }

    private static final String LOC = "\"locator\":{\"name\":\"a.b\"}";

    @Test
    public void clickAcceptsCount1Or2AndButton1Or3() {
        ok("{\"type\":\"CLICK\"," + LOC + ",\"count\":2,\"button\":3,\"row\":0,\"column\":\"c\",\"path\":[\"a\"]}");
        ok("{\"type\":\"CLICK\"," + LOC + "}");
        bad("{\"type\":\"CLICK\"," + LOC + ",\"count\":3}", "count");
        bad("{\"type\":\"CLICK\"," + LOC + ",\"button\":2}", "button");
        bad("{\"type\":\"CLICK\"," + LOC + ",\"count\":\"2\"}", "count");
        bad("{\"type\":\"CLICK\"}", "locator");
    }

    @Test
    public void setTextNeedsALocatorAndAValue() {
        ok("{\"type\":\"SET_TEXT\"," + LOC + ",\"value\":\"x\"}");
        bad("{\"type\":\"SET_TEXT\"," + LOC + "}", "value");
        bad("{\"type\":\"SET_TEXT\",\"value\":\"x\"}", "locator");
    }

    @Test
    public void selectNeedsValueOrPath() {
        ok("{\"type\":\"SELECT\"," + LOC + ",\"value\":\"x\"}");
        ok("{\"type\":\"SELECT\"," + LOC + ",\"path\":[\"a\",\"b\"]}");
        bad("{\"type\":\"SELECT\"," + LOC + "}", "value");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"path\":[]}", "path");
    }

    @Test
    public void selectTakesSeveralValues() {
        ok("{\"type\":\"SELECT\"," + LOC + ",\"values\":[\"0\",\"2\"]}");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"values\":[]}", "values");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"values\":[\"0\",\"\"]}", "values");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"values\":\"0\"}", "values");
    }

    @Test
    public void selectTakesSeveralPaths() {
        ok("{\"type\":\"SELECT\"," + LOC + ",\"paths\":[[\"a\",\"b\"],[\"a\"]]}");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"paths\":[]}", "paths");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"paths\":[[]]}", "paths");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"paths\":[[\"a\",\"\"]]}", "paths");
        bad("{\"type\":\"SELECT\"," + LOC + ",\"paths\":[\"a\"]}", "paths");
    }

    @Test
    public void keyNeedsAKeyNameOfKeyEvent() {
        ok("{\"type\":\"KEY\",\"value\":\"ENTER\"}");
        ok("{\"type\":\"KEY\",\"value\":\"F5\",\"modifiers\":2," + LOC + "}");
        bad("{\"type\":\"KEY\",\"value\":\"RETURN\"}", "value");
        bad("{\"type\":\"KEY\"}", "value");
    }

    @Test
    public void waitNeedsAWholeNumberOf0OrMore() {
        ok("{\"type\":\"WAIT\",\"value\":\"0\"}");
        ok("{\"type\":\"WAIT\",\"value\":\"500\"}");
        ok("{\"type\":\"WAIT\",\"value\":500}");
        bad("{\"type\":\"WAIT\",\"value\":\"-1\"}", "value");
        bad("{\"type\":\"WAIT\",\"value\":\"1.5\"}", "value");
        bad("{\"type\":\"WAIT\",\"value\":\"abc\"}", "value");
        bad("{\"type\":\"WAIT\"}", "value");
    }

    @Test
    public void closeWindowNeedsWindowTitle() {
        ok("{\"type\":\"CLOSE_WINDOW\",\"locator\":{\"windowTitle\":\"Settings\"}}");
        ok("{\"type\":\"CLOSE_WINDOW\",\"locator\":{\"windowTitle\":\"Settings\",\"className\":\"JDialog\"}}");
        bad("{\"type\":\"CLOSE_WINDOW\",\"locator\":{\"name\":\"a.b\"}}", "locator");
        bad("{\"type\":\"CLOSE_WINDOW\"}", "locator");
    }

    @Test
    public void waitForNeedsAKnownAttributeAndAValidRegex() {
        String base = "{\"type\":\"WAIT_FOR\"," + LOC;
        ok(base + ",\"attribute\":\"text\",\"matches\":\"done.*\",\"timeoutMs\":5000}");
        ok(base + ",\"attribute\":\"rowCount\",\"matches\":\"3\"}");
        bad(base + ",\"attribute\":\"text\",\"matches\":\"(\"}", "matches");
        bad(base + ",\"attribute\":\"color\",\"matches\":\"x\"}", "attribute");
        bad(base + ",\"attribute\":\"text\"}", "matches");
        bad(base + ",\"attribute\":\"text\",\"matches\":\"x\",\"timeoutMs\":0}", "timeoutMs");
        bad("{\"type\":\"WAIT_FOR\",\"attribute\":\"text\",\"matches\":\"x\"}", "locator");
    }

    @Test
    public void setCellNeedsRowColumnAndValue() {
        ok("{\"type\":\"SET_CELL\"," + LOC + ",\"row\":1,\"column\":\"Name\",\"value\":\"v\"}");
        bad("{\"type\":\"SET_CELL\"," + LOC + ",\"column\":\"Name\",\"value\":\"v\"}", "row");
        bad("{\"type\":\"SET_CELL\"," + LOC + ",\"row\":1,\"value\":\"v\"}", "column");
        bad("{\"type\":\"SET_CELL\"," + LOC + ",\"row\":1,\"column\":\"Name\"}", "value");
    }

    @Test
    public void aLocatorNeedsANameOrAClassName() {
        ok("{\"type\":\"CLICK\",\"locator\":{\"className\":\"JButton\",\"text\":\"OK\"}}");
        bad("{\"type\":\"CLICK\",\"locator\":{\"text\":\"OK\"}}", "locator");
        bad("{\"type\":\"CLICK\",\"locator\":{\"name\":\"\"}}", "locator");
    }

    @Test
    public void anUnknownActionTypeInAChangedStepIsAProblem() {
        bad("{\"type\":\"DRAG\"," + LOC + "}", "type");
        bad("{\"type\":\"click\"," + LOC + "}", "type");
    }

    @Test
    public void anOldStepWithAWrongActionThatDidNotChangeIsAccepted() {
        String s = scenario(step("s001", "{\"type\":\"KEY\",\"value\":\"RETURN\"}"));
        assertTrue(ScenarioCheck.check(tree(s), tree(s)).isEmpty());
        String changed = scenario(step("s001", "{\"type\":\"KEY\",\"value\":\"RETURN2\"}"));
        assertEquals(1, ScenarioCheck.check(tree(s), tree(changed)).size());
    }

    @Test
    public void twoStepsWithTheSameIdAreAProblem() {
        String a = "{\"type\":\"WAIT\",\"value\":\"1\"}";
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY),
                tree(scenario(step("s001", a) + "," + step("s001", a))));
        assertEquals(p.toString(), 1, p.size());
        assertEquals("steps", p.get(0).field);
    }

    @Test
    public void aStepWithoutAnIdHasAnIndex() {
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY),
                tree(scenario("{\"name\":\"n\",\"action\":{\"type\":\"WAIT\",\"value\":\"1\"}}")));
        assertEquals(1, p.size());
        assertEquals("id", p.get(0).field);
        assertEquals(Integer.valueOf(0), p.get(0).index);
    }

    @Test
    public void aTimeLimitOf0IsAProblem() {
        JsonObject n = tree(EMPTY);
        n.addProperty("quietMs", 0);
        n.addProperty("stepTimeoutMs", 1.5);
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY), n);
        assertEquals(p.toString(), 2, p.size());
        assertEquals("quietMs", p.get(0).field);
        assertEquals("stepTimeoutMs", p.get(1).field);
        n.addProperty("startupTimeoutMs", 60000);
        n.addProperty("quietMs", 400);
        n.addProperty("stepTimeoutMs", 15000);
        assertTrue(ScenarioCheck.check(tree(EMPTY), n).isEmpty());
    }

    @Test
    public void aWrongRegexInTheIgnoreRulesNamesItsEntry() {
        JsonObject n = tree("{\"schemaVersion\":2,\"ignore\":{\"paths\":[\"a\",\"(\"],\"valuePatterns\":[\"x\",\"y\",\"[\"]},\"steps\":[]}");
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY), n);
        assertEquals(p.toString(), 2, p.size());
        assertEquals("ignore.paths[1]", p.get(0).field);
        assertEquals("ignore.valuePatterns[2]", p.get(1).field);
    }

    private static List<ScenarioCheck.Problem> fieldsProblems(String fields) {
        JsonObject n = tree("{\"schemaVersion\":2,\"ignore\":{\"fields\":" + fields + "},\"steps\":[]}");
        return ScenarioCheck.check(tree(EMPTY), n);
    }

    private static void assertOneFieldsProblem(String fields, String field, String message) {
        List<ScenarioCheck.Problem> p = fieldsProblems(fields);
        assertEquals(p.toString(), 1, p.size());
        assertEquals(field, p.get(0).field);
        assertEquals(message, p.get(0).message);
    }

    @Test
    public void fieldsNotAList() {
        assertOneFieldsProblem("{}", "ignore.fields", "the entry must be a list");
    }

    @Test
    public void fieldsEntryNotAnObject() {
        assertOneFieldsProblem("[\"x\"]", "ignore.fields[0]", "the entry must be an object with path and attributes");
    }

    @Test
    public void fieldsPathMissingOrEmpty() {
        assertOneFieldsProblem("[{\"attributes\":[\"text\"]}]", "ignore.fields[0].path", "the entry must be a text");
        assertOneFieldsProblem("[{\"path\":\"\",\"attributes\":[\"text\"]}]", "ignore.fields[0].path", "the entry must be a text");
    }

    @Test
    public void fieldsPathNotARegex() {
        assertOneFieldsProblem("[{\"path\":\"(\",\"attributes\":[\"text\"]}]", "ignore.fields[0].path",
                "the entry is not a valid regular expression");
    }

    @Test
    public void fieldsAttributesMissingOrEmpty() {
        assertOneFieldsProblem("[{\"path\":\"#f$\"}]", "ignore.fields[0].attributes", "the entry must be a list of attribute names");
        assertOneFieldsProblem("[{\"path\":\"#f$\",\"attributes\":[]}]", "ignore.fields[0].attributes",
                "the entry must be a list of attribute names");
    }

    @Test
    public void fieldsUnknownAttribute() {
        assertOneFieldsProblem("[{\"path\":\"#f$\",\"attributes\":[\"text\",\"colour\"]}]", "ignore.fields[0].attributes[1]",
                "the attribute colour is not known");
    }

    @Test
    public void aValidRuleGivesNoProblem() {
        assertTrue(fieldsProblems("[{\"path\":\"#f$\",\"attributes\":[\"text\",\"enabled\"]}]").isEmpty());
        assertTrue(fieldsProblems("null").isEmpty());
    }

    @Test
    public void anUnknownNameInIgnoreAttributesIsStillAccepted() {
        JsonObject n = tree("{\"schemaVersion\":2,\"ignore\":{\"attributes\":[\"colour\"]},\"steps\":[]}");
        assertTrue(ScenarioCheck.check(tree(EMPTY), n).isEmpty());
    }

    @Test
    public void aLineBreakInANameIsAProblem() {
        String s = "{\"id\":\"s001\",\"name\":\"a\\nb\",\"group\":\"g\\r\",\"action\":{\"type\":\"CLICK\","
                + "\"locator\":{\"name\":\"x\\ny\"}}}";
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY), tree(scenario(s)));
        assertEquals(p.toString(), 3, p.size());
        assertEquals("name", p.get(0).field);
        assertEquals("group", p.get(1).field);
        assertEquals("locator", p.get(2).field);
    }

    @Test
    public void aRowBelow0AndAnEmptyPathAreProblems() {
        bad("{\"type\":\"CLICK\"," + LOC + ",\"row\":-1}", "row");
        bad("{\"type\":\"CLICK\"," + LOC + ",\"path\":[]}", "path");
        bad("{\"type\":\"CLICK\"," + LOC + ",\"path\":[\"a\",\"\"]}", "path");
    }

    @Test
    public void aFieldThatTheTableDoesNotNameIsAccepted() {
        ok("{\"type\":\"SET_TEXT\"," + LOC + ",\"value\":\"x\",\"future\":{\"a\":1}}");
        JsonObject n = tree(scenario(step("s001", "{\"type\":\"WAIT\",\"value\":\"1\"}")));
        n.addProperty("somethingNew", true);
        assertTrue(ScenarioCheck.check(n, n).isEmpty());
    }

    @Test
    public void theRulesOfReadScenarioApplyToTheNewTree() {
        JsonObject n = tree(EMPTY);
        n.addProperty("compare", "some");
        assertEquals("compare", ScenarioCheck.check(tree(EMPTY), n).get(0).field);
        JsonObject w = tree("{\"schemaVersion\":2,\"windowKeys\":[{\"pattern\":\"(\",\"key\":\"k\"}],\"steps\":[]}");
        assertEquals("windowKeys", ScenarioCheck.check(tree(EMPTY), w).get(0).field);
        JsonObject v = tree("{\"schemaVersion\":1,\"steps\":[]}");
        assertEquals("schemaVersion", ScenarioCheck.check(tree(EMPTY), v).get(0).field);
    }

    @Test
    public void theLocatorIndexIsAWholeNumberOf0OrMore() {
        ok("{\"type\":\"CLICK\",\"locator\":{\"className\":\"JButton\",\"index\":1}}");
        ok("{\"type\":\"CLICK\",\"locator\":{\"className\":\"JButton\",\"index\":0}}");
        bad("{\"type\":\"CLICK\",\"locator\":{\"className\":\"JButton\",\"index\":\"1a\"}}", "locator.index");
        bad("{\"type\":\"CLICK\",\"locator\":{\"className\":\"JButton\",\"index\":-1}}", "locator.index");
        bad("{\"type\":\"CLICK\",\"locator\":{\"className\":\"JButton\",\"index\":1.5}}", "locator.index");
    }

    @Test
    public void aTreeThatReadScenarioRefusesIsAProblem() {
        JsonObject n = tree(EMPTY);
        n.add("ignore", new com.google.gson.JsonArray());
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY), n);
        assertEquals(p.toString(), 1, p.size());
        assertEquals("ignore", p.get(0).field);
        JsonObject d = tree(EMPTY);
        d.add("description", new com.google.gson.JsonObject());
        p = ScenarioCheck.check(tree(EMPTY), d);
        assertEquals(p.toString(), 1, p.size());
        assertEquals("description", p.get(0).field);
    }

    @Test
    public void theCheckDoesNotDependOnTheLocale() {
        Locale saved = Locale.getDefault();
        Locale.setDefault(new Locale("tr", "TR"));
        try {
            ok("{\"type\":\"KEY\",\"value\":\"ENTER\"}");
            ok("{\"type\":\"KEY\",\"value\":\"INSERT\"}");
            ok("{\"type\":\"CLICK\"," + LOC + "}");
            bad("{\"type\":\"KEY\",\"value\":\"enter\"}", "value");
            bad("{\"type\":\"click\"," + LOC + "}", "type");
        } finally {
            Locale.setDefault(saved);
        }
    }

    @Test
    public void skipMustBeABoolean() {
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY),
                tree("{\"schemaVersion\":2,\"name\":\"t\",\"skip\":\"yes\",\"steps\":[]}"));
        assertEquals(p.toString(), 1, p.size());
        assertEquals("skip", p.get(0).field);
        p = ScenarioCheck.check(tree(EMPTY), tree(scenario("{\"id\":\"s001\",\"name\":\"n\",\"skipReason\":5,"
                + "\"action\":{\"type\":\"CLICK\"," + LOC + "}}")));
        assertEquals(p.toString(), 1, p.size());
        assertEquals("skipReason", p.get(0).field);
        assertEquals("s001", p.get(0).step);
    }

    @Test
    public void skipReasonWithoutSkipIsAllowed() {
        List<ScenarioCheck.Problem> p = ScenarioCheck.check(tree(EMPTY),
                tree("{\"schemaVersion\":2,\"name\":\"t\",\"skipReason\":\"later\",\"steps\":[]}"));
        assertTrue(p.toString(), p.isEmpty());
    }
}
