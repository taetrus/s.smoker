package smoker.cli;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The undo store (WP-12, R-62). */
public class SessionUndoTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path home;
    private Path a;
    private Path b;
    private SessionUndo store;

    @Before
    public void setUp() throws Exception {
        Path root = tmp.getRoot().toPath().toAbsolutePath().normalize();
        home = root.resolve("home");
        Files.createDirectories(root.resolve("s"));
        a = root.resolve("s").resolve("greet.json");
        b = root.resolve("s").resolve("greet.golden.json");
        store = new SessionUndo(home);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private void change(String slot, byte[] na, byte[] nb) throws IOException {
        SessionUndo.Pending p = store.begin("s1", slot, "edit", "saved", Arrays.asList(a, b));
        if (na != null) Files.write(a, na);
        if (nb != null) Files.write(b, nb);
        p.commit();
    }

    /** F-60: the delete in the store removes a junction as an entry; its target stays (Windows only). */
    @Test
    public void deleteTreeRemovesAJunctionAndKeepsItsTarget() throws Exception {
        Path dir = home.resolve("undo").resolve("s1").resolve("slot");
        Files.createDirectories(dir);
        Path outside = tmp.newFolder("junction-outside").toPath();
        Files.write(outside.resolve("keep.txt"), new byte[] {1});
        Files.write(dir.resolve("old.json"), new byte[] {2});
        SessionRunsTest.junction(dir.resolve("j"), outside);
        store.deleteTree(dir);
        assertFalse(Files.exists(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(outside.resolve("keep.txt")));
    }

    @Test
    public void undoPutsBackTheBytes() throws Exception {
        Files.write(a, bytes("A0"));
        Files.write(b, bytes("B0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        SessionUndo.Info i = store.info("s1", "scenario-greet", Arrays.asList(a, b));
        assertTrue(i.can);
        assertEquals("edit", i.what);
        assertEquals("saved", i.text);
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
        assertArrayEquals(bytes("B0"), Files.readAllBytes(b));
    }

    @Test
    public void undoDeletesAFileThatWasNotPresent() throws Exception {
        Files.write(a, bytes("A0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
        assertFalse(Files.exists(b));
    }

    @Test
    public void aFileThatChangedAfterTheChangeRefuses() throws Exception {
        Files.write(a, bytes("A0"));
        Files.write(b, bytes("B0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        Files.write(a, bytes("A2"));
        try {
            store.undo("s1", "scenario-greet", Arrays.asList(a, b));
            fail("Refused expected");
        } catch (SessionWrite.Refused e) {
            assertEquals("undo: greet.json changed after this change", e.getMessage());
        }
        assertArrayEquals(bytes("A2"), Files.readAllBytes(a));
        assertArrayEquals(bytes("B1"), Files.readAllBytes(b));
    }

    @Test
    public void infoSaysCanFalseForAChangedFile() throws Exception {
        Files.write(a, bytes("A0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        Files.write(b, bytes("B2"));
        SessionUndo.Info i = store.info("s1", "scenario-greet", Arrays.asList(a, b));
        assertFalse(i.can);
        assertEquals("undo: greet.golden.json changed after this change", i.reason);
    }

    @Test
    public void anUndoEmptiesTheSlot() throws Exception {
        Files.write(a, bytes("A0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertNull(store.info("s1", "scenario-greet", Arrays.asList(a, b)));
        try {
            store.undo("s1", "scenario-greet", Arrays.asList(a, b));
            fail("NotFound expected");
        } catch (SessionData.NotFound e) {
            assertEquals("undo: no change to take back", e.getMessage());
        }
    }

    @Test
    public void aNewChangeReplacesTheSlot() throws Exception {
        Files.write(a, bytes("A0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        change("scenario-greet", bytes("A2"), bytes("B2"));
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertArrayEquals(bytes("A1"), Files.readAllBytes(a));
        assertArrayEquals(bytes("B1"), Files.readAllBytes(b));
        assertNull(store.info("s1", "scenario-greet", Arrays.asList(a, b)));
    }

    @Test
    public void rollbackPutsBackAfterAPartWrite() throws Exception {
        Files.write(a, bytes("A0"));
        Files.write(b, bytes("B0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        SessionUndo.Pending p = store.begin("s1", "scenario-greet", "approve", "x", Arrays.asList(a, b));
        Files.write(a, bytes("A9"));
        p.rollback();
        assertArrayEquals(bytes("A1"), Files.readAllBytes(a));
        assertArrayEquals(bytes("B1"), Files.readAllBytes(b));
        assertEquals("edit", store.info("s1", "scenario-greet", Arrays.asList(a, b)).what);
        assertFalse(Files.exists(home.resolve("undo").resolve("s1").resolve("scenario-greet.new")));
    }

    @Test
    public void rollbackDeletesAFileThatWasNotPresent() throws Exception {
        Files.write(a, bytes("A0"));
        SessionUndo.Pending p = store.begin("s1", "scenario-greet", "approve", "x", Arrays.asList(a, b));
        Files.write(b, bytes("B9"));
        p.rollback();
        assertFalse(Files.exists(b));
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
    }

    @Test
    public void beginFailsWhenTheStoreCannotBeWritten() throws Exception {
        Files.createDirectories(home);
        Files.write(home.resolve("undo"), bytes("not a folder"));
        Files.write(a, bytes("A0"));
        try {
            store.begin("s1", "scenario-greet", "edit", "x", Arrays.asList(a, b));
            fail("IOException expected");
        } catch (IOException expected) {
            // ok
        }
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
        assertFalse(Files.exists(b));
    }

    @Test
    public void crlfAndAByteOrderMarkComeBackExactly() throws Exception {
        byte[] first = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '{', '\r', '\n', '}', '\r', '\n'};
        Files.write(a, first);
        change("scenario-greet", bytes("{}\n"), bytes("{}\n"));
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertArrayEquals(first, Files.readAllBytes(a));
    }

    @Test
    public void theSlotOfAKeyWithABlankAndANonAsciiCharacter() throws Exception {
        String slot = SessionUndo.scenarioSlot("orders create ü");
        assertEquals("scenario-orders%20create%20%C3%BC", slot);
        Files.write(a, bytes("A0"));
        change(slot, bytes("A1"), bytes("B1"));
        assertNotNull(store.info("s1", slot, Arrays.asList(a, b)));
        store.undo("s1", slot, Arrays.asList(a, b));
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
    }

    @Test
    public void twoSessionsDoNotShareASlot() throws Exception {
        Files.write(a, bytes("A0"));
        SessionUndo.Pending p = store.begin("s1", SessionUndo.BASELINE, "baseline", "x", Arrays.asList(a));
        Files.write(a, bytes("A1"));
        p.commit();
        assertNotNull(store.info("s1", SessionUndo.BASELINE, Arrays.asList(a, b)));
        assertNull(store.info("s2", SessionUndo.BASELINE, Arrays.asList(a, b)));
    }

    @Test
    public void aSlotWithAFileOutsideTheExpectedFilesIsEmpty() throws Exception {
        Files.write(a, bytes("A0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        Path elsewhere = a.getParent().resolveSibling("t").resolve("greet.json");
        assertNull(store.info("s1", "scenario-greet", Arrays.asList(elsewhere, b)));
        try {
            store.undo("s1", "scenario-greet", Arrays.asList(elsewhere, b));
            fail("NotFound expected");
        } catch (SessionData.NotFound e) {
            assertEquals("undo: no change to take back", e.getMessage());
        }
        assertArrayEquals(bytes("A1"), Files.readAllBytes(a));
        // a path with "." parts is the same file
        assertNotNull(store.info("s1", "scenario-greet", Arrays.asList(a.getParent().resolve(".").resolve("greet.json"), b)));
    }

    @Test
    public void forgetDeletesTheStoreOfASessionOnly() throws Exception {
        Files.write(a, bytes("A0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        SessionUndo.Pending p = store.begin("s2", "scenario-greet", "edit", "saved", Arrays.asList(a, b));
        p.commit();
        store.forget("s1");
        assertFalse(Files.exists(home.resolve("undo").resolve("s1")));
        assertNotNull(store.info("s2", "scenario-greet", Arrays.asList(a, b)));
        store.forget("..");
        assertTrue(Files.isDirectory(home.resolve("undo")));
    }

    @Test
    public void aSlotOutsideTheStoreIsRefused() throws Exception {
        List<Path> none = Arrays.asList(a);
        try {
            store.begin("..", "x", "edit", "x", none);
            fail("IllegalArgumentException expected");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void aFailedSecondWriteOfAnUndoChangesNoFileAndKeepsTheSlot() throws Exception {
        Files.write(a, bytes("A0"));
        Files.write(b, bytes("B0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        Path block = Files.createDirectory(b.resolveSibling(b.getFileName() + ".tmp"));
        try {
            store.undo("s1", "scenario-greet", Arrays.asList(a, b));
            fail("IOException expected");
        } catch (IOException expected) {
            // ok
        }
        assertArrayEquals(bytes("A1"), Files.readAllBytes(a));
        assertArrayEquals(bytes("B1"), Files.readAllBytes(b));
        assertFalse(Files.exists(a.resolveSibling(a.getFileName() + ".tmp")));
        assertTrue(store.info("s1", "scenario-greet", Arrays.asList(a, b)).can);
        Files.delete(block);
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
        assertArrayEquals(bytes("B0"), Files.readAllBytes(b));
    }

    @Test
    public void aCommitThatCannotMoveTheNewSlotKeepsTheOldSlot() throws Exception {
        Files.write(a, bytes("A0"));
        Files.write(b, bytes("B0"));
        change("scenario-greet", bytes("A1"), bytes("B1"));
        SessionUndo failing = new SessionUndo(home) {
            @Override
            void move(Path from, Path to) throws IOException {
                if (from.getFileName().toString().endsWith(".new")) throw new IOException("no move");
                super.move(from, to);
            }
        };
        SessionUndo.Pending p = failing.begin("s1", "scenario-greet", "approve", "x", Arrays.asList(a, b));
        Files.write(a, bytes("A2"));
        try {
            p.commit();
            fail("IOException expected");
        } catch (IOException expected) {
            // ok
        }
        p.rollback();
        assertTrue(store.info("s1", "scenario-greet", Arrays.asList(a, b)).can);
        assertEquals("edit", store.info("s1", "scenario-greet", Arrays.asList(a, b)).what);
        store.undo("s1", "scenario-greet", Arrays.asList(a, b));
        assertArrayEquals(bytes("A0"), Files.readAllBytes(a));
    }
}
