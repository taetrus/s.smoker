package smoker.cli;

import smoker.core.io.ArgCode;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.InputStreamReader;
import java.nio.file.Paths;

/**
 * A child process for {@code SessionRunsTest}. {@code hold <folder>} takes the run lock, prints {@code locked}, waits for a line on
 * stdin and ends. {@code check <folder>} prints the answer of {@code SessionRuns.isRunning}.
 */
public final class LockChild {

    private LockChild() {}

    public static void main(String[] args) throws Exception {
        args = ArgCode.decodeArgs(args);
        if ("hold".equals(args[0])) {
            Closeable lock = SessionRuns.lock(Paths.get(args[1]), 2000);
            System.out.println("locked");
            System.out.flush();
            new BufferedReader(new InputStreamReader(System.in)).readLine();
            lock.close();
        } else if ("holdFile".equals(args[0])) {
            Closeable lock = SessionRuns.lock(Paths.get(args[1]), args[2], 2000);
            System.out.println("locked");
            System.out.flush();
            new BufferedReader(new InputStreamReader(System.in)).readLine();
            lock.close();
        } else if ("check".equals(args[0])) {
            System.out.println("running=" + SessionRuns.isRunning(Paths.get(args[1])));
        }
    }
}
