package smoker.cli;

import smoker.core.io.ArgCode;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <pre>
 * java -jar smoker-cli.jar run     --agent smoker-agent.jar --app "java -jar app.jar" --scenarios scenarios/ --out out/ [--log app.log] [--screenshots off] [--strict] [--label l]
 *     [--failRegex r] [--allowRegex r] [--logPattern p] [--failLevel L] [--logCharset c]
 *     [--locale en-US] [--timeZone UTC] [--lookAndFeel system] [--windowSize 1280x800]
 * java -jar smoker-cli.jar run     --agent smoker-agent.jar --suite suite.json [--out out/] [--strict] [--timeout s] [--label l] [--build dir]
 * java -jar smoker-cli.jar run     --agent smoker-agent.jar --session session/ [--run-id id] [--strict] [--timeout s] [--label l] [--home h] [--wait s] [--build dir] [--origin text] [--copy-to dir] [--only a,b]   (suite and run folder come from session.json)
 * java -jar smoker-cli.jar record  --agent smoker-agent.jar --app "java -jar app.jar" --scenario scenarios/new.json [--log app.log]
 *     [--logPattern p] [--failLevel L] [--logCharset c] [--locale en-US] [--timeZone UTC] [--lookAndFeel system] [--windowSize 1280x800]
 * java -jar smoker-cli.jar record  --agent smoker-agent.jar --session session/ --scenario key [--new] [--home <folder>] [--build dir] [--running]   (no toolbar; the files go to session/record/)
 * java -jar smoker-cli.jar app     start --session session/ --agent smoker-agent.jar [--build dir] [--home h] | connect ... --pid n | close [--agent smoker-agent.jar] [--home h] | disconnect [--pid n] | restart | list
 * java -jar smoker-cli.jar approve --run out/greet --scenario scenarios/greet.json [--steps s001,s002]
 * java -jar smoker-cli.jar lint    --run out/ [--emit-patch names.patch] [--baseline b.json | --write-baseline b.json]   (--run scenarios/ reads the *.lint.json files of record)
 * java -jar smoker-cli.jar lint    --session session/ [--emit-patch names.patch] [--baseline [b.json] | --write-baseline [b.json]]   (the lint files of the suite and the newest run that has a result)
 * java -jar smoker-cli.jar report  --merge out-jre8/ out-jre21/ --out merged/ [--history h.json] [--run-id id] [--ref ref]   (one page for the job-result.json files)
 * java -jar smoker-cli.jar check-release product/ [more paths]   (exit code 1: the product has the agent option in an .ini file)
 * java -jar smoker-cli.jar ui      [--port 8765] [--no-open] [--home ~/.smoker] [--session session/] [--agent smoker-agent.jar]   (web UI on 127.0.0.1 until Ctrl+C)
 * java -jar smoker-cli.jar --encoded-args &lt;command and arguments, each in the encoded form of ArgCode&gt;   (ASCII form of any command above; the server gives it to its children)
 * </pre>
 * {@code --app} is the full command line; the token {@code {agent}} marks where the -javaagent option goes.
 * Without the token it is inserted right after the first argument (the java executable).
 * For an Equinox product: {@code --app "myapp.exe -vmargs {agent}"} or add the option to eclipse.ini.
 */
public final class Main {

    public static void main(String[] argv) throws Exception {
        try {
            argv = ArgCode.decodeArgs(argv);
        } catch (IllegalArgumentException e) {
            System.err.println(ArgCode.MARK + ": " + e.getMessage());
            System.exit(2);
        }
        try {
            if (argv.length == 0) usage(1);
            if ("report".equals(argv[0])) System.exit(Report.run(Arrays.copyOfRange(argv, 1, argv.length)));
            if ("app".equals(argv[0])) {
                if (argv.length < 2) usage(1);
                Attach.Attacher attacher = Attach.available() ? Attach.jdk() : null;
                System.exit(AppCommand.run(argv[1], parse(Arrays.copyOfRange(argv, 2, argv.length)), attacher, System.out, System.err));
            }
            if ("check-release".equals(argv[0])) {
                System.exit(ReleaseCheck.run(Arrays.copyOfRange(argv, 1, argv.length), System.out, System.err));
            }
            Map<String, String> o = parse(Arrays.copyOfRange(argv, 1, argv.length));
            String cmd = argv[0];
            if ("ui".equals(cmd)) System.exit(UiCommand.run(o));
            int code;
            if ("run".equals(cmd)) code = run(o);
            else if ("record".equals(cmd)) code = RecordCommand.run(o);
            else if ("approve".equals(cmd)) code = ApproveCommand.run(o);
            else if ("lint".equals(cmd)) code = LintCommand.run(o);
            else { usage(1); return; }
            System.exit(code);
        } catch (java.nio.file.InvalidPathException e) {
            System.err.println(e.getInput().replace('\0', '?') + " is not a path." + CodePage.questionMarkHint(e.getInput()));
            System.exit(2);
        } catch (ParseError e) {
            System.err.println(e.getMessage());
            System.exit(2);
        }
    }

