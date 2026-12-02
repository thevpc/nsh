package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * {@code export [-n] [-p] [name[=value]...]}.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class ExportCommand extends NshBuiltinDefault {

    public ExportCommand() {
        super("export", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if (a.isOption()) {
            String key = a.key();
            if ("-n".equals(key)) {
                options.unexport = true;
                cmdLine.skip();
                return true;
            }
            if ("-p".equals(key)) {
                options.print = true;
                cmdLine.skip();
                return true;
            }
            return false;
        }
        options.words.add(cmdLine.next().get().image());
        return true;
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.print || options.words.isEmpty()) {
            Properties exported = context.vars().getExported();
            List<String> names = new ArrayList<>();
            for (Object k : exported.keySet()) {
                names.add(String.valueOf(k));
            }
            names.sort(String::compareTo);
            for (String name : names) {
                context.out().println("export " + name + "=\"" + exported.getProperty(name) + "\"");
            }
            return;
        }
        for (String word : options.words) {
            int eq = word.indexOf('=');
            String name = eq < 0 ? word : word.substring(0, eq);
            String value = eq < 0 ? null : word.substring(eq + 1);
            if (options.unexport) {
                if (context.vars().isExported(name)) {
                    context.vars().unexport(name);
                }
            } else if (value != null) {
                context.vars().export(name, value);
            } else if (context.vars().findVar(name) != null) {
                context.vars().export(name);
            } else {
                context.vars().set(name, "");
                context.vars().export(name);
            }
        }
    }

    private static class Options {
        boolean print;
        boolean unexport;
        List<String> words = new ArrayList<>();
    }
}
