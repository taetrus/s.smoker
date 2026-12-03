package smoker.agent;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Component;

/**
 * The red hover border of the pick mode, shared by the Swing toolbar and the browser control (WP-13, R-64).
 * It keeps the old border of one component and puts it back. All methods run on the EDT.
 */
final class PickHighlight {

    private JComponent highlighted;
    private Border highlightedBorder;

    /**
     * Puts the red border on {@code deepest} and returns the picker text of its locator. A {@link JViewport} refuses a
     * border ({@code setBorder} throws): it gets the text but no border. The same component again gives the text again
     * and changes no border.
     */
    String hover(Component deepest) {
        if (deepest != highlighted) {
            unhover();
            if (deepest instanceof JComponent && !(deepest instanceof JViewport)) {
                highlighted = (JComponent) deepest;
                highlightedBorder = highlighted.getBorder();
                highlighted.setBorder(BorderFactory.createLineBorder(Color.RED, 2));
            }
        }
        return RecorderToolbar.pickerText(Locators.resolve(deepest), deepest.getClass().getSimpleName());
    }

    /** Puts back the old border. */
    void unhover() {
        if (highlighted != null) {
            highlighted.setBorder(highlightedBorder);
            highlighted = null;
            highlightedBorder = null;
        }
    }
}
