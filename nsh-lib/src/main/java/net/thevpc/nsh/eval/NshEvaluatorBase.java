/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package net.thevpc.nsh.eval;

import net.thevpc.nuts.log.NLog;
import net.thevpc.nuts.text.NMsg;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nuts.io.NPathOption;
import net.thevpc.nsh.err.NshException;
import net.thevpc.nsh.err.NshQuitException;
import net.thevpc.nsh.err.NshUniformException;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.parser.nodes.NshArgumentNode;
import net.thevpc.nsh.parser.nodes.NshCmdLineNode;
import net.thevpc.nsh.parser.nodes.NshCommandNode;
import net.thevpc.nsh.util.NshPipe;
import net.thevpc.nsh.util.ShellUtils;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.StringTokenizer;

/**
 * @author thevpc
 */
public class NshEvaluatorBase implements NshEvaluator {

    public static int readQuotes(char[] chars, int i, StringBuilder v) {
        return ShellUtils.readQuotes(chars, i, v);
    }

    protected int readAndEvalSimpleQuotesExpression(char[] chars, int i, StringBuilder out, NshContext context) {
        StringBuilder v = new StringBuilder();
        int count = readQuotes(chars, i, v);
        out.append(evalSimpleQuotesExpression(v.toString(), context));
        return i + count;
    }

    protected int readAndEvalAntiQuotesString(char[] chars, int i, StringBuilder out, NshContext context) {
        StringBuilder v = new StringBuilder();
        int count = readQuotes(chars, i, v);
        out.append(evalAntiQuotesExpression(v.toString(), context));
        return i + count;
    }

    protected int readAndEvalDblQuotesExpression(char[] chars, int i, StringBuilder out, NshContext context) {
        StringBuilder v = new StringBuilder();
        int count = readQuotes(chars, i, v);
        out.append(evalDoubleQuotesExpression(v.toString(), context));
        return i + count;
    }

    protected int readAndEvalDollarExpression(char[] chars, int i, StringBuilder out, boolean escapeResultPath, NshContext context) {
        if (i + 1 < chars.length) {
            i++;
            if (chars[i] == '{') {
                StringBuilder v = new StringBuilder();
                while (i < chars.length && chars[i] != '}') {
                    v.append(chars[i]);
                    i++;
                }
                String r = evalDollarExpression(v.toString(), context);
                if (escapeResultPath) {
                    r = context.nsh().escapePath(r);
                }
                out.append(r);
            } else {
                StringBuilder v = new StringBuilder();
                while (i < chars.length && chars[i] != ' ' && chars[i] != '\t') {
                    v.append(chars[i]);
                    i++;
                }
                String r = evalDollarExpression(String.valueOf(v.toString()), context);
                if (escapeResultPath) {
                    r = context.nsh().escapePath(r);
                }
                out.append(r);
            }
        }
        return i;
    }

    @Override
    public int evalSuffixOperation(String opString, NshCommandNode node, NshContext context) {
        switch (opString) {
            case "&": {
                return evalSuffixAndOperation(node, context);
            }
        }
        throw new NshException(NMsg.ofC("unsupported suffix operator %s", opString), 1);
    }

    @Override
    public int evalSuffixAndOperation(NshCommandNode node, NshContext context) {
        return evalInBackground(node, context);
    }

    private int evalInBackground(final NshCommandNode node, NshContext context) {
        final NshContext bgContext = context.nsh().createNewContext(context);
        // an asynchronous command must not consume the interactive terminal
        bgContext.setIn(new ByteArrayInputStream(new byte[0]));
        context.nsh().getJobManager().start(node.toString(), context, new Runnable() {
            @Override
            public void run() {
                int code = context.nsh().evalNode(node, bgContext);
                if (code != 0) {
                    throw new NshQuitException(code);
                }
            }
        });
        return 0;
    }

    @Override
    public int evalBinaryAndOperation(NshCommandNode left, NshCommandNode right, NshContext context) {
        int r = context.nsh().evalNode(left, context);
        if (r != 0) {
            return r;
        }
        return context.nsh().evalNode(right, context);
    }

