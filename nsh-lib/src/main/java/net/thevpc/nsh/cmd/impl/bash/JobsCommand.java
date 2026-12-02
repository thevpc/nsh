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
 * {@code jobs [-l]} - list background jobs.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class JobsCommand extends NshBuiltinDefault {

    public JobsCommand() {
        super("jobs", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if (a.isOption() && "-l".equals(a.key())) {
            options.longFormat = true;
            cmdLine.skip();
            return true;
        }
        return false;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        for (NshJob job : context.getShell().getJobManager().getAll()) {
            String status;
            switch (job.getStatus()) {
                case RUNNING:
                    status = "Running";
                    break;
                case KILLED:
                    status = "Killed";
                    break;
                case FAILED:
                    status = "Exit " + job.getExitCode();
                    break;
                default:
                    status = job.getExitCode() == 0 ? "Done" : "Exit " + job.getExitCode();
                    break;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("[").append(job.getId()).append("] ");
            sb.append(status);
            while (sb.length() < 16) {
                sb.append(' ');
            }
            sb.append(job.getCommand());
            if (options.longFormat) {
                sb.append(" (").append(job.getStartTime()).append(")");
            }
            context.out().println(sb.toString());
        }
    }

    private static class Options {
        boolean longFormat;
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }
}
