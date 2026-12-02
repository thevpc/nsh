package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.parser.nodes.NshFunction;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Base implementation for {@code declare}, {@code typeset} and
 * {@code readonly}.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class DeclareCommand extends NshBuiltinDefault {

    private final boolean readonlyByDefault;

    public DeclareCommand() {
        this("declare", false);
    }

    public DeclareCommand(String name) {
        this(name, false);
    }

    protected DeclareCommand(String name, boolean readonlyByDefault) {
        super(name, Options.class);
        this.readonlyByDefault = readonlyByDefault;
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if (a.isOption()) {
            String key = a.key();
            if (key.length() == 2 && (key.startsWith("-") || key.startsWith("+"))) {
                boolean enable = key.startsWith("-");
                cmdLine.skip();
                switch (key.charAt(1)) {
                    case 'p':
                        options.print = enable;
                        return true;
                    case 'x':
                        options.export = enable;
                        return true;
                    case 'r':
                        options.readonly = enable;
                        return true;
                    case 'a':
                        options.array = enable;
                        return true;
                    case 'A':
                        options.assoc = enable;
                        return true;
                    case 'f':
                        options.functions = enable;
                        return true;
                    case 'g':
                        return true;
                    default:
                        return true;
                }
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
        boolean readonly = readonlyByDefault || options.readonly;
        if (options.functions) {
            if (options.words.isEmpty()) {
                for (NshFunction f : context.functions().getAll()) {
                    context.out().println(f.getDefinition());
                }
            } else {
                for (String name : options.words) {
                    NshFunction f = context.functions().findFunction(name);
                    if (f != null) {
                        context.out().println(f.getDefinition());
                    }
                }
            }
            return;
        }
        if (options.print || options.words.isEmpty()) {
            if (options.words.isEmpty()) {
                for (Map.Entry<Object, Object> e : context.vars().getAll().entrySet()) {
                    printVar(context, String.valueOf(e.getKey()));
                }
            } else {
                for (String name : options.words) {
                    if (name.indexOf('=') < 0) {
                        printVar(context, name);
                    }
                }
            }
            return;
        }
        for (String word : options.words) {
            int eq = word.indexOf('=');
            String name = eq < 0 ? word : word.substring(0, eq);
            String value = eq < 0 ? null : word.substring(eq + 1);
            if (value != null) {
                String old = context.vars().get(name, null);
                context.vars().set(name, value);
                if (options.assoc) {
                    context.vars().declareAssocArray(name);
                } else if (options.array) {
                    List<String> items = new ArrayList<>();
                    for (String s : value.split("\\s+")) {
                        if (!s.isEmpty()) {
                            items.add(s);
                        }
                    }
                    context.vars().setArray(name, items);
                }
                if (readonly) {
                    context.vars().markReadonly(name);
                }
                if (options.export) {
                    context.vars().export(name, value);
                }
            } else {
                if (options.assoc) {
                    context.vars().declareAssocArray(name);
                }
                if (readonly) {
                    context.vars().markReadonly(name);
                }
                if (options.export) {
                    context.vars().export(name);
                }
            }
        }
    }

    private void printVar(NshExecutionContext context, String name) {
        if (context.vars().isArray(name)) {
            context.out().println("declare -a " + name + "=(" + String.join(" ", context.vars().getArray(name)) + ")");
        } else {
            String value = context.vars().get(name, null);
            context.out().println("declare -- " + name + "=\"" + (value == null ? "" : value) + "\""
                    + (context.vars().isReadonly(name) ? " # readonly" : ""));
        }
    }

    private static class Options {
        boolean print;
        boolean export;
        boolean readonly;
        boolean array;
        boolean assoc;
        boolean functions;
        List<String> words = new ArrayList<>();
    }
}