    @Override
    public int evalBinaryOperation(String opString, NshCommandNode left, NshCommandNode right, NshContext context) {
        if (";".equals(opString)) {
            //no trace
        } else {
            context.nsh().traceExecution(() -> ("(" + left + ") " + opString + "(" + right + ")"), context);
        }
        if (";".equals(opString)) {
            return evalBinarySuiteOperation(left, right, context);
        } else if ("&&".equals(opString)) {
            return evalBinaryAndOperation(left, right, context);
        } else if ("||".equals(opString)) {
            return evalBinaryOrOperation(left, right, context);
        } else if ("|".equals(opString)) {
            return evalBinaryPipeOperation(left, right, context);
        } else if ("|&".equals(opString)) {
            return evalBinaryPipeOperation(left, right, context, true);
        } else if ("&".equals(opString)) {
            evalInBackground(left, context);
            return context.nsh().evalNode(right, context);
        } else if (">".equals(opString) || ">>".equals(opString)
                || "&>".equals(opString) || "&>>".equals(opString)
                || "&1>".equals(opString) || "&1>>".equals(opString)
                || "&2>".equals(opString) || "&2>>".equals(opString)
                || "1>".equals(opString) || "1>>".equals(opString)
                || "2>".equals(opString) || "2>>".equals(opString)
                || "<".equals(opString) || "&<".equals(opString)
                || opString.matches("\\d+(>>|>|<<-?|<)")) {
            return evalBinaryRedirectOperation(opString, left, right, context);
        } else if ("<<".equals(opString) || "&<<".equals(opString) || "<<-".equals(opString)) {
            return evalBinaryHereDocOperation(left, right, context);
        } else {
            throw new NshException(NMsg.ofC("unsupported operator %s", opString), 1);
        }
    }

    @Override
    public int evalBinaryOrOperation(final NshCommandNode left, NshCommandNode right, final NshContext context) {
        try {
            if (context.nsh().evalNode(left, context) == 0) {
                return 0;
            }
        } catch (NshUniformException e) {
            if (e.isQuit()) {
                e.throwQuit();
                return 0;
            }
        }
        return context.nsh().evalNode(right, context);
    }

    @Override
    public int evalBinaryPipeOperation(final NshCommandNode left, NshCommandNode right, final NshContext context) {
        return evalBinaryPipeOperation(left, right, context, false);
    }

