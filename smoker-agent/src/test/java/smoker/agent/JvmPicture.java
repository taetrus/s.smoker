package smoker.agent;

import java.awt.Toolkit;
import java.awt.event.AWTEventListenerProxy;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * What the agent installs in a JVM, as a value (WP-15, R-85): the console streams, the default uncaught-exception
 * handler, the AWT property, the AWT listeners, the handlers of the JUL root logger and the threads named
 * {@code smoker-}. Key event dispatchers and shutdown hooks cannot be read: a test checks them on their own.
 */
final class JvmPicture {

    private final PrintStream out = System.out;
    private final PrintStream err = System.err;
    private final Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
    private final String awtProperty = System.getProperty("sun.awt.exception.handler");
    private final List<String> awtNames = names(Toolkit.getDefaultToolkit().getAWTEventListeners());
    private final Set<Object> awtListeners = identity(Toolkit.getDefaultToolkit().getAWTEventListeners());
    private final Set<Object> julHandlers = identity(Logger.getLogger("").getHandlers());
    private final List<String> threads = smokerThreads();

    static JvmPicture take() {
        return new JvmPicture();
    }

    private static Set<Object> identity(Object[] items) {
        Set<Object> set = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        for (Object o : items) set.add(unwrap(o));
        return set;
    }

    /** The toolkit gives a new proxy at each call: compare the listener inside. */
    private static Object unwrap(Object o) {
        return o instanceof AWTEventListenerProxy ? ((AWTEventListenerProxy) o).getListener() : o;
    }

    private static List<String> names(Object[] items) {
        List<String> out = new ArrayList<String>();
        for (Object o : items) out.add(unwrap(o).getClass().getName());
        Collections.sort(out);
        return out;
    }

    private static List<String> smokerThreads() {
        List<String> names = new ArrayList<String>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.isAlive() && t.getName().startsWith("smoker-")) names.add(t.getName());
        }
        Collections.sort(names);
        return names;
    }

    /** The empty text when the pictures are equal, else one line for each difference. */
    String diff(JvmPicture other) {
        StringBuilder sb = new StringBuilder();
        if (out != other.out) sb.append("System.out differs\n");
        if (err != other.err) sb.append("System.err differs\n");
        if (handler != other.handler) sb.append("default uncaught handler: ").append(handler).append(" -> ")
                .append(other.handler).append('\n');
        if (awtProperty == null ? other.awtProperty != null : !awtProperty.equals(other.awtProperty)) {
            sb.append("sun.awt.exception.handler: ").append(awtProperty).append(" -> ").append(other.awtProperty).append('\n');
        }
        if (!awtListeners.equals(other.awtListeners)) {
            sb.append("AWT listeners: ").append(awtListeners.size()).append(" -> ").append(other.awtListeners.size())
                    .append(' ').append(awtNames).append(" -> ").append(other.awtNames).append('\n');
        }
        if (!julHandlers.equals(other.julHandlers)) {
            sb.append("JUL root handlers: ").append(julHandlers.size()).append(" -> ").append(other.julHandlers.size()).append('\n');
        }
        if (!threads.equals(other.threads)) sb.append("smoker threads: ").append(threads).append(" -> ").append(other.threads).append('\n');
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof JvmPicture && diff((JvmPicture) o).isEmpty();
    }

    @Override
    public int hashCode() {
        return threads.hashCode();
    }
}
