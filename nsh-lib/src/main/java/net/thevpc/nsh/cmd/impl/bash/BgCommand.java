package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.jobs.NshJob;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

/**
 * {@code bg [job]} - resume a job in the background.
 * <p>
 * NSH has no OS-level stop/continue, so this only acknowledges the job.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class BgCommand extends NshBuiltinDefault {

    public BgCommand() {
        super("bg", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.spec == null && cmdLine.hasNext()) {
            options.spec = cmdLine.next().get().image();
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NshJob job = context.getShell().getJobManager().find(options.spec);
        if (job == null) {
            context.err().println("bg: no current job");
            return;
        }
        context.out().println("[" + job.getId() + "] " + job.getCommand() + " &");
    }

    private static class Options {
        String spec;
    }
}
