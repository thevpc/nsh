package net.thevpc.nsh.jobs;

import net.thevpc.nsh.err.NshQuitException;
import net.thevpc.nsh.eval.NshContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Default in-process job manager.
 *
 * @author thevpc
 */
public class DefaultNshJobManager implements NshJobManager {

    private static final ThreadLocal<NshJob> CURRENT_JOB = new ThreadLocal<>();

    private final AtomicInteger sequence = new AtomicInteger();
    private final List<NshJob> jobs = new ArrayList<>();

    @Override
    public NshJob start(final String command, final NshContext context, final Runnable body) {
        final int id = sequence.incrementAndGet();
        final NshJob[] holder = new NshJob[1];
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                NshJob job = holder[0];
                CURRENT_JOB.set(job);
                int code = 0;
                NshJob.Status status = NshJob.Status.DONE;
                try {
                    body.run();
                } catch (NshQuitException e) {
                    code = e.exitCode();
                } catch (Throwable e) {
                    code = context == null ? 1 : context.nsh().getErrorHandler().errorToCode(e);
                    status = NshJob.Status.FAILED;
                } finally {
                    if (job.isCancelled()) {
                        status = NshJob.Status.KILLED;
                    }
                    job.finish(status, code);
                    CURRENT_JOB.remove();
                }
            }
        }, "nsh-job-" + id);
        NshJob job = new NshJob(id, command, thread);
        holder[0] = job;
        synchronized (jobs) {
            jobs.add(job);
        }
        thread.setDaemon(true);
        thread.start();
        return job;
    }

    @Override
    public List<NshJob> getAll() {
        synchronized (jobs) {
            return Collections.unmodifiableList(new ArrayList<>(jobs));
        }
    }

    @Override
    public NshJob find(String spec) {
        if (spec == null || spec.isEmpty() || "+".equals(spec) || "%%".equals(spec)) {
            return last();
        }
        if ("-".equals(spec)) {
            List<NshJob> all = getAll();
            return all.size() < 2 ? null : all.get(all.size() - 2);
        }
        String s = spec.startsWith("%") ? spec.substring(1) : spec;
        try {
            int id = Integer.parseInt(s);
            synchronized (jobs) {
                for (NshJob job : jobs) {
                    if (job.getId() == id) {
                        return job;
                    }
                }
            }
        } catch (NumberFormatException ex) {
            // not a job id
        }
        return null;
    }

    @Override
    public NshJob last() {
        synchronized (jobs) {
            return jobs.isEmpty() ? null : jobs.get(jobs.size() - 1);
        }
    }

    @Override
    public NshJob currentJob() {
        return CURRENT_JOB.get();
    }

    @Override
    public int waitAll() {
        int code = 0;
        for (NshJob job : getAll()) {
            if (!job.isDone()) {
                code = waitFor(job);
            }
        }
        return code;
    }

    @Override
    public int waitAny() {
        while (true) {
            for (NshJob job : getAll()) {
                if (job.isDone()) {
                    return job.getExitCode();
                }
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return 130;
            }
        }
    }

    @Override
    public int waitFor(NshJob... jobsToWait) {
        int code = 0;
        if (jobsToWait != null) {
            for (NshJob job : jobsToWait) {
                if (job != null) {
                    try {
                        job.waitFor();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return 130;
                    }
                    code = job.getExitCode();
                }
            }
        }
        return code;
    }

    @Override
    public boolean disown(NshJob job) {
        synchronized (jobs) {
            return jobs.remove(job);
        }
    }

    @Override
    public void clearCompleted() {
        synchronized (jobs) {
            jobs.removeIf(NshJob::isDone);
        }
    }
}
