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

import java.util.List;

/**
 * {@code getopts optstring name [args...]} - parse positional options.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class GetoptsCommand extends NshBuiltinDefault {

    public GetoptsCommand() {
        super("getopts", Options.class);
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
        if (options.words.size() < 2) {
            throw new NshStatusException(2);
        }
        String optString = options.words.get(0);
        String name = options.words.get(1);
        boolean silent = optString.startsWith(":");
        if (!silent && context.vars().findVar("OPTERR") == null) {
            context.vars().set("OPTERR", "1");
        }
        List<String> args;
        if (options.words.size() > 2) {
            args = options.words.subList(2, options.words.size());
        } else {
            args = context.getShellContext().getArgsList();
        }
        int index = parseIndex(context.vars().get("OPTIND", "1"), 1);
        if (index <= 0 || index > args.size()) {
            context.vars().set(name, "?");
            throw new NshStatusException(1);
        }
        String arg = args.get(index - 1);
        if (!arg.startsWith("-") || "-".equals(arg)) {
            context.vars().set(name, "?");
            throw new NshStatusException(1);
        }
        int sub = parseIndex(context.vars().get("OPTSUB", "1"), 1);
        char opt = arg.length() > sub ? arg.charAt(sub) : '?';
        int pos = optString.indexOf(opt);
        if (pos < 0) {
            if (!silent && !"0".equals(context.vars().get("OPTERR", "1"))) {
                context.err().println(getName() + ": illegal option -- " + opt);
            }
            context.vars().set(name, "?");
            context.vars().set("OPTARG", String.valueOf(opt));
            if (sub + 1 < arg.length()) {
                context.vars().set("OPTSUB", String.valueOf(sub + 1));
            } else {
                context.vars().set("OPTSUB", "1");
                context.vars().set("OPTIND", String.valueOf(index + 1));
            }
            throw new NshStatusException(0);
        }
        boolean needsArg = pos + 1 < optString.length() && optString.charAt(pos + 1) == ':';
        if (needsArg) {
            String value;
            if (sub + 1 < arg.length()) {
                value = arg.substring(sub + 1);
                context.vars().set("OPTSUB", "1");
                context.vars().set("OPTIND", String.valueOf(index + 1));
            } else if (index < args.size()) {
                value = args.get(index);
                context.vars().set("OPTSUB", "1");
                context.vars().set("OPTIND", String.valueOf(index + 2));
            } else {
                if (!silent && !"0".equals(context.vars().get("OPTERR", "1"))) {
                    context.err().println(getName() + ": option requires an argument -- " + opt);
                }
                context.vars().set(name, silent ? ":" : "?");
                context.vars().set("OPTARG", String.valueOf(opt));
                context.vars().set("OPTSUB", "1");
                context.vars().set("OPTIND", String.valueOf(index + 1));
                throw new NshStatusException(0);
            }
            context.vars().set("OPTARG", value);
        } else {
            if (sub + 1 < arg.length()) {
                context.vars().set("OPTSUB", String.valueOf(sub + 1));
            } else {
                context.vars().set("OPTSUB", "1");
                context.vars().set("OPTIND", String.valueOf(index + 1));
            }
        }
        context.vars().set(name, String.valueOf(opt));
    }

    private static int parseIndex(String s, int defaultValue) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private static class Options {
        List<String> words = new java.util.ArrayList<>();
    }
}
