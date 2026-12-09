package smoker.cli;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.time.Instant;

/**
 * Process ids with their start time (WP-15, R-81). A process id can name another process later (Windows gives an id again), so a stop of
 * a process of the record needs the start time too. {@code ProcessHandle} is not in the API of {@code --release 8}: each call is reflective.
 * On a Java 8 tool JVM the start time is not known; the functions answer null or false (the commands {@code app} are refused there).
 */
final class ProcessIds {

    private static final String HANDLE = "java.lang.ProcessHandle";

    private ProcessIds() {}

    /** True when this Java has {@code ProcessHandle} (Java 9 or later). */
    static boolean available() {
        try {
            Class.forName(HANDLE);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** The id of the process, or -1 when this Java cannot tell (Java 8). */
    static long pid(Process p) {
        try {
            return ((Number) Process.class.getMethod("pid").invoke(p)).longValue();
        } catch (Exception e) {
            return -1;
        }
    }

    /** The id of this JVM. */
    static long ownPid() {
        try {
            Class<?> h = Class.forName(HANDLE);
            Object cur = h.getMethod("current").invoke(null);
            return ((Number) h.getMethod("pid").invoke(cur)).longValue();
        } catch (Exception e) {
            String name = ManagementFactory.getRuntimeMXBean().getName();
            int at = name.indexOf('@');
            try {
                return Long.parseLong(at > 0 ? name.substring(0, at) : name);
            } catch (NumberFormatException x) {
                return -1;
            }
        }
    }

    /**
     * True when {@code pid} is {@code root} or a descendant of {@code root}: the chain of parents of {@code pid} reaches {@code root}.
     * False when {@code pid} lives no more, when this Java cannot tell, or when {@code root} is not in the chain.
     */
    static boolean selfOrDescendant(long root, long pid) {
        if (root <= 0 || pid <= 0) return false;
        try {
            Object cur = handle(pid);
            Class<?> h = Class.forName(HANDLE);
            Class<?> optional = Class.forName("java.util.Optional");
            Method parent = h.getMethod("parent");
            Method pidOf = h.getMethod("pid");
            for (int depth = 0; cur != null && depth < 256; depth++) {
                if (((Number) pidOf.invoke(cur)).longValue() == root) return true;
                Object opt = parent.invoke(cur);
                cur = ((Boolean) optional.getMethod("isPresent").invoke(opt)) ? optional.getMethod("get").invoke(opt) : null;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** The start time of the process as an ISO-8601 instant, or null when no such process lives or its start time is not known. */
    static String started(long pid) {
        try {
            Object handle = handle(pid);
            if (handle == null) return null;
            Class<?> h = Class.forName(HANDLE);
            Object info = h.getMethod("info").invoke(handle);
            Object opt = Class.forName(HANDLE + "$Info").getMethod("startInstant").invoke(info);
            Class<?> optional = Class.forName("java.util.Optional");
            if (!((Boolean) optional.getMethod("isPresent").invoke(opt))) return null;
            return String.valueOf(optional.getMethod("get").invoke(opt));
        } catch (Exception e) {
            return null;
        }
    }

    /** Stops the process and its descendants only when its start time equals {@code started}. True when the stop was sent. */
    static boolean stopTreeIfSame(long pid, String started) {
        Instant expected = instant(started);
        Instant s = instant(started(pid));
        if (expected == null || s == null || !s.equals(expected)) return false;
        return kill(pid);
    }

    /** The destroy of a process tree. The seam of the tests: no test destroys a process that it did not start. */
    interface Destroyer {
        /** Destroys the process and its descendants. True when the destroy was sent. */
        boolean destroy(long pid);
    }

    /** The real destroy by default. A test replaces it with a recording seam. */
    static volatile Destroyer destroyer = new Destroyer() {
        public boolean destroy(long pid) {
            return destroyTree(pid);
        }
    };

    private static Instant instant(String text) {
        if (text == null) return null;
        try {
            return Instant.parse(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Object handle(long pid) throws Exception {
        Class<?> h = Class.forName(HANDLE);
        Object opt = h.getMethod("of", long.class).invoke(null, pid);
        Class<?> optional = Class.forName("java.util.Optional");
        return ((Boolean) optional.getMethod("isPresent").invoke(opt)) ? optional.getMethod("get").invoke(opt) : null;
    }

    /**
     * Why a stop of the process is not allowed, or null when it is allowed: pid 1 and lower, this JVM and each ancestor of this JVM,
     * and a process of another user. The descendants of pid 1 ({@code launchd}, {@code init}) are all the processes of the user, and an
     * ancestor has this JVM as a descendant. A pure test: it stops nothing.
     */
    static String refusal(long pid) {
        if (pid <= 1) return "pid " + pid + " is a system process";
        if (selfOrAncestor(pid)) return "pid " + pid + " is this JVM or an ancestor of it";
        if (ownedByAnotherUser(pid)) return "pid " + pid + " belongs to another user";
        return null;
    }

    /** Stops the process and all its descendants through the seam, after {@link #refusal} gave null. */
    private static boolean kill(long pid) {
        if (refusal(pid) != null) return false;
        return destroyer.destroy(pid);
    }

    private static boolean destroyTree(long pid) {
        try {
            Object handle = handle(pid);
            if (handle == null) return false;
            Class<?> h = Class.forName(HANDLE);
            Method destroy = h.getMethod("destroyForcibly");
            Object stream = h.getMethod("descendants").invoke(handle);
            Object[] all = (Object[]) Class.forName("java.util.stream.Stream").getMethod("toArray").invoke(stream);
            for (Object d : all) destroy.invoke(d);
            destroy.invoke(handle);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** True when both users are known and differ: the root of a stop belongs to another user (final review I-1). Else false. */
    static boolean ownedByAnotherUser(long pid) {
        try {
            Object handle = handle(pid);
            return handle != null && ownedByAnotherUser(handle);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean ownedByAnotherUser(Object handle) {
        try {
            String other = userOf(handle);
            Class<?> h = Class.forName(HANDLE);
            String own = userOf(h.getMethod("current").invoke(null));
            return other != null && own != null && !other.equals(own);
        } catch (Exception e) {
            return false; // not known (for example Java 8): the other guards stay
        }
    }

    private static String userOf(Object handle) throws Exception {
        Class<?> h = Class.forName(HANDLE);
        Object info = h.getMethod("info").invoke(handle);
        Object opt = Class.forName(HANDLE + "$Info").getMethod("user").invoke(info);
        Class<?> optional = Class.forName("java.util.Optional");
        return ((Boolean) optional.getMethod("isPresent").invoke(opt)) ? String.valueOf(optional.getMethod("get").invoke(opt)) : null;
    }

    /** True when the process is this JVM or an ancestor of it. True also when this Java cannot tell: then no stop is safe. */
    static boolean selfOrAncestor(long pid) {
        try {
            Class<?> h = Class.forName(HANDLE);
            Class<?> optional = Class.forName("java.util.Optional");
            Method parent = h.getMethod("parent");
            Method pidOf = h.getMethod("pid");
            Object cur = h.getMethod("current").invoke(null);
            while (cur != null) {
                if (((Number) pidOf.invoke(cur)).longValue() == pid) return true;
                Object opt = parent.invoke(cur);
                cur = ((Boolean) optional.getMethod("isPresent").invoke(opt)) ? optional.getMethod("get").invoke(opt) : null;
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }
}
