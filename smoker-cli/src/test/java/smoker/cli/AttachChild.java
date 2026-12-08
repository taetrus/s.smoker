package smoker.cli;

/** A JVM for the attach tests: it sleeps and ends itself after 60 s. */
public final class AttachChild {
    private AttachChild() {}

    public static void main(String[] args) throws Exception {
        System.out.println("up");
        Thread.sleep(60000);
    }
}
