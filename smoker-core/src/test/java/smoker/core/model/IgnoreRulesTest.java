package smoker.core.model;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IgnoreRulesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void emptyRulesIgnoreNothing() {
        IgnoreRules r = new IgnoreRules();
        assertFalse(r.ignoresPath("[Demo]/#demo.result"));
        assertFalse(r.ignoresAttribute("text"));
        assertFalse(r.valuesEquivalent("a", "a"));
    }

    @Test
    public void pathPatternMatchesAPartOfThePath() {
        IgnoreRules r = new IgnoreRules();
        r.paths.add("#demo\\.clock");
        assertTrue(r.ignoresPath("[Demo]/JPanel[0]/#demo.clock"));
        assertFalse(r.ignoresPath("[Demo]/JPanel[0]/#demo.result"));
    }

    @Test
    public void attributeNameMustAgreeExactly() {
        IgnoreRules r = new IgnoreRules();
        r.attributes.add("rowCount");
        assertTrue(r.ignoresAttribute("rowCount"));
        assertFalse(r.ignoresAttribute("rowcount"));
        assertFalse(r.ignoresAttribute("row"));
    }

    @Test
    public void valuesAreEquivalentOnlyWhenBothSidesMatch() {
        IgnoreRules r = new IgnoreRules();
        r.valuePatterns.add("Run #\\d+");
        assertTrue(r.valuesEquivalent("Run #1", "Run #42"));
        assertFalse(r.valuesEquivalent("Run #1", "Run x"));
        assertFalse(r.valuesEquivalent(null, "Run #1"));
        assertFalse(r.valuesEquivalent("Run #1", null));
    }

    @Test
    public void rulesReadFromJsonCompileTheirPatterns() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("ignore.json");
        Files.write(f, "{\"paths\":[\"#x$\"],\"attributes\":[\"title\"],\"valuePatterns\":[\"\\\\d+\"]}"
                .getBytes(StandardCharsets.UTF_8));
        IgnoreRules r = Json.read(f, IgnoreRules.class);
        assertTrue(r.ignoresPath("[W]/#x"));
        assertTrue(r.ignoresAttribute("title"));
        assertTrue(r.valuesEquivalent("1", "2"));
    }

    private static FieldRule rule(String path, String... attrs) {
        FieldRule f = new FieldRule();
        f.path = path;
        f.attributes = new java.util.ArrayList<String>(Arrays.asList(attrs));
        return f;
    }

    @Test
    public void aFieldRuleIgnoresItsAttributeOnAMatchingPathOnly() {
        IgnoreRules r = new IgnoreRules();
        r.fields.add(rule("@SettingsDialog\\.modelField$", "text"));
        assertTrue(r.ignoresAttribute("[Settings]/#@SettingsDialog.modelField", "text"));
        assertFalse(r.ignoresAttribute("[Settings]/#@SettingsDialog.modelField", "enabled"));
        assertFalse(r.ignoresAttribute("[Settings]/#@SettingsDialog.other", "text"));
    }

    @Test
    public void theGlobalListStillIgnoresEverywhere() {
        IgnoreRules r = new IgnoreRules();
        r.attributes.add("itemCount");
        assertTrue(r.ignoresAttribute("[A]/#x", "itemCount"));
    }

    @Test
    public void nullListsCountAsEmpty() {
        IgnoreRules r = new IgnoreRules();
        r.fields = null;
        assertFalse(r.ignoresAttribute("[A]/#x", "text"));
        r.fields = new java.util.ArrayList<FieldRule>();
        FieldRule f = rule("#x$", "text");
        f.attributes = null;
        r.fields.add(f);
        assertFalse(r.ignoresAttribute("[A]/#x", "text"));
        r = new IgnoreRules();
        r.fields.add(rule(null, "text"));
        assertFalse(r.ignoresAttribute("[A]/#x", "text"));
    }

    @Test
    public void exactPathRegexMatchesThatPathOnly() {
        String path = "[Settings]/#@SettingsDialog.modelField";
        String re = IgnoreRules.exactPathRegex(path);
        assertEquals("^\\[Settings\\]/#@SettingsDialog\\.modelField$", re);
        Pattern p = Pattern.compile(re);
        assertTrue(p.matcher(path).find());
        assertFalse(p.matcher("[Settings]/#@SettingsDialogXmodelField").find());
        assertFalse(p.matcher("[Settings]/#@SettingsDialog.modelField2").find());
        String odd = "[W]/a$b(c)*d+e?f{g}|h^i\\j";
        Pattern q = Pattern.compile(IgnoreRules.exactPathRegex(odd));
        assertTrue(q.matcher(odd).find());
        assertFalse(q.matcher(odd + "x").find());
        assertFalse(q.matcher("x" + odd).find());
    }
}
