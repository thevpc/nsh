package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.err.NshStatusException;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.jobs.NshJob;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code wait [job...]} - wait for background jobs.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class WaitCommand extends NshBuiltinDefault {

    public WaitCommand() {
        super("wait", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        while (cmdLine.hasNext()) {
            String s = cmdLine.next().get().image();
            if ("-n".equals(s)) {
                options.any = true;
            } else {
                options.jobs.add(s);
            }
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        int code;
        if (options.any) {
            code = context.getShell().getJobManager().waitAny();
        } else if (options.jobs.isEmpty()) {
            code = context.getShell().getJobManager().waitAll();
        } else {
            code = 0;
            for (String spec : options.jobs) {
                NshJob job = context.getShell().getJobManager().find(spec);
                if (job == null) {
                    context.err().println("wait: " + spec + ": no such job");
                    code = 127;
                } else {
                    code = context.getShell().getJobManager().waitFor(job);
                }
            }
        }
        if (code != 0) {
            throw new NshStatusException(code);
        }
    }

    private static class Options {
        boolean any;
        List<String> jobs = new ArrayList<>();
    }
}
