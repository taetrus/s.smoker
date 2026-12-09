package smoker.agent;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Run also with -Plocale-tr: values must parse the same in the Turkish locale (F-16). */
public class AgentConfigTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Map<String, String> kv(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static AgentConfig cfg(String... kv) {
        Map<String, String> m = kv("scenario.1", "a.json");
        m.putAll(kv(kv));
        return AgentConfig.fromMap(m, "test");
    }

    private static String message(String... kv) {
        try {
            cfg(kv);
            fail();
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    @Test
    public void labelKey() {
        assertEquals("jre8", cfg("label", "jre8").label);
        assertNull(cfg().label);
    }

    @Test
    public void modeIsCaseInsensitive() {
        assertEquals(AgentConfig.Mode.PLAY, cfg("mode", "play").mode);
        assertEquals(AgentConfig.Mode.RECORD, cfg("mode", "Record").mode);
    }

    @Test
    public void screenshotsOffIsCaseInsensitive() {
        assertFalse(cfg("screenshots", "OFF").screenshots);
        assertTrue(cfg("screenshots", "evidence").screenshots);
    }

    @Test
    public void allKeysAreParsed() {
        AgentConfig c = cfg("mode", "play", "scenario.2", "b.json", "out", "o", "log.1", "a.log", "log.2", "b.log",
                "failRegex", "FATAL", "allowRegex", "noise", "edtHangMs", "900", "exitWhenDone", "false");
        assertEquals(Arrays.asList(Paths.get("a.json"), Paths.get("b.json")), c.scenarios);
        assertEquals(Paths.get("o"), c.out);
        assertEquals(2, c.logFiles.size());
        assertEquals(Paths.get("b.log"), c.logFiles.get(1));
        assertEquals("FATAL", c.failRegex);
        assertEquals("noise", c.allowRegex);
        assertEquals(900L, c.edtHangMs);
        assertFalse(c.exitWhenDone);
    }

    @Test
    public void newKeysAndDefaults() {
        AgentConfig d = cfg();
        assertEquals("%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n", d.logPattern);
        assertEquals(LogLevel.ERROR, d.failLevel);
        assertEquals("\\b(ERROR|SEVERE|FATAL)\\b", d.failRegex);
        assertEquals(Charset.defaultCharset(), d.logCharset);
        assertEquals(10_000L, d.stopTimeoutMs);
        assertTrue(d.resetCommands.isEmpty());

        AgentConfig c = cfg("logPattern", "%d %msg%n", "failLevel", "warn", "logCharset", "windows-1252");
        assertEquals("%d %msg%n", c.logPattern);
        assertEquals(LogLevel.WARN, c.failLevel);
        assertEquals(Charset.forName("windows-1252"), c.logCharset);
    }

    @Test
    public void fromArgsRefusesTheOldForm() {
        for (String old : new String[] {"mode=play;scenario=a.json", "", null}) {
            try {
                AgentConfig.fromArgs(old);
                fail();
            } catch (IllegalArgumentException e) {
                assertEquals("use config=<file> (see README)", e.getMessage());
            }
        }
    }

    @Test
    public void fromArgsTakesAPathWithSemicolonsAndSpaces() throws Exception {
        Path dir = tmp.newFolder("out;1 a=b").toPath();
        Path f = dir.resolve("agent.cfg");
        Files.write(f, Arrays.asList("scenario.1=x.json", "out=" + dir), StandardCharsets.UTF_8);
        AgentConfig c = AgentConfig.fromArgs("config=" + f);
        assertEquals(Paths.get("x.json"), c.scenarios.get(0));
        assertEquals(dir, c.out);
    }

    @Test
    public void configEncodedReadsAFileInAFolderOutsideAscii() throws Exception {
        Path dir = tmp.newFolder("\u00C7a\u011Fr\u0131 \u00D6 \u0160").toPath();
        Path f = dir.resolve("agent.cfg");
        Files.write(f, Arrays.asList("scenario.1=x.json", "out=o"), StandardCharsets.UTF_8);
        AgentConfig c = AgentConfig.fromArgs("configEncoded=" + smoker.core.io.ArgCode.encode(f.toString()));
        assertEquals(Paths.get("x.json"), c.scenarios.get(0));
        assertEquals(Paths.get("o"), c.out);
    }

    @Test
    public void configEncodedWithABadFormIsRefused() {
        try {
            AgentConfig.fromArgs("configEncoded=%zz");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("configEncoded: not in the encoded form: %zz", e.getMessage());
        }
    }

    @Test
    public void configEncodedWithoutAValueGivesThePresentText() {
        try {
            AgentConfig.fromArgs("configEncoded=");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("use config=<file> (see README)", e.getMessage());
        }
    }

    @Test
    public void aPlainConfigWithAPercentSignIsNotDecoded() throws Exception {
        Path dir = tmp.newFolder("50%41").toPath();
        Path f = dir.resolve("agent.cfg");
        Files.write(f, Arrays.asList("scenario.1=x.json"), StandardCharsets.UTF_8);
        AgentConfig c = AgentConfig.fromArgs("config=" + f);
        assertEquals(Paths.get("x.json"), c.scenarios.get(0));
    }

    @Test
    public void unknownKeyIsRefused() {
        assertEquals("unknown key 'scenaro.1' in test", message("scenaro.1", "a.json"));
    }

    @Test
    public void numberedKeysHaveNoGap() {
        assertEquals("missing key 'scenario.2' in test", message("scenario.3", "c.json"));
        assertEquals("missing key 'log.1' in test", message("log.2", "b.log"));
    }

    @Test
    public void scenarioOneIsRequired() {
        try {
            AgentConfig.fromMap(kv("mode", "play"), "test");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("missing key 'scenario.1' in test", e.getMessage());
        }
    }

    @Test
    public void logFilesAreNumbered() {
        AgentConfig c = cfg("log.1", "a,b.log");
        assertEquals(Arrays.asList(Paths.get("a,b.log")), c.logFiles);
    }

    @Test
    public void resetCommandsGetTheirTimeouts() {
        AgentConfig c = cfg("resetCommand.1", "x y", "resetCommand.2", "z", "resetTimeoutS.2", "5");
        assertEquals(Arrays.asList("x y", "z"), c.resetCommands);
        assertEquals(Arrays.asList(60L, 5L), c.resetTimeoutS);
        assertEquals("unknown key 'resetTimeoutS.3' in test", message("resetCommand.1", "x", "resetTimeoutS.3", "5"));
    }

    @Test
    public void stopTimeoutAndAliveFile() {
        AgentConfig c = cfg("stopTimeoutMs", "2500", "aliveFile", "alive.txt", "resetScenario", "r.json");
        assertEquals(2500L, c.stopTimeoutMs);
        assertEquals(Paths.get("alive.txt"), c.aliveFile);
        assertEquals(Paths.get("r.json"), c.resetScenario);
    }

    @Test
    public void controlDirIsReadInRecordMode() {
        assertNull(cfg("mode", "record").controlDir);
        assertEquals(Paths.get("s", "record"), cfg("mode", "record", "controlDir", "s/record").controlDir);
    }

    @Test
    public void controlDirWithModePlayIsRefused() {
        try {
            cfg("controlDir", "s/record");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("controlDir needs mode=record", e.getMessage());
        }
        try {
            cfg("mode", "play", "controlDir", "s/record");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("controlDir needs mode=record", e.getMessage());
        }
    }

    @Test
    public void stopFileIsAcceptedInRecordMode() {
        assertEquals(Paths.get("x", "stop"), cfg("mode", "record", "stopFile", "x/stop").stopFile);
    }

    @Test
    public void stopFileIsAnOptionalPath() {
        assertNull(cfg().stopFile);
        assertEquals(Paths.get("runs", "x", "stop-request"), cfg("stopFile", "runs/x/stop-request").stopFile);
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownFailLevelIsRefused() {
        cfg("failLevel", "LOUD");
    }

    @Test(expected = IllegalArgumentException.class)
    public void unsupportedLogPatternIsRefused() {
        cfg("logPattern", "%xyz");
    }

    @Test
    public void unknownLogCharsetHasAClearMessage() {
        assertEquals("smoker: logCharset: 'no-such-cs' is not supported", message("logCharset", "no-such-cs"));
    }

    @Test
    public void badConfigPrintsOneFatalLine() throws Exception {
        Path f = tmp.newFile("bad.cfg").toPath();
        Files.write(f, Arrays.asList("scenario.1=a.json", "logPattern=%xyz"), StandardCharsets.UTF_8);
        PrintStream before = System.err;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setErr(new PrintStream(bytes, true, "UTF-8"));
        try {
            SmokerAgent.parseConfig("config=" + f);
            fail();
        } catch (IllegalArgumentException e) {
            // expected
        } finally {
            System.setErr(before);
        }
        assertEquals("[smoker] fatal: smoker: logPattern: conversion word %xyz is not supported"
                + System.getProperty("line.separator"), new String(bytes.toByteArray(), StandardCharsets.UTF_8));
    }

    @Test
    public void stopOnFailKey() {
        assertFalse(cfg().stopOnFail);
        assertTrue(cfg("stopOnFail", "true").stopOnFail);
        assertFalse(cfg("stopOnFail", "false").stopOnFail);
        for (String v : new String[] {"yes", "", "True"}) {
            assertEquals("stopOnFail: '" + v + "' is not true or false", message("stopOnFail", v));
        }
    }

    @Test
    public void conditionKeys() {
        AgentConfig c = cfg("locale", "en_US", "timeZone", "UTC", "lookAndFeel", "x.Y", "windowSize", "1280x800");
        assertEquals("en-US", c.locale.toLanguageTag());
        assertEquals("UTC", c.timeZone.getID());
        assertEquals("x.Y", c.lookAndFeel);
        assertEquals(1280, c.windowWidth);
        assertEquals(800, c.windowHeight);
        assertEquals("timeZone: 'Mars/Phobos' is not a time zone ID of this JRE (example: Europe/Istanbul)",
                message("timeZone", "Mars/Phobos"));
        assertEquals("javax.swing.plaf.metal.MetalLookAndFeel", cfg("lookAndFeel", "crossplatform").lookAndFeel);
        String system = cfg("lookAndFeel", "system").lookAndFeel;
        assertTrue(system, system != null && !system.isEmpty() && !"system".equals(system));
        assertEquals("lookAndFeel: the value is empty", message("lookAndFeel", ""));
        assertEquals("locale: '_US' is not a language tag (example: en-US)", message("locale", "_US"));
        assertEquals("windowSize: 'big' is not <width>x<height> (example: 1280x800)", message("windowSize", "big"));
        AgentConfig none = cfg();
        assertNull(none.locale);
        assertNull(none.timeZone);
        assertNull(none.lookAndFeel);
        assertEquals(0, none.windowWidth);
        assertEquals(0, none.windowHeight);
    }

    @Test
    public void systemLookAndFeelByOsName() {
        assertEquals("com.sun.java.swing.plaf.windows.WindowsLookAndFeel", AgentConfig.systemLookAndFeel("Windows 10"));
        assertEquals("com.apple.laf.AquaLookAndFeel", AgentConfig.systemLookAndFeel("Mac OS X"));
        assertEquals("javax.swing.plaf.metal.MetalLookAndFeel", AgentConfig.systemLookAndFeel("Linux"));
        assertEquals("com.sun.java.swing.plaf.windows.WindowsLookAndFeel", AgentConfig.systemLookAndFeel("WINDOWS"));
    }

    private static AgentConfig cfgNoScenario(String... kv) {
        return AgentConfig.fromMap(kv(kv), "test");
    }

    private static final String HEX = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    public void idleNeedsNoScenario() {
        AgentConfig c = cfgNoScenario("mode", "idle", "appLock", "app.lock", "ack", "ack.json");
        assertEquals(AgentConfig.Mode.IDLE, c.mode);
        assertEquals(Paths.get("app.lock"), c.appLock);
        assertEquals(Paths.get("ack.json"), c.ack);
    }

    @Test
    public void idleNeedsAppLock() {
        try {
            cfgNoScenario("mode", "idle");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("missing key 'appLock'"));
        }
    }

    @Test
    public void stayNeedsPlayOrRecord() {
        try {
            cfgNoScenario("mode", "idle", "appLock", "l", "stay", "true");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("stay"));
        }
        assertTrue(cfg("stay", "true").stay);
    }

    @Test
    public void stayWithRecordNeedsControlDir() {
        try {
            AgentConfig.fromMap(kv("mode", "record", "scenario.1", "a.json", "stay", "true"), "test");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("controlDir"));
        }
        assertTrue(AgentConfig.fromMap(kv("mode", "record", "scenario.1", "a.json", "stay", "true",
                "controlDir", "c"), "test").stay);
    }

    @Test
    public void endFileNeedsStay() {
        try {
            cfg("endFile", "e");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("endFile"));
        }
        assertEquals(Paths.get("e"), cfg("stay", "true", "endFile", "e").endFile);
    }

    @Test
    public void aWrongAgentIdIsRefused() {
        for (String bad : new String[] {"abc", HEX.toUpperCase(Locale.ROOT), HEX + "0", HEX.substring(1) + "g"}) {
            try {
                cfgNoScenario("mode", "leave", "agentId", bad);
                fail(bad);
            } catch (IllegalArgumentException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("agentId"));
            }
        }
        assertEquals(HEX, cfgNoScenario("mode", "leave", "agentId", HEX).agentId);
    }

    @Test
    public void leaveAndStopNeedOnlyModeAckAndAgentId() {
        AgentConfig l = cfgNoScenario("mode", "leave", "ack", "a.json", "agentId", HEX);
        assertEquals(AgentConfig.Mode.LEAVE, l.mode);
        AgentConfig s = cfgNoScenario("mode", "stop", "ack", "a.json", "agentId", HEX, "stopTimeoutMs", "500");
        assertEquals(AgentConfig.Mode.STOP, s.mode);
        assertEquals(500, s.stopTimeoutMs);
    }
}
