package smoker.cli;

import smoker.core.io.Json;
import smoker.core.model.Action;
import smoker.core.model.Locator;

/**
 * The readable line of a scenario action for the web UI (WP-10, R-53). It is pure text from the fields of the action.
 * Examples: {@code CLICK #demo.greet}, {@code SET_CELL #orders.table [2, qty] = "5"}, {@code KEY ENTER}.
 */
final class ActionText {

    private ActionText() {
    }

    /** The line of the action. A null action gives an empty text. */
    static String of(Action a) {
        if (a == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(a.type == null ? "?" : a.type.name());
        if (a.locator != null) sb.append(' ').append(locator(a.locator));
        if (a.type == Action.Type.WAIT_FOR) {
            return sb.append(' ').append(a.attribute == null ? "" : a.attribute)
                    .append(" ~ \"").append(a.matches == null ? "" : a.matches).append('"').toString();
        }
        if (a.path != null) {
            for (String p : a.path) sb.append(" > ").append(p);
        }
        if (a.row != null || a.column != null) {
            sb.append(" [").append(a.row == null ? "header" : a.row.toString());
            if (a.column != null) sb.append(", ").append(a.column);
            sb.append(']');
        }
        if (a.type == Action.Type.CLICK) {
            if (a.clickCount() > 1) sb.append(" (double)");
            if (a.mouseButton() == 3) sb.append(" (right)");
        }
        if (a.value != null) {
            if (a.type == Action.Type.SET_TEXT || a.type == Action.Type.SET_CELL) sb.append(" = \"").append(a.value).append('"');
            else if (a.type == Action.Type.SELECT) sb.append(" = ").append(a.value);
            else sb.append(' ').append(a.value);
        }
        return sb.toString();
    }

    /** {@code #name} for a named locator, else the JSON of the locator on one line. */
    private static String locator(Locator l) {
        if (l.isNamed()) return l.toString();
        String json = Json.toString(l).replaceAll("\\n\\s*", " ");
        return json.startsWith("{ ") && json.endsWith(" }") ? "{" + json.substring(2, json.length() - 2) + "}" : json;
    }
}
