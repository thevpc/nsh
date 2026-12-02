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

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code read [-r] [-n N] [-N N] [-d delim] [-p prompt] [-a array] [name...]} - read
 * a line from standard input.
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
        if (a.isOption()) {
            String key = a.key();
            switch (key) {
                case "-r":
                    options.raw = true;
                    cmdLine.skip();
                    return true;
                case "-s":
                    options.silent = true;
                    cmdLine.skip();
                    return true;
                case "-n":
                case "-N":
                    cmdLine.skip();
                    options.exact = "-N".equals(key);
                    options.count = nextInt(cmdLine, -1);
                    return true;
                case "-t":
                    cmdLine.skip();
                    options.timeoutSeconds = nextInt(cmdLine, -1);
                    return true;
                case "-d":
                    cmdLine.skip();
                    if (cmdLine.hasNext()) {
                        String d = cmdLine.next().get().image();
                        options.delimiter = d.isEmpty() ? '\n' : d.charAt(0);
                    }
                    return true;
                case "-p":
                    cmdLine.skip();
                    if (cmdLine.hasNext()) {
                        options.prompt = cmdLine.next().get().image();
                    }
                    return true;
                case "-a":
                    cmdLine.skip();
                    if (cmdLine.hasNext()) {
                        options.arrayName = cmdLine.next().get().image();
                    }
                    return true;
                case "-u":
                    cmdLine.skip();
                    if (cmdLine.hasNext()) {
                        options.fd = nextInt(cmdLine, 0);
                    }
                    return true;
                default:
                    return false;
            }
        }
        options.names.add(cmdLine.next().get().image());
        return true;
    }

    private int nextInt(NCmdLine cmdLine, int def) {
        if (cmdLine.hasNext()) {
            return cmdLine.next().get().asInt().orElse(def);
        }
        return def;
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.prompt != null) {
            context.err().print(options.prompt);
            context.err().flush();
        }
        InputStream in = context.in();
        if (options.fd != 0) {
            Object fd = context.getShellContext().fds().get(options.fd);
            if (fd instanceof InputStream) {
                in = (InputStream) fd;
            }
        }
        StringBuilder sb = new StringBuilder();
        int readCount = 0;
        boolean eof = false;
        try {
            while (true) {
                if (options.count >= 0 && readCount >= options.count) {
                    break;
                }
                int c = in.read();
                if (c < 0) {
                    eof = true;
                    break;
                }
                if (options.delimiter == c) {
                    break;
                }
                if (c == '\\' && !options.raw) {
                    int n = in.read();
                    if (n < 0) {
                        eof = true;
                        break;
                    }
                    sb.append((char) n);
                } else {
                    sb.append((char) c);
                }
                readCount++;
            }
        } catch (IOException ex) {
            throw new NshStatusException(1);
        }
        if (eof && sb.length() == 0) {
            throw new NshStatusException(1);
        }
        String line = sb.toString();
        if (options.arrayName != null) {
            List<String> items = split(line);
            context.vars().setArray(options.arrayName, items);
            return;
        }
        if (options.names.isEmpty()) {
            context.vars().set("REPLY", line);
            return;
        }
        List<String> parts = split(line);
        for (int i = 0; i < options.names.size(); i++) {
            String name = options.names.get(i);
            if (i == options.names.size() - 1 && i < parts.size()) {
                context.vars().set(name, String.join(" ", parts.subList(i, parts.size())));
            } else if (i < parts.size()) {
                context.vars().set(name, parts.get(i));
            } else {
                context.vars().set(name, "");
            }
        }
    }

    private List<String> split(String line) {
        List<String> items = new ArrayList<>();
        for (String s : line.trim().split("[ \\t]+")) {
            if (!s.isEmpty()) {
                items.add(s);
            }
        }
        return items;
    }

    private static class Options {
        boolean raw;
        boolean silent;
        boolean exact;
        int count = -1;
        int timeoutSeconds = -1;
        int fd = 0;
        char delimiter = '\n';
        String prompt;
        String arrayName;
        List<String> names = new ArrayList<>();
    }
}
