package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.err.NshStatusException;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code read [-r] [name...]} - read one line from standard input.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class ReadCommand extends NshBuiltinDefault {

    public ReadCommand() {
        super("read", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if (a.isOption() && "-r".equals(a.key())) {
            options.raw = true;
            cmdLine.skip();
            return true;
        }
        if (!a.isOption()) {
            options.names.add(cmdLine.next().get().image());
            return true;
        }
        return false;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(context.in()));
            String line = reader.readLine();
            if (line == null) {
                throw new NshStatusException(1);
            }
            if (options.names.isEmpty()) {
                context.vars().set("REPLY", line);
                return;
            }
            String[] parts = line.trim().isEmpty() ? new String[0] : line.trim().split("[ \\t]+");
            for (int i = 0; i < options.names.size(); i++) {
                String name = options.names.get(i);
                if (i == options.names.size() - 1 && i < parts.length) {
                    StringBuilder rest = new StringBuilder();
                    for (int j = i; j < parts.length; j++) {
                        if (rest.length() > 0) {
                            rest.append(' ');
                        }
                        rest.append(parts[j]);
                    }
                    context.vars().set(name, rest.toString());
                } else if (i < parts.length) {
                    context.vars().set(name, parts[i]);
                } else {
                    context.vars().set(name, "");
                }
            }
        } catch (IOException ex) {
            throw new NshStatusException(1);
        }
    }

    private static class Options {
        boolean raw;
        List<String> names = new ArrayList<>();
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }
}
