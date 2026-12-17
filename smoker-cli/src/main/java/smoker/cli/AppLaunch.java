package smoker.cli;

import smoker.core.proc.Processes;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** The start of the application with the agent option: the words of the command, the start lines and the wait with the time limit. */
final class AppLaunch {

    private AppLaunch() {
    }

    /**
     * The words of the application command with the agent option at {@code {agent}}, else after the first word.
     * The text after the jar is ASCII (R-86, see {@link AgentCall#argument}).
     */
    static List<String> appCommand(String appCmd, Path agentJar, Path configFile) {
        String javaagent = "-javaagent:" + agentJar + "=" + AgentCall.argument(configFile);
        List<String> cmd = new ArrayList<String>(Processes.split(appCmd));
        int at = cmd.indexOf("{agent}");
        if (at >= 0) cmd.set(at, javaagent);
        else cmd.add(1, javaagent);
        return cmd;
    }

    /** The T-2 lines for the words of the user, then the line {@code    $ <command>} (R-87). The agent word is never tested here. */
    static List<String> startLines(String appCmd, Path agentJar, Path configFile, Charset cp) {
        List<String> words = new ArrayList<String>();
        for (String w : Processes.split(appCmd)) if (!"{agent}".equals(w)) words.add(w);
        List<String> lines = new ArrayList<String>(cp == null ? new ArrayList<String>() : CodePage.commandWarnings("app", words, cp, CodePage.pcName(cp)));
        lines.add("   $ " + join(appCommand(appCmd, agentJar, configFile)));
        return lines;
    }

    /** Starts the application with the agent option. Its output goes to {@code outputLog}. */
    static Process start(String appCmd, Path agentJar, Path configFile, Path workDir, Path outputLog)
            throws IOException {
        return start(appCmd, agentJar, configFile, workDir, outputLog, false);
    }

    /**
     * As above. With {@code noInput} the input of the application is the null device ({@code NUL} on Windows, {@code /dev/null} else):
     * an application that stays up (WP-15) has no console of the tool.
     */
    static Process start(String appCmd, Path agentJar, Path configFile, Path workDir, Path outputLog, boolean noInput)
            throws IOException {
        for (String line : startLines(appCmd, agentJar, configFile, CodePage.ofThisPc())) System.out.println(line);
        List<String> cmd = appCommand(appCmd, agentJar, configFile);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (workDir != null) pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(outputLog.toFile());
        if (noInput) pb.redirectInput(new File(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows") ? "NUL" : "/dev/null"));
        return pb.start();
    }

    /** @return exit code, or -999 if killed on timeout. */
    static int launch(String appCmd, Path agentJar, Path configFile, Path workDir, Path outputLog, long budgetMs)
            throws IOException, InterruptedException {
        Process p = start(appCmd, agentJar, configFile, workDir, outputLog);
        if (budgetMs == Long.MAX_VALUE) return p.waitFor();
        if (!p.waitFor(budgetMs, TimeUnit.MILLISECONDS)) {
            Processes.stopTree(p);   // the children too, as SuiteRunner.watch (F-51)
            p.waitFor(10, TimeUnit.SECONDS);
            return -999;
        }
        return p.exitValue();
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) sb.append(s.contains(" ") ? "\"" + s + "\"" : s).append(' ');
        return sb.toString().trim();
    }
}
