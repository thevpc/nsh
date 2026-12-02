package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.err.NshStatusException;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.parser.nodes.NshCommandNode;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code eval [args...]} - evaluate arguments as a shell script.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class EvalCommand extends NshBuiltinDefault {

    public EvalCommand() {
        super("eval", Options.class);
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
            if (options.command.length() > 0) {
                options.command.append(' ');
            }
            options.command.append(s);
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.command.length() == 0) {
            return;
        }
        NshCommandNode node = context.getShell().parseScript(options.command.toString());
        int code = context.getShell().evalNode(node, context.getShellContext());
        if (code != 0) {
            throw new NshStatusException(code);
        }
    }

    private static class Options {
        StringBuilder command = new StringBuilder();
    }
}