    protected int evalBinaryPipeOperation(final NshCommandNode left, NshCommandNode right,
                                          final NshContext context, final boolean mergeErr) {
        final NshPipe pipe = NshPipe.of(64 * 1024);
        final OutputStream out = pipe.outputStream();
        final InputStream in = pipe.inputStream();
        final PrintStream leftOut = new PrintStream(out, true);
        final NshContext leftContext = context.nsh().createNewContext(context).setOut(leftOut);
        if (mergeErr) {
            leftContext.setErr(leftOut);
        }
        final int[] leftCode = new int[]{0};
        final Throwable[] leftError = new Throwable[]{null};
        Thread leftThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    leftCode[0] = context.nsh().evalNode(left, leftContext);
                } catch (NshQuitException e) {
                    leftCode[0] = e.exitCode();
                } catch (Throwable e) {
                    leftError[0] = e;
                    leftCode[0] = context.nsh().getErrorHandler().errorToCode(e);
                } finally {
                    // signal EOF to the right hand side only after all bytes are written
                    try {
                        leftOut.flush();
                    } catch (Throwable e) {
                        // ignore
                    }
                    try {
                        leftOut.close();
                    } catch (Throwable e) {
                        // ignore
                    }
                }
            }
        }, "nsh-pipe-left");
        leftThread.setDaemon(true);
        leftThread.start();

        final NshContext rightContext = context.nsh().createNewContext(context).setIn(in);
        int rightCode = 0;
        try {
            rightCode = context.nsh().evalNode(right, rightContext);
        } finally {
            // the right hand side may stop reading before the producer is done;
            // closing the read end unblocks (and fails) the producer instead of hanging
            try {
                in.close();
            } catch (Throwable e) {
                // ignore
            }
            try {
                leftThread.join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (leftError[0] != null) {
            NLog.of(NshEvaluatorBase.class).log(NMsg.ofC("pipeline stage failed : %s", leftError[0]).asFinestFail(leftError[0]));
        }
        // the exit status of a pipeline is the exit status of its last command,
        // unless pipefail is enabled, in which case the right-most failure wins
        if (context.nsh().getOptions().isPipefail() && rightCode == 0 && leftCode[0] != 0) {
            return leftCode[0];
        }
        return rightCode;
    }

    /**
     * Evaluates a redirection such as {@code cmd > file}, {@code cmd >> file},
     * {@code cmd < file} or {@code cmd &> file}.
     */
    protected int evalBinaryRedirectOperation(String opString, NshCommandNode left,
                                              NshCommandNode right, NshContext context) {
        String target = evalRedirectTarget(right, context);
        boolean append = opString.endsWith(">>");
        boolean mergeErr = opString.startsWith("&>") || opString.startsWith("&>>");
        boolean stderrOnly = opString.startsWith("&2") || opString.startsWith("2");
        boolean input = opString.contains("<");
        int fd = parseRedirectFd(opString, input ? 0 : 1);
        if (stderrOnly) {
            fd = 2;
        }
        boolean execOnly = isExecOnly(left);
        NshContext leftContext = execOnly ? context : context.nsh().createRedirectContext(context);
        Nsh.OutputProcessSubstitution processSubstitution = context.nsh().takeOutputProcessSubstitution(target);
        if (processSubstitution != null && !input) {
            try {
                processSubstitution.getPath().delete();
            } catch (Exception ex) {
                // ignore
            }
            NshPipe pipe = NshPipe.of(64 * 1024);
            Thread consumer = context.nsh().startProcessSubstitutionConsumer(
                    processSubstitution,
                    pipe.inputStream()
            );
            PrintStream ps = new PrintStream(pipe.outputStream(), true);
            setFd(leftContext, fd, ps);
            if (mergeErr) {
                setFd(leftContext, 2, ps);
            }
            int code;
            try {
                code = context.nsh().evalNode(left, leftContext);
            } finally {
                ps.flush();
                ps.close();
            }
            try {
                consumer.join(30000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return code;
        }
        if (input) {
            InputStream in = NPath.of(context.getAbsolutePath(target)).inputStream();
            setFd(leftContext, fd, in);
            try {
                return context.nsh().evalNode(left, leftContext);
            } finally {
                if (!execOnly) {
                    try {
                        in.close();
                    } catch (IOException e) {
                        // ignore
                    }
                }
            }
        }
        NPath path = NPath.of(context.getAbsolutePath(target));
        OutputStream os = path.getOutputStream(append ? new NPathOption[]{NPathOption.APPEND} : new NPathOption[0]);
        PrintStream ps = new PrintStream(os);
        setFd(leftContext, fd, ps);
        if (mergeErr) {
            setFd(leftContext, 2, ps);
        }
        int code;
        try {
            code = context.nsh().evalNode(left, leftContext);
        } finally {
            ps.flush();
            if (!execOnly) {
                ps.close();
            }
        }
        context.nsh().runPendingProcessSubstitutions();
        return code;
    }

    private static int parseRedirectFd(String op, int defaultFd) {
        int i = 0;
        while (i < op.length() && Character.isDigit(op.charAt(i))) {
            i++;
        }
        if (i > 0) {
            try {
                return Integer.parseInt(op.substring(0, i));
            } catch (NumberFormatException ex) {
                return defaultFd;
            }
        }
        return defaultFd;
    }

    private static boolean isExecOnly(NshCommandNode node) {
        if (node instanceof NshCmdLineNode) {
            List<String> args = new ArrayList<>();
            for (NshArgumentNode arg : (NshCmdLineNode) node) {
                args.add(String.valueOf(arg).trim());
            }
            return args.size() == 1 && "exec".equals(args.get(0));
        }
        return false;
    }

    private Object getFd(NshContext context, int fd) {
        if (context.fds().contains(fd)) {
            return context.fds().get(fd);
        }
        switch (fd) {
            case 0:
                return context.in();
            case 1:
                return context.out();
            case 2:
                return context.err();
            default:
                return null;
        }
    }

    private void setFd(NshContext context, int fd, Object value) {
        context.fds().set(fd, value);
        if (fd == 0) {
            context.setIn(value == CLOSED_FD || !(value instanceof InputStream) ? null : (InputStream) value);
        } else if (fd == 1) {
            context.setOut(asPrintStream(value));
        } else if (fd == 2) {
            context.setErr(asPrintStream(value));
        }
    }

    private PrintStream asPrintStream(Object value) {
        if (value == CLOSED_FD || value == null) {
            return new PrintStream(NULL_OUTPUT_STREAM);
        }
        if (value instanceof PrintStream) {
            return (PrintStream) value;
        }
        if (value instanceof net.thevpc.nuts.io.NPrintStream) {
            return ((net.thevpc.nuts.io.NPrintStream) value).asPrintStream();
        }
        if (value instanceof OutputStream) {
            return new PrintStream((OutputStream) value);
        }
        return new PrintStream(NULL_OUTPUT_STREAM);
    }

    protected int evalBinaryHereDocOperation(NshCommandNode left, NshCommandNode right, NshContext context) {
        if (!(right instanceof net.thevpc.nsh.parser.Yaccer.HereDocTarget)) {
            throw new NshException(NMsg.ofC("invalid here-document target %s", right), 1);
        }
        net.thevpc.nsh.parser.Yaccer.HereDocTarget hereDoc = (net.thevpc.nsh.parser.Yaccer.HereDocTarget) right;
        String body = hereDoc.getBody();
        if (!hereDoc.isQuoted()) {
            body = expandHereDocText(body, context);
        }
        InputStream in = new ByteArrayInputStream(body.getBytes());
        NshContext leftContext = context.nsh().createRedirectContext(context).setIn(in);
        try {
            return context.nsh().evalNode(left, leftContext);
        } finally {
            try {
                in.close();
            } catch (IOException e) {
                // ignore
            }
        }
    }

    private String expandHereDocText(String text, NshContext context) {
        StringBuilder sb = new StringBuilder();
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            if (c == '\\' && i + 1 < chars.length) {
                char n = chars[i + 1];
                if (n == '$' || n == '`' || n == '\\') {
                    sb.append(n);
                    i++;
                } else if (n == '\n') {
                    i++;
                } else {
                    sb.append(c);
                }
            } else if (c == '$') {
                if (i + 1 < chars.length && chars[i + 1] == '{') {
                    int end = text.indexOf('}', i + 2);
                    if (end > 0) {
                        sb.append(evalDollarExpression(text.substring(i + 2, end), context));
                        i = end;
                    } else {
                        sb.append('$');
                    }
                } else {
                    int j = i + 1;
                    StringBuilder name = new StringBuilder();
                    if (j < chars.length && "?!#$*@-".indexOf(chars[j]) >= 0) {
                        name.append(chars[j]);
                        j++;
                    } else {
                        while (j < chars.length && (Character.isLetterOrDigit(chars[j]) || chars[j] == '_')) {
                            name.append(chars[j]);
                            j++;
                        }
                    }
                    if (name.length() > 0) {
                        sb.append(evalDollarExpression(name.toString(), context));
                        i = j - 1;
                    } else {
                        sb.append('$');
                    }
                }
            } else if (c == '`') {
                int end = text.indexOf('`', i + 1);
                if (end > 0) {
                    sb.append(evalAntiQuotesExpression(text.substring(i + 1, end), context));
                    i = end;
                } else {
                    sb.append('`');
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private String evalRedirectTarget(NshCommandNode right, NshContext context) {        if (right instanceof NshCmdLineNode) {
            List<String> all = new ArrayList<>();
            for (NshArgumentNode arg : (NshCmdLineNode) right) {
                String[] values = arg.evalString(context);
                for (String v : values) {
                    all.add(v);
                }
            }
            if (all.size() == 1) {
                return all.get(0);
            }
            if (all.isEmpty()) {
                throw new NshException(NMsg.ofC("missing redirection target"), 1);
            }
            throw new NshException(NMsg.ofC("ambiguous redirection target %s", all), 1);
        }
        throw new NshException(NMsg.ofC("invalid redirection target %s", right), 1);
    }

    @Override
    public int evalBinarySuiteOperation(NshCommandNode left, NshCommandNode right, NshContext context) {
        int r = 0;
        try {
            r = context.nsh().evalNode(left, context);
        } catch (NshUniformException e) {
            if (e.isQuit()) {
                e.throwQuit();
                return 0;
            }
        }
        if (r != 0 && context.nsh().getOptions().isErrExit()) {
            return r;
        }
        return context.nsh().evalNode(right, context);
    }

    @Override
    public int evalFdRedirectOperation(String opString, NshCommandNode node, NshContext context) {
        int i = 0;
        while (i < opString.length() && Character.isDigit(opString.charAt(i))) {
            i++;
        }
        boolean inputDup = opString.startsWith("<", i);
        int source = i == 0 ? (inputDup ? 0 : 1) : Integer.parseInt(opString.substring(0, i));
        String rest = opString.substring(i);
        if (!rest.startsWith(">&") && !rest.startsWith("<&")) {
            throw new NshException(NMsg.ofC("unsupported fd redirection %s", opString), 1);
        }
        String targetPart = rest.substring(2);
        Object value;
        if ("-".equals(targetPart)) {
            value = CLOSED_FD;
        } else {
            int target = Integer.parseInt(targetPart);
            value = getFd(context, target);
        }
        boolean execOnly = isExecOnly(node);
        NshContext targetContext = execOnly ? context : context.nsh().createRedirectContext(context);
        setFd(targetContext, source, value);
        return context.nsh().evalNode(node, targetContext);
    }

    private static final Object CLOSED_FD = new Object();

    private static final OutputStream NULL_OUTPUT_STREAM = new OutputStream() {
        @Override
        public void write(int b) {
        }

        @Override
        public void write(byte[] b, int off, int len) {
        }
    };

    @Override
    public String evalCommandAndReturnString(NshCommandNode command, NshContext context) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NshContext c2 = context.nsh().createNewContext(context, context.getServiceName(), context.getArgsArray());
        PrintStream p = new PrintStream(out);
        c2.setOut(p);
        context.nsh().evalNode(command, c2);
        p.flush();
        String cc = evalFieldSubstitutionAfterCommandSubstitution(out.toString(), context);
        return (context.nsh().escapeString(cc));
    }

    @Override
    public String evalDollarSharp(NshContext context) {
        return (String.valueOf(context.getArgsList().size()));
    }

    @Override
    public String evalDollarName(String name, NshContext context) {
        if (context.nsh().getOptions().isNounset() && context.vars().findVar(name) == null) {
            context.err().println(NMsg.ofC("%s: unbound variable", name));
            throw new NshQuitException(1);
        }
        return (String.valueOf(context.vars().get(name, "")));
    }

    @Override
    public String evalDollarInterrogation(NshContext context) {
        return (String.valueOf(context.getLastResult().getCode()));
    }

    @Override
    public String evalDollarInteger(int index, NshContext context) {
        if (index < context.getArgsList().size()) {
            return (String.valueOf(context.getArg(index)));
        }
        return "";
    }

    @Override
    public String evalDollarExpression(String stringExpression, NshContext context) {
        String str = evalSimpleQuotesExpression(stringExpression, context);
        if (str.equals("#")) {
            return evalDollarSharp(context);
        } else if (str.equals("?")) {
            return evalDollarInterrogation(context);
        } else if (str.equals("!")) {
            net.thevpc.nsh.jobs.NshJob job = context.nsh().getJobManager().last();
            return job == null ? "" : String.valueOf(job.getId());
        } else if (str.isEmpty()) {
            //do nothing
            return "";
        } else if (str.charAt(0) >= '0' && str.charAt(0) <= '9') {
            int index = Integer.parseInt(str, 10);
            return evalDollarInteger(index, context);
        } else {
            return evalDollarName(str, context);
        }
    }

    @Override
    public String evalSimpleQuotesExpression(String expressionString, NshContext context) {
//should replace wildcards ...
        StringBuilder sb = new StringBuilder();
        char[] chars = expressionString.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            switch (c) {
                case '$': {
                    sb.append(chars[i]);
                    break;
                }
                case '\"': {
                    i = readAndEvalDblQuotesExpression(chars, i, sb, context);
                    break;
                }
                case '`': {
                    i = readAndEvalAntiQuotesString(chars, i, sb, context);
                    break;
                }
                default: {
                    sb.append(chars[i]);
                }
            }
        }
        return sb.toString();
    }

    @Override
    public String evalDoubleQuotesExpression(String stringExpression, NshContext context) {
//should replace wildcards ...
        StringBuilder sb = new StringBuilder();
        char[] chars = stringExpression.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            switch (c) {
                case '$': {
                    i = readAndEvalDollarExpression(chars, i, sb, false, context);
                    break;
                }
                case '\'': {
                    i = readAndEvalSimpleQuotesExpression(chars, i, sb, context);
                    break;
                }
                case '`': {
                    i = readAndEvalAntiQuotesString(chars, i, sb, context);
                    break;
                }
                default: {
                    sb.append(chars[i]);
                }
            }
        }
        return sb.toString();
    }

    @Override
    public String evalAntiQuotesExpression(String stringExpression, NshContext context) {
        context.nsh().traceExecution(() -> ("`" + stringExpression + "`"), context);
        NshCommandNode t = context.nsh().parseScript(stringExpression);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NshContext c2 = context.nsh().createNewContext(context);
        c2.setOut(new PrintStream(out));
        context.nsh().evalNode(t, c2);
        c2.out().flush();
        return out.toString();
    }

    public String evalNoQuotesExpression(String stringExpression, NshContext context) {
        StringBuilder sb = new StringBuilder();
        char[] chars = stringExpression.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            switch (c) {
                case '$': {
                    i = readAndEvalDollarExpression(chars, i, sb, true, context);
                    break;
                }
//                case '\"': {
//                    i=readAndEvalDblQuotesExpression(chars,i,sb,context);
//                    break;
//                }
//                case '\'': {
//                    i=readAndEvalSimpleQuotesExpression(chars,i,sb,context);
//                    break;
//                }
//                case '`': {
//                    i=readAndEvalAntiQuotesString(chars,i,sb,context);
//                    break;
//                }
                case '\\': {
                    i++;
                    sb.append(chars[i]);
                    break;
                }
                default: {
                    sb.append(chars[i]);
                }
            }
        }
        return sb.toString();
    }

    public String expandEnvVars(String stringExpression, boolean escapeResultPath, NshContext context) {
        StringBuilder sb = new StringBuilder();
        char[] chars = stringExpression.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            switch (c) {
                case '$': {
                    i = readAndEvalDollarExpression(chars, i, sb, true, context);
                    break;
                }
                default: {
                    sb.append(chars[i]);
                }
            }
        }
        return sb.toString();
    }

    public String evalFieldSubstitutionAfterCommandSubstitution(String commandResult, NshContext context) {

        String IFS = context.vars().get("IFS", " \t\n");
        if (!IFS.isEmpty()) {
            //https://pubs.opengroup.org/onlinepubs/9699919799/utilities/V3_chap02.html#tag_18_06_03
            //https://unix.stackexchange.com/questions/164508/why-do-newline-characters-get-lost-when-using-command-substitution
            StringTokenizer st = new StringTokenizer(commandResult, IFS);
            StringBuilder sb = new StringBuilder();
            while (st.hasMoreTokens()) {
                if (sb.length() > 0) {
                    sb.append(" ");
                }
                sb.append(st.nextToken());
            }
            return sb.toString();
        }
        return commandResult;
    }

}
