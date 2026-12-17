package smoker.cli;

import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.PrintStream;
import java.nio.file.Path;

/**
 * The take of the machine lock for a command (WP-14, R-73, R-74; WP-15): {@link MachineLock#take} and the texts of a
 * refusal with the prefix of the command. The caller releases the lock with {@link Closeable#close} when its work ends.
 */
final class MachineLockTake {

    private MachineLockTake() {
    }

    /**
     * Takes the machine lock. Null when it failed: the text is written to {@code err} and the exit code is in {@code code[0]}
     * ({@link RunSuiteCommand#EXIT_BUSY} when the machine is busy, else 2).
     *
     * @param command the name of the command for the texts and for {@link MachineLock#take} ({@code run}, {@code record}, {@code app})
     * @param heldText true to add {@link RunningApp#HELD_TEXT} when a held lock without a record makes the machine busy
     * @throws InterruptedIOException when the wait was interrupted
     */
    static Closeable take(Path home, long waitS, MachineLock.Waiter info, PrintStream err, MachineLock.Use use, Path session,
            RunningApp.CleanUp cleanUp, String command, boolean heldText, int[] code) throws InterruptedIOException {
        try {
            return MachineLock.take(home, waitS, info, err, use, session, cleanUp, command);
        } catch (MachineLock.Busy e) {
            err.println(command + ": " + e.getMessage());
            if (heldText && e instanceof MachineLock.AppBusy && RunningApp.NO_RECORD.equals(((MachineLock.AppBusy) e).session)) {
                err.println(RunningApp.HELD_TEXT);
            }
            code[0] = RunSuiteCommand.EXIT_BUSY;
        } catch (MachineLock.NoRunningApp e) {
            err.println(command + ": " + e.getMessage());
            code[0] = 2;
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            err.println(command + ": cannot take the machine lock in " + home + ": " + CommandOptions.reason(e));
            code[0] = 2;
        }
        return null;
    }
}
