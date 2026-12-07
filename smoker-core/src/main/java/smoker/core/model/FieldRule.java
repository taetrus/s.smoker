package smoker.core.model;

import java.util.ArrayList;
import java.util.List;

/** One ignore rule for named attributes of the nodes whose path matches (F-35, R-78). */
public final class FieldRule {
    /** Regex matched against the node path with {@code find}. */
    public String path;
    /** Attribute names ignored on the matching nodes, e.g. {@code text}. */
    public List<String> attributes = new ArrayList<String>();
}
