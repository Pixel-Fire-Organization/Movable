package dev.pixelfire.movable.craft;

import java.util.ArrayDeque;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Shares one time budget per tick between all jobs, taking them in turn. */
final class WorkQueue {
    private static final long SLICE_NANOS = 500_000;

    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private final Logger log;

    WorkQueue(Logger log) {
        this.log = log;
    }

    void add(Job job) {
        jobs.add(job);
    }

    void run(long budgetNanos) {
        long end = System.nanoTime() + budgetNanos;
        int remaining = jobs.size();
        while (!jobs.isEmpty() && !Job.outOfTime(end)) {
            Job job = jobs.poll();
            boolean alone = jobs.isEmpty();
            if (!step(job, alone ? end : Math.min(end, System.nanoTime() + SLICE_NANOS))) {
                jobs.add(job);
            }
            // A job may be waiting for the next tick rather than out of time. Do not spin on it.
            if (--remaining <= 0 && alone) {
                break;
            }
        }
    }

    /** Runs one job to its end, however long it takes. */
    void finish(Job job) {
        jobs.remove(job);
        while (!step(job, System.nanoTime() + 1_000_000_000L)) {
            Thread.onSpinWait();
        }
    }

    int size() {
        return jobs.size();
    }

    private boolean step(Job job, long deadline) {
        try {
            return job.step(deadline);
        } catch (RuntimeException e) {
            log.log(Level.SEVERE, "A craft job failed", e);
            job.failed(e);
            return true;
        }
    }
}
