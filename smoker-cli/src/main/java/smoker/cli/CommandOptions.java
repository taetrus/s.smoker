package smoker.cli;

import smoker.core.model.ConditionValues;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static smoker.cli.Main.usage;

/** The option helpers that several commands use: the checks of the options and the agent configuration (F-52, WP-07). */
final class CommandOptions {

    private CommandOptions() {
    }

    /** The options that become keys of the agent configuration ({@link #agentConfig}). */
    private static final java.util.List<String> AGENT_OPTIONS = Arrays.asList("log", "screenshots", "failRegex", "allowRegex",
            "logPattern", "failLevel", "logCharset", "stopTimeoutMs", "stopOnFail", "label", "locale", "timeZone", "lookAndFeel", "windowSize");

    static java.util.Collection<String> withAgentOptions(String... own) {
        List<String> all = new ArrayList<String>(Arrays.asList(own));
        all.addAll(AGENT_OPTIONS);
        return all;
    }

    /** The error text of the first option that the command does not know, or null (F-52). */
    static String unknownOption(Map<String, String> o, String command, java.util.Collection<String> allowed) {
        for (String k : o.keySet()) if (!allowed.contains(k)) return command + ": unknown option --" + k;
        return null;
    }

    /** The error text for a wrong {@code --label}, else null. {@code "true"} is the value of parse() for an option without a value. */
    static String checkLabel(String label) {
        if (label != null && !"true".equals(label) && label.matches("[A-Za-z0-9._-]{1,40}")) return null;
        return "run: --label must have 1 to 40 characters of letters, digits, '.', '_' and '-'";
    }

    /**
     * The error text for a wrong {@code --locale}, {@code --windowSize} or {@code --stopOnFail}, else null (WP-07, R-34). The CLI does not
     * check {@code timeZone} and {@code lookAndFeel}: the JRE of the application can know other IDs and classes.
     */
    static String checkConditions(Map<String, String> o, String command) {
        try {
            if (o.containsKey("locale")) ConditionValues.locale(o.get("locale"));
            if (o.containsKey("windowSize")) ConditionValues.windowSize(o.get("windowSize"));
            if (o.containsKey("stopOnFail")) ConditionValues.flag("stopOnFail", o.get("stopOnFail"));
            return null;
        } catch (IllegalArgumentException e) {
            return command + ": " + e.getMessage();
        }
    }

    /**
     * The agent configuration of one application run: the scenarios, the root folder of the results and the options
     * that pass through. {@code out} null leaves the key {@code out} out. The caller adds {@code mode}.
     */
    static LinkedHashMap<String, String> agentConfig(Map<String, String> o, List<Path> scenarios, Path out) {
        LinkedHashMap<String, String> c = new LinkedHashMap<String, String>();
        if (out != null) c.put("out", out.toString());
        for (int i = 0; i < scenarios.size(); i++) c.put("scenario." + (i + 1), scenarios.get(i).toAbsolutePath().toString());
        if (o.containsKey("log")) {
            String[] files = o.get("log").split(",");
            for (int i = 0; i < files.length; i++) c.put("log." + (i + 1), files[i].trim());
        }
        for (String k : new String[] {"screenshots", "failRegex", "allowRegex", "logPattern", "failLevel", "logCharset",
                "stopTimeoutMs", "stopOnFail", "label", "locale", "timeZone", "lookAndFeel", "windowSize"}) {
            if (o.containsKey(k)) c.put(k, o.get(k));
        }
        return c;
    }

    /** True for a whole number of 0 or more that fits a {@code long}. */
    static boolean isWhole(String text) {
        try {
            return Long.parseLong(text) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static String req(Map<String, String> o, String k) {
        if (!o.containsKey(k)) {
            System.err.println("missing --" + k);
            usage(2);
        }
        return o.get(k);
    }

    static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }

    /**
     * The text of a file error for a user: the file and the reason, without the class name (WP-14 final review M-2). Some
     * {@link java.nio.file.FileSystemException}s have only the file as their message; they get a word for the reason.
     */
    static String reason(IOException e) {
        if (e instanceof java.nio.file.FileSystemException) {
            java.nio.file.FileSystemException f = (java.nio.file.FileSystemException) e;
            String why = f.getReason();
            if (why == null) {
                if (e instanceof java.nio.file.AccessDeniedException) why = "access denied";
                else if (e instanceof java.nio.file.NoSuchFileException) why = "not found";
                else if (e instanceof java.nio.file.FileAlreadyExistsException) why = "already exists";
                else if (e instanceof java.nio.file.NotDirectoryException) why = "not a folder";
                else if (e instanceof java.nio.file.DirectoryNotEmptyException) why = "folder not empty";
            }
            String files = f.getFile() + (f.getOtherFile() != null ? " -> " + f.getOtherFile() : "");
            return why == null ? files : files + ": " + why;
        }
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }
}
