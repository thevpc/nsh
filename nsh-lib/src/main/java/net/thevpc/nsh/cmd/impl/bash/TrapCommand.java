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

/**
 * {@code trap [command signal...]} - install or list traps.
 * <p>
 * NSH currently supports the {@code EXIT} trap; other signal names are stored
 * but not delivered by the JVM.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class TrapCommand extends NshBuiltinDefault {

    public TrapCommand() {
        super("trap", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextNonOption(arg, cmdLine, context);
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        while (cmdLine.hasNext()) {
            options.words.add(cmdLine.next().get().image());
        }
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        Map<String, String> traps = context.getShell().getTraps();
        if (options.words.isEmpty()) {
            for (Map.Entry<String, String> entry : traps.entrySet()) {
                context.out().println("trap -- '" + entry.getValue() + "' " + entry.getKey());
            }
            return;
        }
        if (options.words.size() < 2) {
            context.err().println("trap: usage: trap [command] signal ...");
            return;
        }
        String command = options.words.get(0);
        for (int i = 1; i < options.words.size(); i++) {
            String signal = normalize(options.words.get(i));
            if ("-".equals(command)) {
                traps.remove(signal);
            } else {
                traps.put(signal, command);
            }
        }
    }

    private String normalize(String signal) {
        String s = signal.toUpperCase();
        if (s.startsWith("SIG")) {
            s = s.substring(3);
        }
        if ("0".equals(s)) {
            s = "EXIT";
        }
        return s;
    }

    private static class Options {
        List<String> words = new ArrayList<>();
    }
}
