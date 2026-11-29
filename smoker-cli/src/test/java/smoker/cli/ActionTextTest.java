package smoker.cli;

import org.junit.Test;
import smoker.core.model.Action;
import smoker.core.model.Locator;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

/** The readable action line (WP-10, R-53). */
public class ActionTextTest {

    private static Locator named(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    @Test
    public void click() {
        assertEquals("CLICK #demo.greet", ActionText.of(Action.click(named("demo.greet"))));
    }

    @Test
    public void setText() {
        assertEquals("SET_TEXT #demo.name = \"Kerem\"", ActionText.of(Action.setText(named("demo.name"), "Kerem")));
    }

    @Test
    public void select() {
        Action a = new Action();
        a.type = Action.Type.SELECT;
        a.locator = named("demo.lang");
        a.value = "2";
        assertEquals("SELECT #demo.lang = 2", ActionText.of(a));
    }

    @Test
    public void setCell() {
        assertEquals("SET_CELL #orders.table [2, qty] = \"5\"",
                ActionText.of(Action.setCell(named("orders.table"), 2, "qty", "5")));
    }

    @Test
    public void waitFor() {
        assertEquals("WAIT_FOR #demo.status text ~ \"done\"",
                ActionText.of(Action.waitFor(named("demo.status"), "text", "done", null)));
    }

    @Test
    public void key() {
        assertEquals("KEY ENTER", ActionText.of(Action.key("ENTER", 0)));
    }

    @Test
    public void doubleAndRightClick() {
        Action a = Action.click(named("demo.table"));
        a.count = 2;
        assertEquals("CLICK #demo.table (double)", ActionText.of(a));
        a.count = null;
        a.button = 3;
        assertEquals("CLICK #demo.table (right)", ActionText.of(a));
    }

    @Test
    public void treePathAndCell() {
        assertEquals("SELECT #demo.tree > a > b", ActionText.of(Action.select(named("demo.tree"), Arrays.asList("a", "b"))));
        Action a = Action.click(named("demo.table"));
        a.row = 1;
        a.column = "name";
        assertEquals("CLICK #demo.table [1, name]", ActionText.of(a));
    }

    @Test
    public void locatorWithoutNameShowsAsJson() {
        Locator l = new Locator();
        l.className = "JButton";
        l.text = "OK";
        assertEquals("CLICK {\"className\": \"JButton\", \"text\": \"OK\"}", ActionText.of(Action.click(l)));
    }

    @Test
    public void actionWithoutLocatorOrValue() {
        Action a = new Action();
        a.type = Action.Type.WAIT;
        a.value = "500";
        assertEquals("WAIT 500", ActionText.of(a));
        assertEquals("", ActionText.of(null));
    }
}