    /** The dispatch of {@code run}: {@code --session}, {@code --suite}, else {@code --scenarios}. */
    static int run(Map<String, String> o) throws Exception {
        if (o.containsKey("session")) return RunSuiteCommand.runSession(o);
        if (o.containsKey("running")) {
            System.err.println("run: --running needs --session");
            return 2;
        }
        if (o.containsKey("run-id")) {
            System.err.println("run: --run-id needs --session");
            return 2;
        }
        for (String k : new String[] {"wait", "home", "origin", "copy-to", "only"}) {
            if (o.containsKey(k)) {
                System.err.println("run: --" + k + " needs --session");
                return 2;
            }
        }
        if (o.containsKey("suite")) return RunSuiteCommand.runSuite(o);
        return RunScenariosCommand.run(o);
    }

    /** A word of the command line that is not an option or its value (F-52). */
    static final class ParseError extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        ParseError(String message) {
            super(message);
        }
    }

    /**
     * The options of a command: {@code --name value}, or {@code --name} alone for {@code true}.
     *
     * @throws ParseError for a word that has no option before it
     */
    static Map<String, String> parse(String[] args) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--")) {
                throw new ParseError("unexpected word: " + args[i] + " (each value needs an option --<name> before it)");
            }
            String k = args[i].substring(2);
            if (i + 1 < args.length && !args[i + 1].startsWith("--")) m.put(k, args[++i]);
            else m.put(k, "true");
        }
        return m;
    }

    static void usage(int code) {
        System.err.println(usageText());
        System.exit(code);
    }

    static String usageText() {
        return ("usage:\n"
                + "  run     --agent smoker-agent.jar --app \"<cmd>\" --scenarios <dir|file> --out <dir> [--log <file>] [--screenshots off] [--strict] [--timeout <s>] [--label <text>]\n"
                + "          [--failRegex <r>] [--allowRegex <r>] [--logPattern <p>] [--failLevel <L>] [--logCharset <c>] [--stopTimeoutMs <ms>] [--stopOnFail true|false]\n"
                + "          [--locale <tag>] [--timeZone <id>] [--lookAndFeel <class|system|crossplatform>] [--windowSize <w>x<h>]\n"
                + "  run     --agent smoker-agent.jar --suite <suite.json> [--out <dir>] [--strict] [--timeout <s>] [--label <text>] [--build <folder>]\n"
                + "          (the suite file holds the application, the commands, the log files and the scenarios)\n"
                + "  run     --agent smoker-agent.jar --session <session folder> [--run-id <id>] [--strict] [--timeout <s>] [--label <text>]\n"
                + "          [--home <folder>] [--wait <s>] [--build <folder>] [--origin <text>] [--copy-to <folder>] [--running] [--only <key>,<key>]\n"
                + "          (suite and run folder come from session.json; the tool deletes old folders in runs/ after a run with a result;\n"
                + "          the machine lock is <home>/machine.lock, exit code 3 = the machine is busy)\n"
                + "  record  --agent smoker-agent.jar --app \"<cmd>\" --scenario <file> [--log <file>]\n"
                + "          [--logPattern <p>] [--failLevel <L>] [--logCharset <c>]\n"
                + "          [--locale <tag>] [--timeZone <id>] [--lookAndFeel <class|system|crossplatform>] [--windowSize <w>x<h>]\n"
                + "  record  --agent smoker-agent.jar --session <session folder> --scenario <key> [--new] [--home <folder>] [--build <folder>] [--running]\n"
                + "          (no toolbar: the web UI controls the recorder through <session>/record/; the file stop-request ends it)\n"
                + "  approve --run <out/scenario-dir> --scenario <file> [--steps s001,s002]\n"
                + "  lint    --run <out dir or scenario folder> [--emit-patch <file>]\n"
                + "          [--baseline <file> | --write-baseline <file>]\n"
                + "  lint    --session <session folder> [--emit-patch <file>] [--baseline [<file>] | --write-baseline [<file>]]\n"
                + "          (the lint files of the suite and the newest run that has a result; the baseline file comes from session.json)\n"
                + "  report  --merge <dir> [<dir> ...] --out <dir> [--history <file>] [--run-id <text>] [--ref <text>]\n"
                + "  check-release <path> [<path> ...]   (folder, .ini file or .zip file of a product; exit code 1 when an .ini file has the agent option)\n"
                + "  ui      [--port <n>] [--no-open] [--home <folder>] [--session <session folder>] [--agent smoker-agent.jar]\n"
                + "          (the web UI on 127.0.0.1 until Ctrl+C; the first line on stdout is ui: http://127.0.0.1:<port>/?token=<token>)\n"
                + "  app     start   --session <session folder> --agent smoker-agent.jar [--build <folder>] [--home <folder>]\n"
                + "  app     connect --session <session folder> --agent smoker-agent.jar --pid <n> [--build <folder>] [--home <folder>]\n"
                + "  app     close   [--agent smoker-agent.jar] [--home <folder>]\n"
                + "  app     disconnect [--agent smoker-agent.jar] [--home <folder>] [--pid <n>]\n"
                + "  app     restart [--agent smoker-agent.jar] [--home <folder>]\n"
                + "  app     list    [--home <folder>]\n"
                + "          (the application stays up between jobs; the Java of the tool must be a JDK; exit code 3 = the machine is busy)\n"
                + "  --encoded-args <command and arguments, each argument in the encoded form (%XX for each byte outside U+0020 to U+007E and for %)>\n"
                + "          (the ASCII form of any command above; the ui server gives it to its children)\n"
                + "  <cmd> may contain the token {agent} where -javaagent:... must be placed (default: after the first word).");
    }
}
