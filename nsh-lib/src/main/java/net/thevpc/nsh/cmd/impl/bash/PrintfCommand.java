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
import java.util.Locale;

/**
 * {@code printf [-v var] format [args...]}.
 *
 * @author thevpc
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class PrintfCommand extends NshBuiltinDefault {

    public PrintfCommand() {
        super("printf", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if (a.isOption() && "-v".equals(a.key())) {
            cmdLine.skip();
            if (cmdLine.hasNext()) {
                options.variable = cmdLine.next().get().image();
            }
            return true;
        }
        if (!a.isOption() || "--".equals(a.image())) {
            if ("--".equals(a.image())) {
                cmdLine.skip();
            }
            options.words.add(cmdLine.next().get().image());
            return true;
        }
        return false;
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.words.isEmpty()) {
            return;
        }
        String format = options.words.get(0);
        List<String> args = new ArrayList<>(options.words.subList(1, options.words.size()));
        String result = format(format, args);
        if (options.variable != null) {
            context.vars().set(options.variable, result);
        } else {
            context.out().print(result);
            context.out().flush();
        }
    }

    private String format(String format, List<String> args) {
        StringBuilder out = new StringBuilder();
        int argIndex = 0;
        boolean firstRound = true;
        do {
            int before = argIndex;
            boolean[] stop = new boolean[]{false};
            for (int i = 0; i < format.length() && !stop[0]; i++) {
                char c = format.charAt(i);
                if (c == '\\') {
                    int[] next = new int[]{i};
                    out.append(escape(format, next));
                    i = next[0];
                } else if (c == '%') {
                    if (i + 1 < format.length() && format.charAt(i + 1) == '%') {
                        out.append('%');
                        i++;
                    } else {
                        int j = i + 1;
                        StringBuilder spec = new StringBuilder("%");
                        while (j < format.length() && "-+ 0#".indexOf(format.charAt(j)) >= 0) {
                            spec.append(format.charAt(j++));
                        }
                        while (j < format.length() && Character.isDigit(format.charAt(j))) {
                            spec.append(format.charAt(j++));
                        }
                        if (j < format.length() && format.charAt(j) == '.') {
                            spec.append(format.charAt(j++));
                            while (j < format.length() && Character.isDigit(format.charAt(j))) {
                                spec.append(format.charAt(j++));
                            }
                        }
                        if (j >= format.length()) {
                            out.append(spec);
                            break;
                        }
                        char conv = format.charAt(j);
                        String arg = argIndex < args.size() ? args.get(argIndex) : "";
                        if (argIndex < args.size()) {
                            argIndex++;
                        }
                        out.append(convert(spec.toString(), conv, arg));
                        i = j;
                    }
                } else {
                    out.append(c);
                }
            }
            firstRound = false;
            if (argIndex == before) {
                break;
            }
        } while (argIndex < args.size() && containsSpec(format));
        return out.toString();
    }

    private boolean containsSpec(String format) {
        for (int i = 0; i < format.length(); i++) {
            if (format.charAt(i) == '%' && i + 1 < format.length() && format.charAt(i + 1) != '%') {
                return true;
            }
        }
        return false;
    }

    private String convert(String spec, char conv, String arg) {
        switch (conv) {
            case 's':
                return pad(applyPrecision(arg, spec), spec);
            case 'b':
                return pad(escapeAll(arg), spec);
            case 'c':
                return pad(arg.isEmpty() ? "" : arg.substring(0, 1), spec);
            case 'd':
            case 'i':
                return numeric(spec + "d", arg, 0L);
            case 'u':
                return numeric(spec + "d", arg, 0L);
            case 'x':
            case 'X':
            case 'o':
                return numeric(spec + conv, arg, 0L);
            case 'f':
            case 'e':
            case 'E':
            case 'g':
            case 'G':
                return numeric(spec + conv, arg, 0.0);
            default:
                return spec + conv;
        }
    }

    private String numeric(String fmt, String arg, Object zero) {
        try {
            if (zero instanceof Double) {
                return String.format(Locale.ROOT, fmt, Double.parseDouble(arg.trim()));
            }
            return String.format(Locale.ROOT, fmt, Long.parseLong(arg.trim()));
        } catch (NumberFormatException ex) {
            return String.format(Locale.ROOT, fmt, zero);
        }
    }

    private String applyPrecision(String s, String spec) {
        int dot = spec.indexOf('.');
        if (dot >= 0) {
            try {
                int p = Integer.parseInt(spec.substring(dot + 1));
                return s.length() > p ? s.substring(0, p) : s;
            } catch (NumberFormatException ex) {
                return s;
            }
        }
        return s;
    }

    private String pad(String s, String spec) {
        int width = 0;
        StringBuilder digits = new StringBuilder();
        for (int i = 1; i < spec.length(); i++) {
            char c = spec.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else if (c == '.') {
                break;
            }
        }
        if (digits.length() > 0) {
            width = Integer.parseInt(digits.toString());
        }
        boolean left = spec.contains("-");
        if (s.length() >= width) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        if (left) {
            sb.append(s);
            while (sb.length() < width) {
                sb.append(' ');
            }
        } else {
            while (sb.length() < width - s.length()) {
                sb.append(' ');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    private String escapeAll(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                int[] next = new int[]{i};
                out.append(escape(s, next));
                i = next[0];
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private String escape(String s, int[] index) {
        int i = index[0];
        if (i + 1 >= s.length()) {
            return "\\";
        }
        char c = s.charAt(++i);
        index[0] = i;
        switch (c) {
            case 'n':
                return "\n";
            case 't':
                return "\t";
            case 'r':
                return "\r";
            case 'a':
                return "\u0007";
            case 'b':
                return "\b";
            case 'f':
                return "\f";
            case 'v':
                return "\u000b";
            case '\\':
                return "\\";
            case 'x': {
                StringBuilder hex = new StringBuilder();
                while (hex.length() < 2 && i + 1 < s.length() && isHex(s.charAt(i + 1))) {
                    hex.append(s.charAt(++i));
                }
                index[0] = i;
                return hex.length() == 0 ? "x" : String.valueOf((char) Integer.parseInt(hex.toString(), 16));
            }
            case '0': {
                StringBuilder oct = new StringBuilder();
                while (oct.length() < 3 && i + 1 < s.length()
                        && s.charAt(i + 1) >= '0' && s.charAt(i + 1) <= '7') {
                    oct.append(s.charAt(++i));
                }
                index[0] = i;
                return oct.length() == 0 ? "\0" : String.valueOf((char) Integer.parseInt(oct.toString(), 8));
            }
            default:
                return String.valueOf(c);
        }
    }

    private boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static class Options {
        String variable;
        List<String> words = new ArrayList<>();
    }
}
