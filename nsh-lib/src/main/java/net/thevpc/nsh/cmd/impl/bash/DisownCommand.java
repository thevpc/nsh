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

import java.util.ArrayList;
import java.util.List;

/**
 * {@code disown [job...]} - forget one or more background jobs.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class DisownCommand extends NshBuiltinDefault {

    public DisownCommand() {
        super("disown", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        while (cmdLine.hasNext()) {
            options.jobs.add(cmdLine.next().get().image());
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.jobs.isEmpty()) {
            NshJob job = context.getShell().getJobManager().last();
            if (job != null) {
                context.getShell().getJobManager().disown(job);
            }
            return;
        }
        for (String spec : options.jobs) {
            NshJob job = context.getShell().getJobManager().find(spec);
            if (job != null) {
                context.getShell().getJobManager().disown(job);
            }
        }
    }

    private static class Options {
        List<String> jobs = new ArrayList<>();
    }
}
