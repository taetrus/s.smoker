package smoker.agent;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.border.Border;
import java.awt.GraphicsEnvironment;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The shared red hover border (WP-13, R-64). */
public class PickHighlightTest {

    @Before
    public void display() {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
    }

    @Test
    public void hoverSetsARedBorderAndUnhoverPutsTheOldOneBack() throws Exception {
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                JButton b = new JButton("x");
                Border old = BorderFactory.createEmptyBorder(1, 1, 1, 1);
                b.setBorder(old);
                PickHighlight h = new PickHighlight();
                String t1 = h.hover(b);
                Border red = b.getBorder();
                assertTrue(red != old);
                assertEquals(java.awt.Color.RED, ((javax.swing.border.LineBorder) red).getLineColor());
                assertEquals(t1, h.hover(b));
                assertSame("the same component: no change of border", red, b.getBorder());
                h.unhover();
                assertSame(old, b.getBorder());
                return null;
            }
        });
    }

    @Test
    public void aViewportGetsTheTextAndNoBorder() throws Exception {
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                JScrollPane sp = new JScrollPane(new JLabel("x"));
                JViewport vp = sp.getViewport();
                Border old = vp.getBorder();
                PickHighlight h = new PickHighlight();
                String text = h.hover(vp);
                assertTrue(text, text.endsWith("[JViewport]"));
                assertSame(old, vp.getBorder());
                h.unhover();
                return null;
            }
        });
    }

    @Test
    public void theTextIsThePickerTextOfTheToolbar() throws Exception {
        Quiescence.onEdt(new Callable<Void>() {
            public Void call() {
                JLabel plain = new JLabel("hello");
                JLabel auto = new JLabel("a");
                auto.setName("@x");
                PickHighlight h = new PickHighlight();
                String t = h.hover(plain);
                assertTrue(t, t.contains("unnamed"));
                assertEquals(RecorderToolbar.pickerText(Locators.resolve(plain), "JLabel"), t);
                String a = h.hover(auto);
                assertTrue(a, a.contains("automatic name - needs a real name"));
                h.unhover();
                return null;
            }
        });
    }
}
