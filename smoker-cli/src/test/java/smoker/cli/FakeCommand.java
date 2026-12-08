package smoker.cli;

import smoker.core.io.ConfigFile;
import smoker.core.io.Json;
import smoker.core.model.RunResult;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;

/**
 * A command for the tests of the suite runner. Arguments: {@code exit <n>}, {@code sleep <ms>}, {@code touch <file>},
 * {@code sleeptouch <ms> <file>}, {@code results -javaagent:...=config=<file>},
 * {@code touchexit <file> <n>}, {@code stdin}, {@code absent <file>}, {@code play <token>... -javaagent:...=config=<file>} (see {@link #play}).
 */
public final class FakeCommand {

    private FakeCommand() {}

    /** The command line, as text for a suite file, that starts this class in a new JVM. */
    static String line(String... args) {
        StringBuilder sb = new StringBuilder();
        sb.append('"').append(System.getProperty("java.home")).append(File.separator).append("bin")
                .append(File.separator).append("java\" -cp \"").append(System.getProperty("java.class.path"))
                .append("\" ").append(FakeCommand.class.getName());
        for (String a : args) sb.append(" \"").append(a).append('"');
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        String op = args[0];
        if ("stdin".equals(op)) {
            // stdin: reads its input to the end and tells the count of bytes (WP-11: the server gives the child no input)
            int n = 0;
            while (System.in.read() >= 0) n++;
            System.out.println("stdin " + n);
            System.err.println("to stderr");
        } else if ("exit".equals(op)) {
            System.exit(Integer.parseInt(args[1]));
        } else if ("sleep".equals(op)) {
            Thread.sleep(Long.parseLong(args[1]));
        } else if ("sleeptouch".equals(op)) {
            Thread.sleep(Long.parseLong(args[1]));
            Files.write(new File(args[2]).toPath(), new ArrayList<String>());
        } else if ("waitfile".equals(op)) {
            // waitfile <started> <end> <ended>: makes <started>, waits until the file <end> exists or its folder is gone
            // (30 s at most), and makes <ended> as its last action
            Path end = new File(args[2]).toPath();
            Files.write(new File(args[1]).toPath(), new ArrayList<String>());
            try {
                for (int i = 0; i < 600 && Files.notExists(end) && Files.isDirectory(end.getParent()); i++) Thread.sleep(50);
            } finally {
                Files.write(new File(args[3]).toPath(), new ArrayList<String>());
            }
        } else if ("touch".equals(op)) {
            Files.write(new File(args[1]).toPath(), new ArrayList<String>());
        } else if ("append".equals(op)) { // adds one line to the file: a marker that counts the runs
            Files.write(new File(args[1]).toPath(), java.util.Collections.singletonList("x"), java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } else if ("touchexit".equals(op)) {
            Files.write(new File(args[1]).toPath(), new ArrayList<String>());
            System.exit(Integer.parseInt(args[2]));
        } else if ("absent".equals(op)) { // exit code 1 when the file exists
            System.exit(Files.exists(new File(args[1]).toPath()) ? 1 : 0);
        } else if ("results".equals(op)) {
            results(args[1].substring(args[1].indexOf("=config=") + "=config=".length()));
        } else if ("play".equals(op)) {
            String agent = args[args.length - 1];
            play(args, new File(agent.substring(agent.indexOf("=config=") + "=config=".length())).toPath());
        }
    }

    /**
     * As an agent that does what the tokens say: {@code pass:<name>}, {@code fail:<name>} and {@code stopped:<name>} write a
     * final result; {@code begin:<name>} writes the result of a scenario with one closed step and the step s002 in work;
     * {@code startup:<name>} the result of an application that starts; {@code request} makes the stop file; {@code await} waits
     * for it (30 s at most); {@code hang} stays until it is killed (60 s at most, or until the output folder is gone);
     * {@code pause:<ms>} waits; {@code exit:<n>} ends. {@code next} starts the tokens of the next application start.
     */
    private static void play(String[] args, Path cfgFile) throws Exception {
        Map<String, String> cfg = ConfigFile.read(cfgFile);
        Path out = new File(cfg.get("out")).toPath();
        Path stop = cfg.get("stopFile") == null ? null : new File(cfg.get("stopFile")).toPath();
        String file = cfgFile.getFileName().toString(); // agent-<k>.cfg
        int start = Integer.parseInt(file.substring("agent-".length(), file.length() - ".cfg".length()));
        int segment = 1;
        for (int i = 1; i < args.length - 1; i++) {
            if ("next".equals(args[i])) segment++;
            else if (segment == start) token(args[i], out, stop);
        }
    }

    private static void token(String token, Path out, Path stop) throws Exception {
        int colon = token.indexOf(':');
        String op = colon < 0 ? token : token.substring(0, colon);
        String arg = token.substring(colon + 1);
        if ("exit".equals(op)) {
            System.exit(Integer.parseInt(arg));
        } else if ("pause".equals(op)) {
            Thread.sleep(Long.parseLong(arg));
        } else if ("request".equals(op)) {
            Files.write(stop, new ArrayList<String>());
        } else if ("await".equals(op)) {
            for (int i = 0; i < 600 && Files.notExists(stop) && Files.isDirectory(out); i++) Thread.sleep(50);
        } else if ("hang".equals(op)) {
            for (int i = 0; i < 1200 && Files.isDirectory(out); i++) Thread.sleep(50);
        } else {
            RunResult r = new RunResult();
            r.scenarioName = "Scenario " + arg;
            r.startedAt = System.currentTimeMillis();
            if ("startup".equals(op)) {
                r.currentStep = "startup";
            } else {
                r.steps.add(step("startup", RunResult.Status.PASS));
                r.steps.add(step("s001", "fail".equals(op) ? RunResult.Status.FAIL : RunResult.Status.PASS));
                r.steps.get(1).screenshot = "s001.png";
                if ("begin".equals(op)) r.currentStep = "s002";
                else r.finishedAt = r.startedAt + 1;
                if ("fail".equals(op)) r.status = RunResult.Status.FAIL;
                if ("stopped".equals(op)) {
                    r.status = RunResult.Status.ERROR;
                    r.error = "run stopped by the user";
                }
            }
            Files.createDirectories(out.resolve(arg));
            Json.writeAtomic(out.resolve(arg).resolve("run-result.json"), r);
        }
    }

    private static RunResult.StepResult step(String id, RunResult.Status status) {
        RunResult.StepResult s = new RunResult.StepResult();
        s.stepId = id;
        s.status = status;
        return s;
    }

    /**
     * As an agent in a shared JVM: a result for each scenario of the configuration. The first scenario of the start
     * passes, a later one fails (the state of an earlier scenario).
     */
    private static void results(String cfgFile) throws Exception {
        Map<String, String> cfg = ConfigFile.read(new File(cfgFile).toPath());
        Path out = new File(cfg.get("out")).toPath();
        for (int i = 1; cfg.containsKey("scenario." + i); i++) {
            String file = new File(cfg.get("scenario." + i)).getName();
            String name = file.substring(0, file.lastIndexOf('.'));
            RunResult r = new RunResult();
            r.scenarioName = "Scenario " + name;
            r.status = i == 1 ? RunResult.Status.PASS : RunResult.Status.FAIL;
            RunResult.StepResult startup = new RunResult.StepResult();
            startup.stepId = "startup";
            r.steps.add(startup);
            RunResult.StepResult step = new RunResult.StepResult();
            step.stepId = "s001";
            step.status = r.status;
            r.steps.add(step);
            r.startedAt = System.currentTimeMillis();
            r.finishedAt = r.startedAt + 1;
            Files.createDirectories(out.resolve(name));
            Json.write(out.resolve(name).resolve("run-result.json"), r);
        }
    }
}
