package dev.pixelfire.movable.craft;

/** Main-thread work that can be spread over several ticks. */
interface Job {
    /** Works until finished or until {@link System#nanoTime()} passes the deadline. Returns true when finished. */
    boolean step(long deadline);

    /** Called instead of any further step after one threw. Must leave nothing half done. */
    void failed(RuntimeException error);

    static boolean outOfTime(long deadline) {
        return System.nanoTime() - deadline >= 0;
    }
}
