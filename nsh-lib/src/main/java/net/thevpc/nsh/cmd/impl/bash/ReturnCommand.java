package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.err.NshException;
import net.thevpc.nsh.err.NshReturnException;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.eval.NshFunctionFrame;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;
import net.thevpc.nuts.text.NMsg;

/**
 * {@code return [n]} - return from a function.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class ReturnCommand extends NshBuiltinDefault {

    public ReturnCommand() {
        super("return", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        String value = cmdLine.next().get().asString().orNull();
        if (value != null && !value.isEmpty()) {
            options.code = arg.asInt().orElse(null);
            options.hasCode = options.code != null;
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        if (!NshFunctionFrame.isInFunction(context.getShellContext())) {
            throw new NshException(NMsg.ofP("return: can only `return' from a function"), 1);
        }
        Options options = context.getOptions();
        int code = options.hasCode
                ? options.code
                : context.getShellContext().getLastResult().getCode();
        throw new NshReturnException(code);
    }

    private static class Options {
        Integer code;
        boolean hasCode;
    }
}
