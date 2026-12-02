package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.err.NshContinueException;
import net.thevpc.nsh.err.NshException;
import net.thevpc.nsh.eval.NshControlFlow;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;
import net.thevpc.nuts.text.NMsg;

/**
 * {@code continue [n]} - continue the innermost n loops.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class ContinueCommand extends NshBuiltinDefault {

    public ContinueCommand() {
        super("continue", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        options.levels = arg.asInt().orElse(1);
        cmdLine.skip();
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        if (NshControlFlow.loopDepth(context.getShellContext()) <= 0) {
            throw new NshException(NMsg.ofP("continue: only meaningful in a loop"), 1);
        }
        throw new NshContinueException(context.<Options>getOptions().levels);
    }

    private static class Options {
        int levels = 1;
    }
}
