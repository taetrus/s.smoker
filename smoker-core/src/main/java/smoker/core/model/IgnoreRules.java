package smoker.core.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** Mask rules for dynamic content (R-32). */
public class IgnoreRules {
    /** Regexes matched against the node path; matching nodes are skipped entirely. */
    public List<String> paths = new ArrayList<String>();
    /** Attribute names ignored everywhere, e.g. {@code title}, {@code rowCount}. */
    public List<String> attributes = new ArrayList<String>();
    /** Regexes applied to text/title values; a match on both sides is treated as equal (timestamps, counters). */
    public List<String> valuePatterns = new ArrayList<String>();

    /** Attribute names ignored on the nodes whose path matches a rule (F-35, R-78). */
    public List<FieldRule> fields = new ArrayList<FieldRule>();

    /** The attribute names that a snapshot node has and that a rule can name. */
    public static final List<String> KNOWN_ATTRIBUTES = Collections.unmodifiableList(Arrays.asList(
            "type", "text", "title", "visible", "enabled", "selected",
            "rowCount", "itemCount", "selectedIndex", "selectedIndices", "items", "cells"));

    private transient List<Pattern> pathPatterns;
    private transient List<Pattern> fieldPatterns;
    private transient List<List<String>> fieldAttributes;
    private transient List<Pattern> valuePats;

    public boolean ignoresPath(String path) {
        if (pathPatterns == null) {
            pathPatterns = new ArrayList<Pattern>();
            for (String p : paths) pathPatterns.add(Pattern.compile(p));
        }
        for (Pattern p : pathPatterns) if (p.matcher(path).find()) return true;
        return false;
    }

    public boolean ignoresAttribute(String attr) {
        return attributes.contains(attr);
    }

    /** True when the global list has the attribute, or a field rule matches the path and names it. */
    public boolean ignoresAttribute(String path, String attr) {
        if (ignoresAttribute(attr)) return true;
        if (fieldPatterns == null) {
            fieldPatterns = new ArrayList<Pattern>();
            fieldAttributes = new ArrayList<List<String>>();
            if (fields != null) {
                for (FieldRule f : fields) {
                    if (f == null || f.path == null || f.attributes == null) continue;
                    fieldPatterns.add(Pattern.compile(f.path));
                    fieldAttributes.add(f.attributes);
                }
            }
        }
        if (path == null) return false;
        for (int i = 0; i < fieldPatterns.size(); i++) {
            if (fieldAttributes.get(i).contains(attr) && fieldPatterns.get(i).matcher(path).find()) return true;
        }
        return false;
    }

    /** A regex that matches this path and no other path (each special character has a backslash). */
    public static String exactPathRegex(String path) {
        StringBuilder sb = new StringBuilder("^");
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if ("\\^$.|?*+()[]{}".indexOf(c) >= 0) sb.append('\\');
            sb.append(c);
        }
        return sb.append('$').toString();
    }

    public boolean valuesEquivalent(String a, String b) {
        if (a == null || b == null) return false;
        if (valuePats == null) {
            valuePats = new ArrayList<Pattern>();
            for (String p : valuePatterns) valuePats.add(Pattern.compile(p));
        }
        for (Pattern p : valuePats) if (p.matcher(a).find() && p.matcher(b).find()) return true;
        return false;
    }
}
