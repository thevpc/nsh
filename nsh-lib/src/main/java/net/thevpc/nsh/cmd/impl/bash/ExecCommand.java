package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.err.NshQuitException;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code exec [cmd...]} - run a command and replace the shell status with it.
 * <p>
 * A Java process cannot replace itself, so this runs the command in the current
 * shell context and then terminates the shell with the command status.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class ExecCommand extends NshBuiltinDefault {

    public ExecCommand() {
        super("exec", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        while (cmdLine.hasNext()) {
            options.command.add(cmdLine.next().get().image());
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.command.isEmpty()) {
            return;
        }
        int code = context.getShell().executePreparedCommand(
                options.command.toArray(new String[0]),
                true, true, true, true,
                context.getShellContext()
        );
        throw new NshQuitException(code);
    }

    private static class Options {
        List<String> command = new ArrayList<>();
    }
}
