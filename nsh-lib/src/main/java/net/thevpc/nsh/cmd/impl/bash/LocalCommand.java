package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.eval.NshFunctionFrame;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

/**
 * {@code local name[=value] ...} - declare function-local variables.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class LocalCommand extends NshBuiltinDefault {

    public LocalCommand() {
        super("local", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        while (cmdLine.hasNext()) {
            String decl = cmdLine.next().get().image();
            int eq = decl.indexOf('=');
            String name;
            String value;
            if (eq < 0) {
                name = decl;
                value = "";
            } else {
                name = decl.substring(0, eq);
                value = decl.substring(eq + 1);
            }
            if (!name.isEmpty()) {
                NshFunctionFrame.setLocal(context.getShellContext(), name, value);
            }
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        // all work is done while consuming arguments
    }

    private static class Options {
    }
}
