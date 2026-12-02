package net.thevpc.nsh.jobs;

import net.thevpc.nsh.eval.NshContext;

import java.util.List;

/**
 * Tracks the background jobs of a shell.
 *
 * @author thevpc
 */
public interface NshJobManager {

    NshJob start(String command, NshContext context, Runnable body);

    List<NshJob> getAll();

    NshJob find(String spec);

    NshJob last();

    NshJob currentJob();

    int waitAll();

    int waitAny();

    int waitFor(NshJob... jobs);

    boolean disown(NshJob job);

    void clearCompleted();
}
