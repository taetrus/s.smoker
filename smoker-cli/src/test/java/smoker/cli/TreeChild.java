package smoker.cli;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/**
 * A child process for {@code MainTest} (F-51). {@code parent <file>} starts {@code leaf <file>} and waits 30 s. {@code leaf <file>}
 * appends one byte to the file each 100 ms for 30 s, then ends by itself: a test never has to stop it.
 */
public final class TreeChild {

    private TreeChild() {}

    public static void main(String[] args) throws Exception {
        Path file = Paths.get(args[1]);
        if ("parent".equals(args[0])) {
            String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
            new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), TreeChild.class.getName(), "leaf", file.toString())
                    .inheritIO().start();
            Thread.sleep(30_000);
        } else {
            long end = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < end) {
                Files.write(file, new byte[] {1}, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                Thread.sleep(100);
            }
        }
    }
}
