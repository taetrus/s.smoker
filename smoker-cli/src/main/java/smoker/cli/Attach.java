package smoker.cli;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * The attach API of the JDK (module {@code jdk.attach}), called through reflection: the package
 * {@code com.sun.tools.attach} is not in the API of {@code --release 8} (WP-15, R-80).
 * Each error text is for the user and has no class name.
 */
final class Attach {

    private static final String VM = "com.sun.tools.attach.VirtualMachine";
    static final String NO_ANSWER = "Failed to load agent library: 0";
    static final int NAME_MAX = 200;
    static final int LIST_MAX = 100;

    private Attach() {}

    /** A JVM of this user. */
    static final class Vm {
        final long pid;
        final String name;

        Vm(long pid, String name) {
            this.pid = pid;
            this.name = name;
        }
    }

    interface Attacher {
        /** Each JVM of this user. */
        List<Vm> list() throws IOException;

        /** The system properties of the JVM. */
        Properties properties(long pid) throws IOException;

        /** Loads the agent; always detaches. */
        void load(long pid, Path agentJar, String argument) throws IOException;
    }

    /** The JVM answered {@code Failed to load agent library: 0}: the agent may still have answered (spec 3.1). */
    static final class NoAnswerCode extends IOException {
        private static final long serialVersionUID = 1L;

        NoAnswerCode() {
            super(NO_ANSWER);
        }
    }

    /** True when the Java of the tool has the module {@code jdk.attach}. */
    static boolean available() {
        try {
            Class.forName(VM);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    static Attacher jdk() {
        return new Reflective();
    }

    /** The text of the cause of a reflection error, without a class name. */
    private static IOException unwrap(Throwable t, String fallback) {
        Throwable c = t;
        if (c instanceof InvocationTargetException && c.getCause() != null) c = c.getCause();
        String m = c.getMessage();
        if (m == null || m.trim().isEmpty()) m = fallback;
        return new IOException(m);
    }

    private static final class Reflective implements Attacher {

        public List<Vm> list() throws IOException {
            try {
                Class<?> vm = Class.forName(VM);
                List<?> all = (List<?>) vm.getMethod("list").invoke(null);
                List<Vm> out = new ArrayList<Vm>();
                for (Object d : all) {
                    if (out.size() >= LIST_MAX) break;
                    String id = String.valueOf(d.getClass().getMethod("id").invoke(d));
                    String name = String.valueOf(d.getClass().getMethod("displayName").invoke(d));
                    if (name.length() > NAME_MAX) name = name.substring(0, NAME_MAX);
                    try {
                        out.add(new Vm(Long.parseLong(id), name));
                    } catch (NumberFormatException e) {
                        // not a process id: skipped
                    }
                }
                return out;
            } catch (ClassNotFoundException e) {
                throw new IOException("this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)");
            } catch (Exception e) {
                throw unwrap(e, "cannot list the Java processes");
            }
        }

        public Properties properties(long pid) throws IOException {
            Object vm = attach(pid);
            try {
                return (Properties) vmClass().getMethod("getSystemProperties").invoke(vm);
            } catch (Exception e) {
                throw unwrap(e, "cannot read the properties of the process " + pid);
            } finally {
                detach(vm);
            }
        }

        public void load(long pid, Path agentJar, String argument) throws IOException {
            Object vm = attach(pid);
            try {
                Method m = vmClass().getMethod("loadAgent", String.class, String.class);
                m.invoke(vm, agentJar.toAbsolutePath().toString(), argument);
            } catch (InvocationTargetException e) {
                Throwable c = e.getCause() == null ? e : e.getCause();
                if (NO_ANSWER.equals(c.getMessage())
                        && c.getClass().getName().equals("com.sun.tools.attach.AgentLoadException")) {
                    throw new NoAnswerCode();
                }
                throw unwrap(e, "cannot load the agent into the process " + pid);
            } catch (Exception e) {
                throw unwrap(e, "cannot load the agent into the process " + pid);
            } finally {
                detach(vm);
            }
        }

        /** The exported class: the runtime class of a VM is in a package that the module does not export. */
        private static Class<?> vmClass() throws ClassNotFoundException {
            return Class.forName(VM);
        }

        private Object attach(long pid) throws IOException {
            try {
                Class<?> vm = Class.forName(VM);
                return vm.getMethod("attach", String.class).invoke(null, Long.toString(pid));
            } catch (ClassNotFoundException e) {
                throw new IOException("this function needs a JDK as the Java of the tool, not a JRE (module jdk.attach)");
            } catch (Exception e) {
                throw unwrap(e, "cannot attach to the process " + pid);
            }
        }

        private static void detach(Object vm) {
            try {
                vmClass().getMethod("detach").invoke(vm);
            } catch (Exception e) {
                // the process may have ended
            }
        }
    }
}
