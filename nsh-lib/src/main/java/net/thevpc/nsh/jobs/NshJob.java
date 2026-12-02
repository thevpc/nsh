package net.thevpc.nsh.jobs;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A background command tracked by the shell.
 *
 * @author thevpc
 */
public class NshJob {

    public enum Status {
        RUNNING,
        DONE,
        FAILED,
        KILLED
    }

    private final int id;
    private final String command;
    private final Thread thread;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile Status status = Status.RUNNING;
    private volatile int exitCode;
    private volatile Process process;
    private final long startTime = System.currentTimeMillis();
    private volatile long endTime;

    NshJob(int id, String command, Thread thread) {
        this.id = id;
        this.command = command;
        this.thread = thread;
    }

    public int getId() {
        return id;
    }

    public String getCommand() {
        return command;
    }

    public Status getStatus() {
        return status;
    }

    public int getExitCode() {
        return exitCode;
    }

    public long getStartTime() {
        return startTime;
    }

    public long getEndTime() {
        return endTime;
    }

    public boolean isDone() {
        return status != Status.RUNNING;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public Thread getThread() {
        return thread;
    }

    public void attachProcess(Process process) {
        this.process = process;
    }

    public void cancel() {
        cancelled.set(true);
        Process p = process;
        if (p != null) {
            p.destroy();
        } else {
            thread.interrupt();
        }
    }

    void finish(Status status, int exitCode) {
        this.status = status;
        this.exitCode = exitCode;
        this.endTime = System.currentTimeMillis();
    }

    public void waitFor() throws InterruptedException {
        thread.join();
    }

    @Override
    public String toString() {
        return "[" + id + "] " + status + " " + command;
    }
}
