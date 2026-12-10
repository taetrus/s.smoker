package smoker.core.model;

/** One scenario step: an action (R-30). The golden state is in the golden file (F-06). */
public class Step {
    public String id;
    public String name;
    public Action action;
    /** Optional. A step with a group starts a group; the report shows it as a header row. Replay ignores it. */
    public String group;
    /** True: the replay does not run the step (F-38). Null when off, so a file without a skip gets no {@code skip} key. */
    public Boolean skip;
    /** Optional text that reports and pages show next to the skip (F-38). */
    public String skipReason;

    public Step() {}

    /** True when {@code skip} is true (F-38). */
    public boolean skipped() {
        return Boolean.TRUE.equals(skip);
    }

    public Step(String id, String name, Action action) {
        this.id = id;
        this.name = name;
        this.action = action;
    }
}
