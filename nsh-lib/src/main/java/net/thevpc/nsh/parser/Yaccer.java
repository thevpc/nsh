package net.thevpc.nsh.parser;

import net.thevpc.nsh.Nsh;
import net.thevpc.nuts.elem.NDescribables;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nsh.err.NshBreakException;
import net.thevpc.nsh.err.NshContinueException;
import net.thevpc.nsh.err.NshException;
import net.thevpc.nsh.err.NshQuitException;
import net.thevpc.nsh.err.NshUniformException;
import net.thevpc.nsh.eval.NshContext;
import net.thevpc.nsh.parser.nodes.NshArgumentNode;
import net.thevpc.nsh.parser.nodes.NshCmdLineNode;
import net.thevpc.nsh.parser.nodes.NshCommandNode;
import net.thevpc.nsh.parser.nodes.NshNode;
import net.thevpc.nsh.parser.nodes.ScriptNshFunction;
import net.thevpc.nsh.util.NshArithmetic;
import net.thevpc.nuts.command.NExecutionException;
import net.thevpc.nuts.util.NFunction;
import net.thevpc.nuts.expr.NGlob;
import net.thevpc.nuts.util.NIllegalArgumentException;
import net.thevpc.nuts.text.NMsg;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.*;
import java.util.stream.Collectors;
public class Yaccer {

    private static final Set<String> COMMAND_KEYWORDS = new HashSet<>(Arrays.asList(
            "if", "then", "elif", "else", "fi",
            "while", "until", "do", "done",
            "for", "in", "case", "esac", "function"
    ));

    private final Lexer lexer;
    private final LinkedList<NshNode> buffer = new LinkedList<>();
    private final List<HereDocTarget> pendingHereDocs = new ArrayList<>();

    public Yaccer(Lexer lexer) {
        this.lexer = lexer;
    }


    public Iterable<NshNode> nodes() {
        return () -> new Iterator<NshNode>() {
            NshNode n = null;

            @Override
            public boolean hasNext() {
                n = readNode();
                return n != null;
            }

            @Override
            public NshNode next() {
                return n;
            }
        };
    }

    public NshNode readNodeL0() {
        if (!buffer.isEmpty()) {
            return buffer.removeFirst();
        }
        Token u = getLexer().peekToken();
        if (u == null) {
            return null;
        }
        switch (u.type) {
            case "WHITE": {
                getLexer().skipWhites();
                return new WhiteNode(u);
            }
            case "NEWLINE": {
                u = getLexer().nextToken();
                return new NewlineNode(u);
            }
            case "#": {
                return readComments();
            }
            case "WORD":
            case "$WORD":
            case "\"":
            case "'":
            case "`":
            case "$(":
            case "$((":
            case "${":
            case "{":
            case "=":
            case ":":
            case "&&":
            case "&":
            case "|":
            case "||":
            case "<":
            case "<<":
            case ">":
            case ">>":
            case "&>":
            case "&>>":
            case "&<":
            case "&<<":
            case "*":
            case "?": {
                return new TokenNode(getLexer().nextToken());
            }
            case "(": {
                return readScriptPar();
            }
            default: {
                return new TokenNode(getLexer().nextToken());
            }
        }
    }

    private Lexer getLexer() {
        return lexer;
    }

    private static boolean isCommandKeyword(String type) {
        return COMMAND_KEYWORDS.contains(type);
    }

    private static boolean isFdDupToken(String type) {
        return type != null && type.matches("\\d*[<>]&(\\d+|-)$");
    }

    private static boolean isFdFileToken(String type) {
        return type != null && type.matches("\\d+(>>|>|<<-?|<)$");
    }

    private static boolean isFdRedirectToken(String type) {
        return isFdDupToken(type) || isFdFileToken(type);
    }

    /**
     * Reads up to {@code n} tokens and puts them back so callers can inspect
     * them without consuming the stream.
     */
    private List<Token> readAhead(int n) {
        List<Token> ahead = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Token t = getLexer().nextToken();
            if (t == null) {
                break;
            }
            ahead.add(t);
        }
        for (int i = ahead.size() - 1; i >= 0; i--) {
            getLexer().pushBackToken(ahead.get(i));
        }
        return ahead;
    }

    /**
     * Like {@link #readAhead(int)} but never crosses a newline. This is needed
     * by here-documents: the body starts on the next physical line and must
     * still be available from {@link StrReader}.
     */
    private List<Token> readAheadLine(int n) {
        List<Token> ahead = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Token t = getLexer().nextToken();
            if (t == null) {
                break;
            }
            ahead.add(t);
            if (t.isNewline()) {
                break;
            }
        }
        for (int i = ahead.size() - 1; i >= 0; i--) {
            getLexer().pushBackToken(ahead.get(i));
        }
        return ahead;
    }

    private void skipWhitesAndNewlines() {
        while (true) {
            Token t = getLexer().peekToken();
            if (t != null && (t.isWhite() || t.isNewline())) {
                getLexer().nextToken();
            } else {
                return;
            }
        }
    }

    private void skipSeparators() {
        while (true) {
            Token t = getLexer().peekToken();
            if (t != null && (t.isNewline() || ";".equals(t.type) || ";;".equals(t.type))) {
                getLexer().nextToken();
            } else {
                return;
            }
        }
    }

    private Token expect(String type) {
        skipWhitesAndNewlines();
        Token t = getLexer().peekToken();
        if (t == null) {
            throw new IllegalArgumentException("expected " + type + " but reached end of script");
        }
        if (!type.equals(t.type)) {
            throw new IllegalArgumentException("expected " + type + " but found " + t);
        }
        return getLexer().nextToken();
    }

    private boolean peekIs(String type) {
        skipWhitesAndNewlines();
        Token t = getLexer().peekToken();
        return t != null && type.equals(t.type);
    }

    /**
     * Parses a single command (possibly prefixed by {@code !}, a comment, or
     * wrapped in parentheses) together with its redirections.
     */
    public NshCommandNode readScriptL1() {
        NshCommandNode a = readScriptL1Base();
        if (a == null) {
            return null;
        }
        List<Token> redirectOps = new ArrayList<>();
        List<NshCommandNode> redirectTargets = new ArrayList<>();
        while (true) {
            Token u = getLexer().peekToken();
            if (u == null) {
                return wrapRedirections(a, redirectOps, redirectTargets);
            }
            if (isFdDupToken(u.type)) {
                redirectOps.add(getLexer().nextToken());
                redirectTargets.add(null);
                continue;
            }
            if (isFdFileToken(u.type)) {
                Token op = getLexer().nextToken();
                NshCommandNode b = readScriptL1Base();
                if (b == null) {
                    return new UnOpSuffix(a, op);
                }
                redirectOps.add(op);
                redirectTargets.add(b);
                continue;
            }
            switch (u.type) {
                case ">":
                case ">>":
                case "<":
                case "<<":
                case "<<-":
                case "&>":
                case "&>>":
                case "&<":
                case "&<<":
                case "&1>":
                case "&1>>":
                case "&2>":
                case "&2>>":
                case "1>":
                case "1>>":
                case "2>":
                case "2>>": {
                    Token op = getLexer().nextToken();
                    NshCommandNode b = readScriptL1Base();
                    if (b == null) {
                        return new UnOpSuffix(a, op);
                    }
                    if ("<<".equals(op.type) || "&<<".equals(op.type) || "<<-".equals(op.type)) {
                        HereDocTarget hereDoc = createHereDocTarget(b, "<<-".equals(op.type));
                        pendingHereDocs.add(hereDoc);
                        b = hereDoc;
                    }
                    redirectOps.add(op);
                    redirectTargets.add(b);
                    break;
                }
                case "2>&1":
                case "1>&2":
                case "2>&-":
                case "1>&-":
                case ">&2":
                case ">&1":
                case "<&0": {
                    redirectOps.add(getLexer().nextToken());
                    redirectTargets.add(null);
                    break;
                }
                default: {
                    return wrapRedirections(a, redirectOps, redirectTargets);
                }
            }
        }
    }

    private NshCommandNode wrapRedirections(NshCommandNode base, List<Token> ops, List<NshCommandNode> targets) {
        NshCommandNode a = base;
        // Redirections are applied left to right. Because BinOp applies its own
        // operator before its left operand, the first source redirection must be
        // the outermost node.
        for (int i = ops.size() - 1; i >= 0; i--) {
            a = new BinOp(a, ops.get(i), targets.get(i));
        }
        return a;
    }

    private NshCommandNode readScriptL1Base() {
        Token u = getLexer().peekToken();
        while (u != null && u.isWhite()) {
            getLexer().nextToken();
            u = getLexer().peekToken();
        }
        if (u == null) {
            return null;
        }
        if (u.type.equals("!")) {
            Token not = getLexer().nextToken();
            NshCommandNode next = readScriptL2();
            return new UnOpPrefix(not, next);
        }
        if (u.type.equals("((")) {
            return readArithmeticCommand();
        }
        if (u.type.equals("(")) {
            return readScriptPar();
        }
        if (u.type.equals("[[")) {
            return readDoubleBracket();
        }
        if (u.type.equals("{")) {
            return readBraceBlock();
        }
        if (u.type.equals("if")) {
            return readIf();
        }
        if (u.type.equals("while")) {
            return readWhile(false);
        }
        if (u.type.equals("until")) {
            return readWhile(true);
        }
        if (u.type.equals("for")) {
            return readFor();
        }
        if (u.type.equals("case")) {
            return readCase();
        }
        if (u.type.equals("function")) {
            return readFunctionDefinition(true);
        }
        if (u.isWord()) {
            NshCommandNode function = tryReadFunctionDefinition();
            if (function != null) {
                return function;
            }
        }
        if (u.isSharp()) {
            Comments c = readComments();
            NshCommandNode next = readScriptL1Base();
            return new CommentedNode(next, c);
        }
        return readScriptLine();
    }

    private NshCommandNode tryReadFunctionDefinition() {
        List<Token> ahead = readAheadLine(8);
        if (ahead.size() < 3 || !ahead.get(0).isWord()) {
            return null;
        }
        int i = 1;
        while (i < ahead.size() && ahead.get(i).isWhite()) {
            i++;
        }
        if (i >= ahead.size() || !"(".equals(ahead.get(i).type)) {
            return null;
        }
        i++;
        while (i < ahead.size() && ahead.get(i).isWhite()) {
            i++;
        }
        if (i >= ahead.size() || !")".equals(ahead.get(i).type)) {
            return null;
        }
        return readFunctionDefinition(false);
    }

    private NshCommandNode readFunctionDefinition(boolean keywordForm) {
        if (keywordForm) {
            expect("function");
        }
        skipWhitesAndNewlines();
        Token nameToken = getLexer().nextToken();
        if (nameToken == null || !nameToken.isWord()) {
            throw new IllegalArgumentException("expected function name but found " + nameToken);
        }
        String name = String.valueOf(nameToken.value);
        if (keywordForm) {
            skipWhitesAndNewlines();
            if (peekIs("(")) {
                expect("(");
                expect(")");
            }
        } else {
            expect("(");
            expect(")");
        }
        skipWhitesAndNewlines();
        NshCommandNode body = readBraceBlock();
        return new FunctionDefNode(name, body, name + "() " + (body == null ? "{ }" : body.toString()));
    }

    private NshCommandNode readBraceBlock() {
        expect("{");
        NshCommandNode body = readScript();
        if (peekIs("}")) {
            getLexer().nextToken();
        } else {
            Token t = getLexer().peekToken();
            throw new IllegalArgumentException("expected } but found " + t);
        }
        return new GroupNode(body);
    }

    private NshCommandNode readIf() {
        expect("if");
        NshCommandNode condition = readScript();
        expect("then");
        NshCommandNode thenBody = readScript();
        IfNode node = new IfNode();
        node.addBranch(condition, thenBody);
        while (peekIs("elif")) {
            expect("elif");
            NshCommandNode elifCondition = readScript();
            expect("then");
            NshCommandNode elifBody = readScript();
            node.addBranch(elifCondition, elifBody);
        }
        if (peekIs("else")) {
            expect("else");
            node.setElseBody(readScript());
        }
        expect("fi");
        return node;
    }

    private NshCommandNode readWhile(boolean until) {
        expect(until ? "until" : "while");
        NshCommandNode condition = readScript();
        expect("do");
        NshCommandNode body = readScript();
        expect("done");
        return new WhileNode(condition, body, until);
    }

    private NshCommandNode readFor() {
        expect("for");
        skipWhitesAndNewlines();
        Token nameToken = getLexer().nextToken();
        if (nameToken == null || !nameToken.isWord()) {
            throw new IllegalArgumentException("expected loop variable but found " + nameToken);
        }
        String name = String.valueOf(nameToken.value);
        skipWhitesAndNewlines();
        NshCommandNode values = null;
        if (peekIs("in")) {
            expect("in");
            values = readScriptLine();
        }
        skipSeparators();
        expect("do");
        NshCommandNode body = readScript();
        expect("done");
        return new ForNode(name, values, body);
    }

    private NshCommandNode readCase() {
        expect("case");
        skipWhitesAndNewlines();
        Argument subject = readArgument();
        if (subject == null) {
            throw new IllegalArgumentException("expected case subject");
        }
        expect("in");
        CaseNode node = new CaseNode(subject);
        while (true) {
            skipWhitesAndNewlines();
            while (peekIs(";;") || peekIs(";&") || peekIs(";;&")) {
                getLexer().nextToken();
                skipWhitesAndNewlines();
            }
            if (peekIs("esac")) {
                break;
            }
            List<String> patterns = readCasePatterns();
            expect(")");
            NshCommandNode body = readScript();
            int mode = 0;
            if (peekIs(";;&")) {
                expect(";;&");
                mode = 2;
            } else if (peekIs(";;")) {
                expect(";;");
                mode = 0;
            } else if (peekIs(";&")) {
                expect(";&");
                mode = 1;
            } else if (peekIs("esac")) {
                mode = 0;
            } else {
                mode = 0;
            }
            node.addBranch(patterns, body, mode);
            if (peekIs("esac")) {
                break;
            }
        }
        expect("esac");
        return node;
    }

    private List<String> readCasePatterns() {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        while (true) {
            Token t = getLexer().peekToken();
            if (t == null) {
                throw new IllegalArgumentException("unterminated case pattern");
            }
            if (")".equals(t.type) && depth == 0) {
                break;
            }
            getLexer().nextToken();
            if (t.isWhite() || t.isNewline()) {
                continue;
            }
            if ("(".equals(t.type)) {
                depth++;
            } else if (")".equals(t.type)) {
                depth--;
            }
            sb.append(t.getImage());
        }
        List<String> patterns = new ArrayList<>();
        int paren = 0;
        StringBuilder current = new StringBuilder();
        for (char c : sb.toString().toCharArray()) {
            if (c == '(') {
                paren++;
                current.append(c);
            } else if (c == ')') {
                paren--;
                current.append(c);
            } else if (c == '|' && paren == 0) {
                if (current.length() > 0) {
                    patterns.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) {
            patterns.add(current.toString());
        }
        if (patterns.isEmpty()) {
            throw new IllegalArgumentException("empty case pattern");
        }
        return patterns;
    }

    /**
     * Pipes bind tighter than {@code &&}/{@code ||}, and looser than
     * redirections.
     */
    public NshCommandNode readScriptL2() {
        NshCommandNode a = readScriptL1();
        if (a == null) {
            return null;
        }
        while (true) {
            Token u = getLexer().peekToken();
            if (u == null) {
                return a;
            }
            switch (u.type) {
                case "|":
                case "|&": {
                    Token op = getLexer().nextToken();
                    NshCommandNode b = readScriptL1();
                    if (b == null) {
                        return new UnOpSuffix(a, op);
                    } else {
                        a = new BinOp(a, op, b);
                    }
                    break;
                }
                default: {
                    return a;
                }
            }
        }
    }

    public NshCommandNode readScriptL3() {
        NshCommandNode a = readScriptL2();
        if (a == null) {
            return null;
        }
        while (true) {
            Token u = getLexer().peekToken();
            if (u == null) {
                return a;
            }
            switch (u.type) {
                case "&&":
                case "||": {
                    Token op = getLexer().nextToken();
                    NshCommandNode b = readScriptL2();
                    if (b == null) {
                        return new UnOpSuffix(a, op);
                    } else {
                        a = new BinOp(a, op, b);
                    }
                    break;
                }
                default: {
                    return a;
                }
            }
        }
    }

    public NshCommandNode readScriptL4() {
        NshCommandNode a = readScriptL3();
        if (a == null) {
            return null;
        }
        while (true) {
            Token u = getLexer().peekToken();
            if (u == null) {
                return a;
            }
            switch (u.type) {
                case "&": {
                    Token op = getLexer().nextToken();
                    NshCommandNode b = readScriptL3();
                    if (b == null) {
                        return new UnOpSuffix(a, op);
                    } else {
                        a = new BinOp(a, op, b);
                    }
                    break;
                }
                default: {
                    return a;
                }
            }
        }
    }

    public NshCommandNode readScriptL5() {
        NshCommandNode a = null;
        Token sep = null;
        while (true) {
            Token u = getLexer().peekToken();
            if (u == null) {
                return a;
            }
            switch (u.type) {
                case ";":
                case "NEWLINE": {
                    sep = getLexer().nextToken();
                    if (sep != null && sep.isNewline()) {
                        consumePendingHereDocs();
                    }
                    break;
                }
                default: {
                    NshCommandNode b = readScriptL4();
                    if (b == null) {
                        if (!pendingHereDocs.isEmpty()) {
                            throw new IllegalArgumentException("unterminated here-document");
                        }
                        return a;
                    }
                    if (a == null) {
                        a = b;
                    } else {
                        if (sep == null) {
                            sep = new Token("NEWLINE", "\n", "\n");
                        }
                        a = ofBinOp(sep, a, b);
                    }
                    sep = null;
                    break;
                }
            }
        }
    }

    private void consumePendingHereDocs() {
        if (pendingHereDocs.isEmpty()) {
            return;
        }
        for (HereDocTarget target : pendingHereDocs) {
            StringBuilder body = new StringBuilder();
            boolean found = false;
            while (true) {
                String line = readRawLine();
                if (line == null) {
                    break;
                }
                String check = line;
                if (check.endsWith("\n")) {
                    check = check.substring(0, check.length() - 1);
                }
                if (check.endsWith("\r")) {
                    check = check.substring(0, check.length() - 1);
                }
                if (target.isStripTabs()) {
                    int i = 0;
                    while (i < check.length() && check.charAt(i) == '\t') {
                        i++;
                    }
                    check = check.substring(i);
                    int j = 0;
                    while (j < line.length() && line.charAt(j) == '\t') {
                        j++;
                    }
                    line = line.substring(j);
                }
                if (check.equals(target.getDelimiter())) {
                    found = true;
                    break;
                }
                body.append(line);
            }
            if (!found) {
                throw new IllegalArgumentException("unterminated here-document " + target.getDelimiter());
            }
            target.setBody(body.toString());
        }
        pendingHereDocs.clear();
    }

    private StrReader nshParserReader() {
        // Yaccer only receives a Lexer; the concrete parser owns the reader.
        if (lexer instanceof DefaultLexer) {
            return ((DefaultLexer) lexer).nshParser().strReader();
        }
        throw new IllegalStateException("here-documents require a streaming lexer");
    }

    private String readRawLine() {
        StrReader r = nshParserReader();
        StringBuilder sb = new StringBuilder();
        while (true) {
            int c = r.read();
            if (c < 0) {
                break;
            }
            sb.append((char) c);
            if (c == '\n') {
                break;
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private HereDocTarget createHereDocTarget(NshCommandNode node, boolean stripTabs) {
        String delimiter = null;
        boolean quoted = false;
        if (node instanceof ArgumentsLine) {
            List<Argument> args = ((ArgumentsLine) node).args;
            if (!args.isEmpty() && !args.get(0).nodes.isEmpty()) {
                NshNode first = args.get(0).nodes.get(0);
                if (first instanceof TokenNode) {
                    Token t = ((TokenNode) first).token;
                    if ("WORD".equals(t.type) || "$WORD".equals(t.type)) {
                        delimiter = String.valueOf(t.value);
                    } else if ("'".equals(t.type) || "\"".equals(t.type)) {
                        quoted = true;
                        delimiter = quotedTokenText(t);
                    }
                }
            }
        }
        if (delimiter == null || delimiter.isEmpty()) {
            delimiter = node == null ? "" : node.toString().trim();
        }
        if (delimiter.length() >= 2) {
            char first = delimiter.charAt(0);
            char last = delimiter.charAt(delimiter.length() - 1);
            if ((first == '\'' && last == '\'') || (first == '"' && last == '"')) {
                quoted = true;
                delimiter = delimiter.substring(1, delimiter.length() - 1);
            }
        }
        if (delimiter.isEmpty()) {
            throw new IllegalArgumentException("missing here-document delimiter");
        }
        return new HereDocTarget(delimiter, quoted, stripTabs);
    }

    private String quotedTokenText(Token token) {
        Object value = token.value;
        if (value instanceof String) {
            return (String) value;
        }
        StringBuilder sb = new StringBuilder();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item instanceof Token) {
                    Token t = (Token) item;
                    if ("STR".equals(t.type) || "WORD".equals(t.type) || "$WORD".equals(t.type)) {
                        sb.append(t.value);
                    } else {
                        sb.append(t.getImage());
                    }
                } else {
                    sb.append(item);
                }
            }
        }
        return sb.toString();
    }

    private NshCommandNode ofBinOp(Token sep, NshCommandNode a, NshCommandNode b) {
        if (sep == null) {
            sep = new Token("NEWLINE", "\n", "\n");
        }
        SequenceCommand s = new SequenceCommand(sep);
        s.add(a);
        s.add(b);
        return s;
    }

    public NshNode readNode() {
        return readNodeL0();
    }

    public NshCommandNode readScriptPar() {
        Token u = getLexer().peekToken();
        if (u == null) {
            return null;
        }
        if (u.type.equals("(")) {
            getLexer().nextToken();
            NshNode n = readScript();
            u = getLexer().peekToken();
            if (u == null || u.type.equals(")")) {
                if (u != null) {
                    getLexer().nextToken();
                }
                return new Par(n);
            }
            return new Par(n);
        }
        return null;
    }

    private NshCommandNode readDoubleBracket() {
        expect("[[");
        List<Token> tokens = new ArrayList<>();
        while (true) {
            Token t = getLexer().nextToken();
            if (t == null) {
                throw new IllegalArgumentException("unterminated [[ expression");
            }
            if ("]]".equals(t.type)) {
                break;
            }
            if (!t.isWhite() && !t.isNewline()) {
                tokens.add(t);
            }
        }
        return new DoubleBracketNode(tokens);
    }

    private NshCommandNode readArithmeticCommand() {
        Token t = expect("((");
        StringBuilder expr = new StringBuilder();
        if (t.value instanceof List) {
            for (Object item : (List<?>) t.value) {
                if (item instanceof Token) {
                    Token sub = (Token) item;
                    if (!sub.isWhite() && !sub.isNewline()) {
                        if ("$WORD".equals(sub.type)) {
                            expr.append(sub.value);
                        } else {
                            expr.append(sub.getImage());
                        }
                    }
                }
            }
        }
        return new ArithmeticCommandNode(expr.toString());
    }

    public ArgumentsLine readScriptLine() {
        List<Argument> a = new ArrayList<>();
        while (true) {
            Token t = getLexer().peekToken();
            if (t == null) {
                break;
            }
            if (a.isEmpty() && isCommandKeyword(t.type)) {
                break;
            }
            if (isFdRedirectToken(t.type)) {
                break;
            }
            boolean exit = false;
            switch (t.type) {
                case "NEWLINE":
                case ";":
                case ";;&":
                case ";;":
                case ";&":
                case "&":
                case "&&":
                case "<":
                case "<<":
                case "<<-":
                case ">":
                case ">>":
                case "&<":
                case "&>":
                case "&<<":
                case "&>>":
                case "&1>":
                case "&1>>":
                case "&2>":
                case "&2>>":
                case "1>":
                case "1>>":
                case "2>":
                case "2>>":
                case "2>&1":
                case "1>&2":
                case "2>&-":
                case "1>&-":
                case ">&2":
                case ">&1":
                case "<&0":
                case "#":
                case "|":
                case "|&":
                case "||":
                case ")":
                case "}": {
                    exit = true;
                    break;
                }
            }
            if (exit) {
                break;
            }
            if (t.isWhite()) {
                getLexer().nextToken();
                //ignore
            } else {
                Argument aa = readArgument();
                if (aa != null) {
                    a.add(aa);
                } else {
                    throw new IllegalArgumentException("Unexpected " + aa);
                }
            }
        }
        if (a.isEmpty()) {
            return null;
        }
        return new ArgumentsLine(a);
    }

    public NshCommandNode readScript() {
        return readScriptL5();
    }

    public Comments readComments() {
        List<Token> ok = new ArrayList<>();
        while (true) {
            Token t = getLexer().peekToken();
            if (t == null) {
                break;
            }
            if (t.isSharp()) {
                getLexer().nextToken();
                ok.add(t);
            } else {
                break;
            }
        }
        if (ok.isEmpty()) {
            return null;
        }
        return new Comments(ok);
    }

    public Argument readArgument() {
        List<NshNode> a = new ArrayList<>();
        while (true) {
            Token t = getLexer().peekToken();
            if (t == null || t.isNewline() || t.isSemiColon()) {
                break;
            }
            if (isFdRedirectToken(t.type)) {
                return a.isEmpty() ? null : new Argument(a);
            }
            switch (t.type) {
                case "&":
                case "&&":
                case "|":
                case "|&":
                case "||":
                case "<":
                case "<<":
                case "<<-":
                case ">":
                case ">>":
                case "&<":
                case "&>":
                case "&<<":
                case "&>>":
                case "&1>":
                case "&1>>":
                case "&2>":
                case "&2>>":
                case "1>":
                case "1>>":
                case "2>":
                case "2>>":
                case "2>&1":
                case "1>&2":
                case "2>&-":
                case "1>&-":
                case ">&2":
                case ">&1":
                case "<&0":
                case ";;&":
                case ";;":
                case ";&":
                case ")":
                case "}": {
                    return a.isEmpty() ? null : new Argument(a);
                }
            }
            if (t.isSharp()) {
                if (!a.isEmpty()) {
                    break;
                }
            }
            NshNode n = readNode();
            if (n == null) {
                break;
            }
            if (n instanceof WhiteNode) {
                break;
            }
            a.add(n);
        }
        if (a.isEmpty()) {
            return null;
        }
        return new Argument(a);
//        List<NutsToken> ok = new ArrayList<>();
//        boolean loop = true;
//        while (loop) {
//            NutsToken t = shellParser2.lexer().peedToken();
//            if (t == null) {
//                break;
//            }
//            switch (t.type) {
//                case "WORD":
//                case "$WORD":
//                case "$(":
//                case "$((":
//                case "${":
//                case "(":
//                case "{":
//                case "=":
//                case ":":
//                case "\"":
//                case "'":
//                case "`": {
//                    shellParser2.lexer().nextToken();
//                    ok.add(t);
//                    break;
//                }
//                default: {
//                    loop = false;
//                    break;
//                }
//            }
//        }
//        if (ok.isEmpty()) {
//            return null;
//        }
//        return new Argument(ok);
    }

    public static String evalTokenString(Token token, NshContext context) {
        NGlob g = NGlob.of();
        switch (token.type) {
            case "WORD": {
                return token.value.toString();
            }
            case "$WORD": {
                String s = (String) token.value;
                switch (s) {
                    case "0": {
                        return g.escape(context.getServiceName());
                    }
                    case "1":
                    case "2":
                    case "3":
                    case "4":
                    case "5":
                    case "6":
                    case "7":
                    case "8":
                    case "9": {
                        return g.escape(context.getArg(Integer.parseInt(s) - 1));
                    }
                    case "?": {
                        return g.escape(String.valueOf(context.getLastResult().getCode()));
                    }
                    case "#": {
                        return g.escape(String.valueOf(context.getArgsCount()));
                    }
                    case "@":
                    case "*": {
                        StringBuilder sb = new StringBuilder();
                        for (String arg : context.getArgsList()) {
                            if (sb.length() > 0) {
                                sb.append(' ');
                            }
                            sb.append(arg);
                        }
                        return sb.toString();
                    }
                    case "$": {
                        String runtime = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
                        int at = runtime.indexOf('@');
                        return g.escape(at > 0 ? runtime.substring(0, at) : runtime);
                    }
                    case "!": {
                        net.thevpc.nsh.jobs.NshJob job = context.nsh().getJobManager().last();
                        return job == null ? "" : String.valueOf(job.getId());
                    }
                    case "-": {
                        return "";
                    }
                    default: {
                        if (context.nsh().getOptions().isNounset() && context.vars().findVar(s) == null) {
                            context.err().println(NMsg.ofC("%s: unbound variable", s));
                            throw new NshQuitException(1);
                        }
                        String y = context.vars().get(s, "");
                        return y;
                    }
                }
            }
            case "$((": {
                List<Token> subTokens = new ArrayList<>((Collection<? extends Token>) token.value);
                StringBuilder expr = new StringBuilder();
                for (Token sub : subTokens) {
                    if (!sub.isWhite() && !sub.isNewline()) {
                        if ("$WORD".equals(sub.type)) {
                            expr.append(sub.value);
                        } else {
                            expr.append(sub.getImage());
                        }
                    }
                }
                return String.valueOf(evalArithmetic(expr.toString(), context));
            }
            case "<(": {
                List<Token> subTokens = new ArrayList<>((Collection<? extends Token>) token.value);
                if (subTokens.isEmpty()) {
                    return "";
                }
                Yaccer yy2 = new Yaccer(new PreloadedLexer(subTokens));
                NshCommandNode subCommand = yy2.readScript();
                if (subCommand == null) {
                    return "";
                }
                net.thevpc.nuts.io.NPath temp = net.thevpc.nuts.io.NPath.ofTempFile();
                try (OutputStream os = temp.getOutputStream(); PrintStream ps = new PrintStream(os)) {
                    NshContext c2 = context.nsh().createNewContext(context);
                    c2.setOut(ps);
                    context.nsh().evalNode(subCommand, c2);
                    ps.flush();
                } catch (java.io.IOException ex) {
                    throw new NshException(NMsg.ofC("%s", ex), ex, 1);
                }
                return NGlob.of().escape(temp.toString());
            }
            case ">(": {
                List<Token> subTokens = new ArrayList<>((Collection<? extends Token>) token.value);
                if (subTokens.isEmpty()) {
                    return "";
                }
                Yaccer yy2 = new Yaccer(new PreloadedLexer(subTokens));
                NshCommandNode subCommand = yy2.readScript();
                if (subCommand == null) {
                    return "";
                }
                net.thevpc.nuts.io.NPath temp = net.thevpc.nuts.io.NPath.ofTempFile();
                context.nsh().registerOutputProcessSubstitution(subCommand, temp, context);
                return NGlob.of().escape(temp.toString());
            }
            case "`":
            case "$(": {
                List<Token> subTokens = new ArrayList<>((Collection<? extends Token>) token.value);
                if (subTokens.isEmpty()) {
                    return "";
                }
                Yaccer yy2 = new Yaccer(new PreloadedLexer(subTokens));
                NshCommandNode subCommand = yy2.readScript();
                if (subCommand == null) {
                    //all are comments perhaps!
                    return "";
                }
                return g.escape(context.nsh().getEvaluator().evalCommandAndReturnString(subCommand, context));
            }
            case "\"": {
                List<Token> s = (List<Token>) token.value;
                StringBuilder sb = new StringBuilder();
                for (Token token2 : s) {
                    sb.append(evalTokenString(token2, context));
                }
                return sb.toString();
            }
            case "'": {
                if (token.value instanceof String) {
                    return (String) token.value;
                }
                StringBuilder sb = new StringBuilder();
                for (Token t : ((List<Token>) token.value)) {
                    sb.append(evalTokenString(t, context));
                }
                return sb.toString();
            }
            case "STR": {
                return (String) token.value;
            }
            case "${": {
                List<Token> values = (List<Token>) token.value;
                return evalCurlBracket(values, context);
            }
            default: {
                return (String) token.value;
            }
        }
    }


    public static long evalArithmetic(String expr, NshContext context) {
        return NshArithmetic.evaluate(expr,
                name -> {
                    String s = context.vars().get(name, "0");
                    try {
                        return Long.parseLong(s == null || s.trim().isEmpty() ? "0" : s.trim());
                    } catch (NumberFormatException ex) {
                        return 0L;
                    }
                },
                (name, value) -> context.vars().set(name, String.valueOf(value))
        );
    }

    private static String[] globstarExpand(String value, NshContext context) {
        String absPattern = value;
        if (!NPath.of(value).isAbsolute()) {
            absPattern = context.getDirectory();
            if (!absPattern.endsWith("/")) {
                absPattern += "/";
            }
            absPattern += value;
        }
        absPattern = absPattern.replace('\\', '/');
        while (absPattern.contains("//")) {
            absPattern = absPattern.replace("//", "/");
        }
        String[] segments = absPattern.split("/", -1);
        StringBuilder base = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i];
            if (seg.indexOf('*') >= 0 || seg.indexOf('?') >= 0 || seg.indexOf('[') >= 0
                    || containsExtglob(seg)) {
                break;
            }
            if (i > 0) {
                base.append('/');
            }
            base.append(seg);
        }
        String baseDir = base.length() == 0 ? "/" : base.toString();
        if (baseDir.isEmpty()) {
            baseDir = "/";
        }
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(globstarRegex(absPattern));
        List<String> result = new ArrayList<>();
        try {
            for (NPath p : NPath.of(baseDir).walk().toList()) {
                String s = p.toString().replace('\\', '/');
                if (pattern.matcher(s).matches()) {
                    result.add(s);
                }
            }
        } catch (Exception ex) {
            return new String[0];
        }
        java.util.Collections.sort(result);
        return result.toArray(new String[0]);
    }

    private static String globstarRegex(String pattern) {
        return "^" + globstarBody(pattern) + "$";
    }

    private static String globstarBody(String pattern) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '*') {
                if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '*') {
                    i += 2;
                    if (i < pattern.length() && pattern.charAt(i) == '/') {
                        sb.append("(?:[^/]+/)*");
                        i++;
                    } else {
                        sb.append(".*");
                    }
                } else {
                    sb.append("[^/]*");
                    i++;
                }
            } else if (c == '?') {
                sb.append("[^/]");
                i++;
            } else if (c == '[') {
                int end = pattern.indexOf(']', i + 1);
                if (end < 0) {
                    sb.append("\\[");
                    i++;
                } else {
                    String cls = pattern.substring(i, end + 1);
                    if (cls.startsWith("[!")) {
                        cls = "[^" + cls.substring(2);
                    }
                    sb.append(cls);
                    i = end + 1;
                }
            } else if ((c == '@' || c == '+' || c == '?' || c == '*' || c == '!')
                    && i + 1 < pattern.length() && pattern.charAt(i + 1) == '(') {
                int end = matchingParen(pattern, i + 2);
                if (end < 0) {
                    sb.append(java.util.regex.Pattern.quote(String.valueOf(c)));
                    i++;
                } else {
                    String inner = globstarBody(pattern.substring(i + 2, end));
                    switch (c) {
                        case '@':
                            sb.append("(?:").append(inner).append(")");
                            break;
                        case '+':
                            sb.append("(?:").append(inner).append(")+");
                            break;
                        case '?':
                            sb.append("(?:").append(inner).append(")?");
                            break;
                        case '*':
                            sb.append("(?:").append(inner).append(")*");
                            break;
                        case '!':
                            sb.append("(?!(?:").append(inner).append(")$).*");
                            break;
                        default:
                            break;
                    }
                    i = end + 1;
                }
            } else if (c == '\\' && i + 1 < pattern.length()) {
                sb.append(java.util.regex.Pattern.quote(String.valueOf(pattern.charAt(i + 1))));
                i += 2;
            } else {
                sb.append(java.util.regex.Pattern.quote(String.valueOf(c)));
                i++;
            }
        }
        return sb.toString();
    }

    private static boolean globMatch(String pattern, String value, NshContext context) {
        if (pattern.indexOf('\\') >= 0) {
            return java.util.regex.Pattern.compile(translateGlob(pattern)).matcher(value).matches();
        }
        if (!context.nsh().getOptions().isExtglob() || !containsExtglob(pattern)) {
            return NGlob.of().toPattern(pattern).matcher(value).matches();
        }
        return java.util.regex.Pattern.compile(translateGlob(pattern)).matcher(value).matches();
    }

    private static boolean looksLikeGlob(String s) {
        return s.indexOf('*') >= 0 || s.indexOf('?') >= 0 || s.indexOf('[') >= 0 || containsExtglob(s);
    }

    private static boolean containsExtglob(String p) {
        for (int i = 0; i + 1 < p.length(); i++) {
            char c = p.charAt(i);
            if ((c == '@' || c == '+' || c == '?' || c == '*' || c == '!') && p.charAt(i + 1) == '(') {
                return true;
            }
        }
        return false;
    }

    private static String translateGlob(String pattern) {
        StringBuilder sb = new StringBuilder("(?:");
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '\\' && i + 1 < pattern.length()) {
                sb.append(java.util.regex.Pattern.quote(String.valueOf(pattern.charAt(i + 1))));
                i += 2;
            } else if ((c == '@' || c == '+' || c == '?' || c == '*' || c == '!')
                    && i + 1 < pattern.length() && pattern.charAt(i + 1) == '(') {
                int end = matchingParen(pattern, i + 2);
                if (end < 0) {
                    sb.append(java.util.regex.Pattern.quote(String.valueOf(c)));
                    i++;
                } else {
                    String inner = translateGlobBody(pattern.substring(i + 2, end));
                    switch (c) {
                        case '@':
                            sb.append("(?:").append(inner).append(")");
                            break;
                        case '+':
                            sb.append("(?:").append(inner).append(")+");
                            break;
                        case '?':
                            sb.append("(?:").append(inner).append(")?");
                            break;
                        case '*':
                            sb.append("(?:").append(inner).append(")*");
                            break;
                        case '!':
                            sb.append("(?!(?:").append(inner).append(")$).*");
                            break;
                        default:
                            break;
                    }
                    i = end + 1;
                }
            } else if (c == '*') {
                sb.append(".*");
                i++;
            } else if (c == '?') {
                sb.append('.');
                i++;
            } else if (c == '[') {
                int end = pattern.indexOf(']', i + 1);
                if (end < 0) {
                    sb.append("\\[");
                    i++;
                } else {
                    String cls = pattern.substring(i, end + 1);
                    if (cls.startsWith("[!")) {
                        cls = "[^" + cls.substring(2);
                    }
                    sb.append(cls);
                    i = end + 1;
                }
            } else if (c == '|') {
                sb.append('|');
                i++;
            } else {
                sb.append(java.util.regex.Pattern.quote(String.valueOf(c)));
                i++;
            }
        }
        return sb.append(")$").toString();
    }

    private static String translateGlobBody(String pattern) {
        String r = translateGlob(pattern);
        return r.substring(3, r.length() - 2);
    }

    private static int matchingParen(String s, int from) {
        int depth = 1;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String escapePatternLiteral(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\':
                case '*':
                case '?':
                case '[':
                case ']':
                case '@':
                case '+':
                case '!':
                case '(':
                case ')':
                case '|':
                case '{':
                case '}':
                    sb.append('\\');
                    break;
                default:
                    break;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String escapeRegexLiteral(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\':
                case '.':
                case '^':
                case '$':
                case '|':
                case '?':
                case '*':
                case '+':
                case '(':
                case ')':
                case '[':
                case ']':
                case '{':
                case '}':
                    sb.append('\\');
                    break;
                default:
                    break;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String evalCurlBracket(List<Token> raw, NshContext context) {
        List<Token> values = new ArrayList<>();
        for (Token t : raw) {
            if (!t.isWhite() && !t.isNewline()) {
                values.add(t);
            }
        }
        if (values.isEmpty()) {
            throw new IllegalArgumentException("bad substitution");
        }
        boolean length = false;
        boolean indirect = false;
        int pos = 0;
        if ("#".equals(values.get(pos).type)) {
            length = true;
            pos++;
        }
        if (pos < values.size() && "!".equals(values.get(pos).type)) {
            indirect = true;
            pos++;
        }
        if (pos >= values.size()) {
            throw new IllegalArgumentException("bad substitution");
        }
        Token nameToken = values.get(pos++);
        String name = String.valueOf(nameToken.value);
        if (name.startsWith("!")) {
            indirect = true;
            name = name.substring(1);
        }
        String embeddedOperator = "";
        for (int i = 1; i < name.length(); i++) {
            char nc = name.charAt(i);
            if (nc == '-' || nc == '%' || nc == '/') {
                embeddedOperator = name.substring(i);
                name = name.substring(0, i);
                break;
            }
        }
        boolean all = false;
        int index = -1;
        String assocKey = null;
        if (pos < values.size() && "[".equals(values.get(pos).type)) {
            pos++;
            if (pos < values.size()) {
                Token idx = values.get(pos++);
                if ("@".equals(idx.type) || "*".equals(idx.type)) {
                    all = true;
                } else {
                    String idxText = String.valueOf(idx.value);
                    try {
                        index = Integer.parseInt(idxText);
                    } catch (NumberFormatException ex) {
                        assocKey = idxText;
                    }
                }
            }
            if (pos < values.size() && "]".equals(values.get(pos).type)) {
                pos++;
            }
        }
        List<String> arr = context.vars().getArray(name);
        Map<String, String> assoc = context.vars().getAssocArray(name);
        String value;
        boolean unset;
        if (all) {
            if (assoc != null) {
                if (indirect) {
                    value = String.join(" ", assoc.keySet());
                } else {
                    value = String.join(" ", assoc.values());
                }
                unset = false;
            } else if (arr == null) {
                value = context.vars().findVar(name) == null ? null : String.valueOf(context.vars().get(name, ""));
                unset = value == null;
            } else {
                value = String.join(" ", arr);
                unset = false;
            }
        } else if (assocKey != null) {
            value = assoc == null ? null : assoc.get(assocKey);
            unset = value == null;
        } else if (index >= 0) {
            value = arr != null && index >= 0 && index < arr.size() ? arr.get(index)
                    : (arr == null ? String.valueOf(context.vars().get(name, "")) : "");
            unset = arr == null ? context.vars().findVar(name) == null : index >= arr.size();
        } else {
            value = context.vars().get(name, null);
            unset = value == null && !context.vars().isArray(name);
        }
        if (indirect && !all && assocKey == null && value != null && !value.isEmpty()) {
            name = value;
            arr = context.vars().getArray(name);
            value = context.vars().get(name, null);
            unset = value == null && !context.vars().isArray(name);
        }
        if (length) {
            if (all && assoc != null) {
                return String.valueOf(assoc.size());
            }
            if (all && arr != null) {
                return String.valueOf(arr.size());
            }
            return String.valueOf(value == null ? 0 : value.length());
        }
        String rest = embeddedOperator + rawExpansionText(values.subList(pos, values.size()), context);
        if (indirect && ("*".equals(rest) || "@".equals(rest)) && !all) {
            List<String> names = new ArrayList<>();
            for (String n : context.vars().getAllNames()) {
                if (n.startsWith(name)) {
                    names.add(n);
                }
            }
            return NGlob.of().escape(String.join(" ", names));
        }
        if (rest.isEmpty()) {
            return NGlob.of().escape(value == null ? "" : value);
        }
        boolean empty = value == null || value.isEmpty();
        char c0 = rest.charAt(0);
        if (c0 == ':' && rest.length() > 1 && "-=+?".indexOf(rest.charAt(1)) >= 0) {
            char op = rest.charAt(1);
            String word = rest.substring(2);
            boolean useDefault = unset || empty;
            return evalDefaultOperator(context, name, value, op, word, useDefault, true);
        }
        if ("-=+?".indexOf(c0) >= 0) {
            char op = c0;
            String word = rest.substring(1);
            return evalDefaultOperator(context, name, value, op, word, unset, false);
        }
        if (c0 == ':') {
            return substringExpansion(value == null ? "" : value, rest.substring(1), arr, all);
        }
        if (rest.startsWith("##") || rest.startsWith("#")) {
            boolean longest = rest.startsWith("##");
            String pattern = rest.substring(longest ? 2 : 1);
            String v = value == null ? "" : value;
            return NGlob.of().escape(trimPrefix(v, pattern, longest));
        }
        if (rest.startsWith("%%") || rest.startsWith("%")) {
            boolean longest = rest.startsWith("%%");
            String pattern = rest.substring(longest ? 2 : 1);
            String v = value == null ? "" : value;
            return NGlob.of().escape(trimSuffix(v, pattern, longest));
        }
        if (rest.startsWith("/")) {
            String v = value == null ? "" : value;
            return NGlob.of().escape(replacePattern(v, rest.substring(1)));
        }
        return NGlob.of().escape(value == null ? "" : value);
    }

    private static String evalDefaultOperator(NshContext context, String name, String value,
                                              char op, String word, boolean useDefault, boolean colon) {
        switch (op) {
            case '-':
                return NGlob.of().escape(useDefault ? word : (value == null ? "" : value));
            case '=':
                if (useDefault) {
                    context.vars().set(name, word);
                    return NGlob.of().escape(word);
                }
                return NGlob.of().escape(value == null ? "" : value);
            case '+':
                return useDefault ? "" : NGlob.of().escape(word);
            case '?':
                if (useDefault) {
                    throw new NshException(NMsg.ofC("%s: %s", name,
                            word.isEmpty() ? (colon ? "parameter null or not set" : "parameter not set") : word), 1);
                }
                return NGlob.of().escape(value == null ? "" : value);
            default:
                return NGlob.of().escape(value == null ? "" : value);
        }
    }

    private static String substringExpansion(String value, String spec, List<String> arr, boolean all) {
        String[] parts = spec.split(":", -1);
        int offset = parseInt(parts.length > 0 ? parts[0].trim() : "0", 0);
        Integer len = parts.length > 1 ? parseInt(parts[1].trim(), -1) : null;
        if (all && arr != null) {
            int from = offset < 0 ? Math.max(0, arr.size() + offset) : Math.min(offset, arr.size());
            int to = len == null ? arr.size() : Math.min(arr.size(), from + Math.max(0, len));
            return NGlob.of().escape(String.join(" ", arr.subList(from, to)));
        }
        int from = offset < 0 ? Math.max(0, value.length() + offset) : Math.min(offset, value.length());
        int to = len == null ? value.length() : Math.min(value.length(), from + Math.max(0, len));
        return NGlob.of().escape(value.substring(from, to));
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private static String trimPrefix(String value, String pattern, boolean longest) {
        NGlob g = NGlob.of();
        if (longest) {
            for (int i = value.length(); i >= 0; i--) {
                if (g.toPattern(pattern).matcher(value.substring(0, i)).matches()) {
                    return value.substring(i);
                }
            }
        } else {
            for (int i = 0; i <= value.length(); i++) {
                if (g.toPattern(pattern).matcher(value.substring(0, i)).matches()) {
                    return value.substring(i);
                }
            }
        }
        return value;
    }

    private static String trimSuffix(String value, String pattern, boolean longest) {
        NGlob g = NGlob.of();
        if (longest) {
            for (int i = 0; i <= value.length(); i++) {
                if (g.toPattern(pattern).matcher(value.substring(i)).matches()) {
                    return value.substring(0, i);
                }
            }
        } else {
            for (int i = value.length(); i >= 0; i--) {
                if (g.toPattern(pattern).matcher(value.substring(i)).matches()) {
                    return value.substring(0, i);
                }
            }
        }
        return value;
    }

    private static String replacePattern(String value, String spec) {
        boolean all = spec.startsWith("/");
        if (all) {
            spec = spec.substring(1);
        }
        boolean prefix = spec.startsWith("#");
        boolean suffix = spec.startsWith("%");
        if (prefix || suffix) {
            spec = spec.substring(1);
        }
        int slash = spec.indexOf('/');
        String pattern = slash < 0 ? spec : spec.substring(0, slash);
        String replacement = slash < 0 ? "" : spec.substring(slash + 1);
        if (prefix) {
            NGlob g = NGlob.of();
            for (int i = value.length(); i >= 0; i--) {
                if (g.toPattern(pattern).matcher(value.substring(0, i)).matches()) {
                    return replacement + value.substring(i);
                }
            }
            return value;
        }
        if (suffix) {
            NGlob g = NGlob.of();
            for (int i = 0; i <= value.length(); i++) {
                if (g.toPattern(pattern).matcher(value.substring(i)).matches()) {
                    return value.substring(0, i) + replacement;
                }
            }
            return value;
        }
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(NGlob.of().toPatternString(pattern));
        java.util.regex.Matcher m = p.matcher(value);
        StringBuffer sb = new StringBuffer();
        boolean found = false;
        while (m.find()) {
            if (m.start() == m.end() && found) {
                break;
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
            found = true;
            if (!all) {
                break;
            }
        }
        if (!found) {
            return value;
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String rawExpansionText(List<Token> tokens, NshContext context) {
        StringBuilder sb = new StringBuilder();
        for (Token t : tokens) {
            if (t.isWhite() || t.isNewline()) {
                continue;
            }
            switch (t.type) {
                case "WORD":
                case "STR":
                    sb.append(t.value);
                    break;
                case "$WORD":
                case "\"":
                case "'":
                    sb.append(evalTokenString(t, context));
                    break;
                default:
                    sb.append(t.getImage());
                    break;
            }
        }
        return sb.toString();
    }

    public static String evalNodeString(NshNode node, NshContext context) {
        if (node instanceof Comments) {
            return "";
        } else if (node instanceof TokenNode) {
            return ((TokenNode) node).evalString(context);
        }
        throw new RuntimeException("Error");
    }

    public class WhiteNode implements NshNode {
        Token token;

        public WhiteNode(Token token) {
            this.token = token;
        }

        @Override
        public String toString() {
            return String.valueOf(token.getImage());
        }
    }

    public class NewlineNode implements NshNode {
        Token token;

        public NewlineNode(Token token) {
            this.token = token;
        }

        @Override
        public String toString() {
            return String.valueOf(token.getImage());
        }
    }

    public static class TokenNode implements NshNode {
        Token token;

        public TokenNode(Token token) {
            this.token = token;
        }

        public String evalString(NshContext context) {
            return evalTokenString(token, context);
        }

        @Override
        public String toString() {
            return String.valueOf(token.getImage());
        }
    }


    public static class HereDocTarget implements NshCommandNode {
        private final String delimiter;
        private final boolean quoted;
        private final boolean stripTabs;
        private String body = "";

        public HereDocTarget(String delimiter, boolean quoted, boolean stripTabs) {
            this.delimiter = delimiter;
            this.quoted = quoted;
            this.stripTabs = stripTabs;
        }

        public String getDelimiter() {
            return delimiter;
        }

        public boolean isQuoted() {
            return quoted;
        }

        public boolean isStripTabs() {
            return stripTabs;
        }

        public String getBody() {
            return body;
        }

        public void setBody(String body) {
            this.body = body == null ? "" : body;
        }

        @Override
        public int eval(NshContext context) {
            return 0;
        }

        @Override
        public String toString() {
            return "<<" + delimiter;
        }
    }

    public static class ArithmeticCommandNode implements NshCommandNode {
        private final String expression;

        public ArithmeticCommandNode(String expression) {
            this.expression = expression;
        }

        @Override
        public int eval(NshContext context) {
            return evalArithmetic(expression, context) == 0 ? 1 : 0;
        }

        @Override
        public String toString() {
            return "((" + expression + "))";
        }
    }

    public static class DoubleBracketNode implements NshCommandNode {
        private final List<Token> tokens;

        public DoubleBracketNode(List<Token> tokens) {
            this.tokens = tokens;
        }

        @Override
        public int eval(NshContext context) {
            List<String> terms = new ArrayList<>();
            for (int i = 0; i < tokens.size(); i++) {
                Token t = tokens.get(i);
                if ("=~".equals(t.type)) {
                    terms.add("=~");
                    StringBuilder pattern = new StringBuilder();
                    int j = i + 1;
                    while (j < tokens.size()) {
                        Token pt = tokens.get(j);
                        if (isBracketLogicalToken(pt)) {
                            break;
                        }
                        if ("'".equals(pt.type) || "\"".equals(pt.type)) {
                            pattern.append(escapeRegexLiteral(evalTokenString(pt, context)));
                        } else {
                            pattern.append(tokenRawText(pt));
                        }
                        j++;
                    }
                    terms.add(pattern.toString());
                    i = j - 1;
                } else if ("==".equals(t.type) || "=".equals(t.type) || "!=".equals(t.type)) {
                    terms.add(t.type);
                    StringBuilder pattern = new StringBuilder();
                    int j = i + 1;
                    int depth = 0;
                    while (j < tokens.size()) {
                        Token pt = tokens.get(j);
                        if (depth == 0 && isBracketLogicalToken(pt)) {
                            break;
                        }
                        if ("(".equals(pt.type)) {
                            depth++;
                        } else if (")".equals(pt.type)) {
                            if (depth == 0) {
                                break;
                            }
                            depth--;
                        }
                        if ("'".equals(pt.type) || "\"".equals(pt.type)) {
                            pattern.append(escapePatternLiteral(evalTokenString(pt, context)));
                        } else {
                            pattern.append(tokenRawText(pt));
                        }
                        j++;
                    }
                    terms.add(pattern.toString());
                    i = j - 1;
                } else if (isDoubleBracketOperator(t.type)) {
                    terms.add(t.type);
                } else {
                    terms.add(evalTokenString(t, context));
                }
            }
            ExprParser parser = new ExprParser(terms, context);
            return parser.parseOr() ? 0 : 1;
        }

        @Override
        public String toString() {
            return "[[ ... ]]";
        }
    }

    private static String tokenRawText(Token t) {
        switch (t.type) {
            case "WORD":
            case "STR":
            case "$WORD":
                return String.valueOf(t.value);
            case "\"":
            case "'":
                return t.getImage();
            default:
                return t.getImage();
        }
    }

    private static boolean isBracketLogicalToken(Token t) {
        if ("&&".equals(t.type) || "||".equals(t.type)) {
            return true;
        }
        if ("-a".equals(t.type) || "-o".equals(t.type)) {
            return true;
        }
        return t.isWord() && ("-a".equals(t.value) || "-o".equals(t.value));
    }

    private static boolean isDoubleBracketOperator(String type) {
        switch (type) {
            case "&&":
            case "||":
            case "!":
            case "(":
            case ")":
            case "==":
            case "=":
            case "!=":
            case "=~":
            case "<":
            case ">":
            case "-eq":
            case "-ne":
            case "-lt":
            case "-le":
            case "-gt":
            case "-ge":
            case "-nt":
            case "-ot":
            case "-ef":
            case "-n":
            case "-z":
            case "-b":
            case "-c":
            case "-d":
            case "-e":
            case "-f":
            case "-g":
            case "-G":
            case "-h":
            case "-k":
            case "-L":
            case "-N":
            case "-O":
            case "-p":
            case "-r":
            case "-s":
            case "-S":
            case "-t":
            case "-u":
            case "-w":
            case "-x":
            case "-v":
            case "-o":
            case "-a":
                return true;
            default:
                return false;
        }
    }

    private static class ExprParser {
        private final List<String> terms;
        private final NshContext context;
        private int pos;

        ExprParser(List<String> terms, NshContext context) {
            this.terms = terms;
            this.context = context;
        }

        boolean parseOr() {
            boolean v = parseAnd();
            while (match("||") || match("-o")) {
                boolean r = parseAnd();
                v = v || r;
            }
            return v;
        }

        boolean parseAnd() {
            boolean v = parseNot();
            while (match("&&") || match("-a")) {
                boolean r = parseNot();
                v = v && r;
            }
            return v;
        }

        boolean parseNot() {
            if (match("!")) {
                return !parseNot();
            }
            if (match("(")) {
                boolean v = parseOr();
                match(")");
                return v;
            }
            return parsePrimary();
        }

        boolean parsePrimary() {
            if (pos >= terms.size()) {
                return false;
            }
            String left = terms.get(pos++);
            if (isUnary(left) && pos < terms.size()) {
                String operand = terms.get(pos++);
                if ("-v".equals(left)) {
                    return context.vars().findVar(operand) != null;
                }
                if ("-o".equals(left)) {
                    switch (operand) {
                        case "pipefail":
                            return context.nsh().getOptions().isPipefail();
                        case "errexit":
                        case "e":
                            return context.nsh().getOptions().isErrExit();
                        case "nounset":
                        case "u":
                            return context.nsh().getOptions().isNounset();
                        case "xtrace":
                        case "x":
                            return context.nsh().getOptions().isXtrace();
                        default:
                            return false;
                    }
                }
                return test(left, operand);
            }
            if (pos < terms.size() && isBinary(terms.get(pos))) {
                String op = terms.get(pos++);
                if (pos >= terms.size()) {
                    return false;
                }
                String right = terms.get(pos++);
                return binary(left, op, right);
            }
            return !left.isEmpty();
        }

        private boolean isUnary(String s) {
            return "-n".equals(s) || "-z".equals(s) || "-b".equals(s) || "-c".equals(s)
                    || "-d".equals(s) || "-e".equals(s) || "-f".equals(s) || "-g".equals(s)
                    || "-G".equals(s) || "-h".equals(s) || "-k".equals(s) || "-L".equals(s)
                    || "-N".equals(s) || "-O".equals(s) || "-p".equals(s) || "-r".equals(s)
                    || "-s".equals(s) || "-S".equals(s) || "-t".equals(s) || "-u".equals(s)
                    || "-w".equals(s) || "-x".equals(s) || "-v".equals(s) || "-o".equals(s)
                    || "-a".equals(s);
        }

        private boolean isBinary(String s) {
            return "==".equals(s) || "=".equals(s) || "!=".equals(s) || "=~".equals(s)
                    || "<".equals(s) || ">".equals(s) || "-eq".equals(s) || "-ne".equals(s)
                    || "-lt".equals(s) || "-le".equals(s) || "-gt".equals(s) || "-ge".equals(s)
                    || "-nt".equals(s) || "-ot".equals(s) || "-ef".equals(s);
        }

        private boolean binary(String left, String op, String right) {
            switch (op) {
                case "==":
                case "=":
                    return (looksLikeGlob(right) || right.indexOf('\\') >= 0)
                            ? globMatch(right, left, context) : left.equals(right);
                case "!=":
                    return (looksLikeGlob(right) || right.indexOf('\\') >= 0)
                            ? !globMatch(right, left, context) : !left.equals(right);
                case "=~": {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile(right).matcher(left);
                    boolean found = m.find();
                    List<String> matches = new ArrayList<>();
                    if (found) {
                        for (int i = 0; i <= m.groupCount(); i++) {
                            matches.add(m.group(i));
                        }
                    }
                    context.vars().setArray("BASH_REMATCH", matches);
                    return found;
                }
                case "<":
                    return left.compareTo(right) < 0;
                case ">":
                    return left.compareTo(right) > 0;
                default:
                    return test(left, op, right);
            }
        }

        private boolean test(String... args) {
            List<String> command = new ArrayList<>();
            command.add("test");
            command.addAll(Arrays.asList(args));
            try {
                int code = context.nsh().executePreparedCommand(
                        command.toArray(new String[0]),
                        true, false, true, true, context
                );
                return code == 0;
            } catch (NExecutionException ex) {
                return ex.exitCode() == 0;
            }
        }

        private boolean match(String s) {
            if (pos < terms.size() && s.equals(terms.get(pos))) {
                pos++;
                return true;
            }
            return false;
        }
    }

    public static class GroupNode implements NshCommandNode {
        private final NshCommandNode body;

        public GroupNode(NshCommandNode body) {
            this.body = body;
        }

        @Override
        public int eval(NshContext context) {
            return body == null ? 0 : context.nsh().evalNode(body, context);
        }

        @Override
        public String toString() {
            return "{ " + body + "; }";
        }
    }

    public static class FunctionDefNode implements NshCommandNode {
        private final String name;
        private final NshCommandNode body;
        private final String definition;

        public FunctionDefNode(String name, NshCommandNode body, String definition) {
            this.name = name;
            this.body = body;
            this.definition = definition;
        }

        @Override
        public int eval(NshContext context) {
            context.functions().declareFunction(new ScriptNshFunction(name, body, definition));
            return 0;
        }

        @Override
        public String toString() {
            return definition;
        }
    }

    public static class IfNode implements NshCommandNode {
        private final List<NshCommandNode[]> branches = new ArrayList<>();
        private NshCommandNode elseBody;

        public void addBranch(NshCommandNode condition, NshCommandNode body) {
            branches.add(new NshCommandNode[]{condition, body});
        }

        public void setElseBody(NshCommandNode elseBody) {
            this.elseBody = elseBody;
        }

        @Override
        public int eval(NshContext context) {
            for (NshCommandNode[] branch : branches) {
                if (branch[0] == null || context.nsh().evalNode(branch[0], context) == 0) {
                    return branch[1] == null ? 0 : context.nsh().evalNode(branch[1], context);
                }
            }
            return elseBody == null ? 0 : context.nsh().evalNode(elseBody, context);
        }

        @Override
        public String toString() {
            return "if";
        }
    }

    public static class WhileNode implements NshCommandNode {
        private final NshCommandNode condition;
        private final NshCommandNode body;
        private final boolean until;

        public WhileNode(NshCommandNode condition, NshCommandNode body, boolean until) {
            this.condition = condition;
            this.body = body;
            this.until = until;
        }

        @Override
        public int eval(NshContext context) {
            int status = 0;
            net.thevpc.nsh.eval.NshControlFlow.enterLoop(context);
            try {
                while (true) {
                    int conditionStatus = condition == null ? 0 : context.nsh().evalNode(condition, context);
                    boolean run = until ? conditionStatus != 0 : conditionStatus == 0;
                    if (!run) {
                        return status;
                    }
                    try {
                        status = body == null ? 0 : context.nsh().evalNode(body, context);
                    } catch (NshBreakException e) {
                        if (e.getLevels() > 1) {
                            throw new NshBreakException(e.getLevels() - 1);
                        }
                        return status;
                    } catch (NshContinueException e) {
                        if (e.getLevels() > 1) {
                            throw new NshContinueException(e.getLevels() - 1);
                        }
                    }
                }
            } finally {
                net.thevpc.nsh.eval.NshControlFlow.exitLoop(context);
            }
        }

        @Override
        public String toString() {
            return until ? "until" : "while";
        }
    }

    public static class ForNode implements NshCommandNode {
        private final String name;
        private final NshCommandNode values;
        private final NshCommandNode body;

        public ForNode(String name, NshCommandNode values, NshCommandNode body) {
            this.name = name;
            this.values = values;
            this.body = body;
        }

        @Override
        public int eval(NshContext context) {
            List<String> items = new ArrayList<>();
            if (values instanceof NshCmdLineNode) {
                for (NshArgumentNode arg : (NshCmdLineNode) values) {
                    items.addAll(Arrays.asList(arg.evalString(context)));
                }
            } else if (values == null) {
                items.addAll(context.getArgsList());
            }
            int status = 0;
            net.thevpc.nsh.eval.NshControlFlow.enterLoop(context);
            try {
                for (String item : items) {
                    context.vars().set(name, item);
                    try {
                        status = body == null ? 0 : context.nsh().evalNode(body, context);
                    } catch (NshBreakException e) {
                        if (e.getLevels() > 1) {
                            throw new NshBreakException(e.getLevels() - 1);
                        }
                        return status;
                    } catch (NshContinueException e) {
                        if (e.getLevels() > 1) {
                            throw new NshContinueException(e.getLevels() - 1);
                        }
                    }
                }
            } finally {
                net.thevpc.nsh.eval.NshControlFlow.exitLoop(context);
            }
            return status;
        }

        @Override
        public String toString() {
            return "for " + name;
        }
    }

    public static class CaseNode implements NshCommandNode {
        private final NshArgumentNode subject;
        private final List<Object[]> branches = new ArrayList<>();

        public CaseNode(NshArgumentNode subject) {
            this.subject = subject;
        }

        public void addBranch(List<String> patterns, NshCommandNode body, int mode) {
            branches.add(new Object[]{patterns, body, mode});
        }

        @Override
        public int eval(NshContext context) {
            String[] values = subject == null ? new String[]{""} : subject.evalString(context);
            String value = values.length == 0 ? "" : values[0];
            boolean runNext = false;
            int status = 0;
            for (Object[] branch : branches) {
                List<String> patterns = (List<String>) branch[0];
                boolean execute = runNext;
                if (!execute) {
                    for (String pattern : patterns) {
                        if (globMatch(pattern, value, context)) {
                            execute = true;
                            break;
                        }
                    }
                }
                if (execute) {
                    NshCommandNode body = (NshCommandNode) branch[1];
                    status = body == null ? 0 : context.nsh().evalNode(body, context);
                    int mode = (Integer) branch[2];
                    if (mode == 1) {
                        runNext = true;
                        continue;
                    }
                    if (mode == 2) {
                        runNext = false;
                        continue;
                    }
                    return status;
                }
            }
            return status;
        }

        @Override
        public String toString() {
            return "case";
        }
    }

    public static class SequenceCommand implements NshCommandNode {
        Token op;
        List<NshCommandNode> items = new ArrayList<>();

        public SequenceCommand(Token op) {
            this.op = op;
        }

        public void add(NshCommandNode a) {
            if (a instanceof SequenceCommand) {
                items.addAll(((SequenceCommand) a).items);
            } else {
                items.add(a);
            }
        }

        @Override
        public int eval(NshContext context) {
            int i = 0;
            for (NshCommandNode item : items) {
                i = context.nsh().evalNode(item, context);
                if (i != 0 && context.nsh().getOptions().isErrExit()) {
                    break;
                }
            }
            return i;
        }
    }

    public static class ArgumentsLine implements NshCmdLineNode {
        List<Argument> args;

        public ArgumentsLine(List<Argument> args) {
            this.args = args;
        }

        public List<Argument> getArgs() {
            return args;
        }

        @Override
        public Iterator<NshArgumentNode> iterator() {
            return (Iterator) args.iterator();
        }

        @Override
        public int eval(NshContext context) {
            Nsh shell = context.nsh();
            ArrayList<String> cmds = new ArrayList<String>();
            Map<String, String> usingItems = new LinkedHashMap<>();
            List<Argument> args2 = new ArrayList<>(args);
            boolean source = false;
            if (args2.size() > 0) {
                Argument arg = args2.get(0);
                List<NshNode> anodes = arg.nodes;
                if (anodes.size() == 1
                        && anodes.get(0) instanceof TokenNode && ((TokenNode) anodes.get(0)).token.isDot()
                ) {
                    source = true;
                    args2.remove(0);
                }
            }
            if (!source) {
                while (args2.size() > 0) {
                    Argument arg = args2.get(0);
                    List<NshNode> anodes = arg.nodes;
                    if (anodes.size() >= 4
                            && anodes.get(0) instanceof TokenNode && ((TokenNode) anodes.get(0)).token.isWord()
                            && anodes.get(1) instanceof TokenNode && "[".equals(((TokenNode) anodes.get(1)).token.type)) {
                        int close = -1;
                        for (int i = 2; i < anodes.size(); i++) {
                            if (anodes.get(i) instanceof TokenNode && "]".equals(((TokenNode) anodes.get(i)).token.type)) {
                                close = i;
                                break;
                            }
                        }
                        if (close > 2 && close + 2 < anodes.size()
                                && anodes.get(close + 1) instanceof TokenNode
                                && ((TokenNode) anodes.get(close + 1)).token.isEquals()) {
                            String varName = ((TokenNode) anodes.get(0)).evalString(context);
                            String index = new Argument(anodes.subList(2, close)).evalString(context)[0];
                            String value = new Argument(anodes.subList(close + 2, anodes.size())).evalString(context)[0];
                            if (context.vars().isAssocArray(varName)) {
                                context.vars().setAssocElement(varName, index, value);
                                args2.remove(0);
                                continue;
                            }
                            try {
                                context.vars().setArrayElement(varName, Integer.parseInt(index), value);
                                args2.remove(0);
                                continue;
                            } catch (NumberFormatException ex) {
                                context.vars().setAssocElement(varName, index, value);
                                args2.remove(0);
                                continue;
                            }
                        }
                    }
                    if (anodes.size() >= 4
                            && anodes.get(0) instanceof TokenNode && ((TokenNode) anodes.get(0)).token.isWord()
                            && anodes.get(1) instanceof TokenNode && "+".equals(((TokenNode) anodes.get(1)).token.type)
                            && anodes.get(2) instanceof TokenNode && ((TokenNode) anodes.get(2)).token.isEquals()) {
                        String varName = ((TokenNode) anodes.get(0)).evalString(context);
                        if (anodes.get(3) instanceof Par) {
                            List<String> appended = new ArrayList<>();
                            Par par = (Par) anodes.get(3);
                            if (par.element instanceof ArgumentsLine) {
                                for (Argument av : ((ArgumentsLine) par.element).args) {
                                    appended.addAll(Arrays.asList(av.evalString(context)));
                                }
                            }
                            List<String> old = context.vars().getArray(varName);
                            if (old == null) {
                                old = new ArrayList<>();
                            }
                            old.addAll(appended);
                            context.vars().setArray(varName, old);
                        } else {
                            String old = context.vars().get(varName, "");
                            String append = new Argument(anodes.subList(3, anodes.size())).evalString(context)[0];
                            context.vars().set(varName, old + append);
                        }
                        args2.remove(0);
                        continue;
                    }
                    if (anodes.size() >= 3
                            && anodes.get(0) instanceof TokenNode && ((TokenNode) anodes.get(0)).token.isWord()
                            && anodes.get(1) instanceof TokenNode && ((TokenNode) anodes.get(1)).token.isEquals()
                            && anodes.get(2) instanceof Par) {
                        String varName = ((TokenNode) anodes.get(0)).evalString(context);
                        Par par = (Par) anodes.get(2);
                        List<String> values = new ArrayList<>();
                        java.util.Map<String, String> assocValues = new java.util.LinkedHashMap<>();
                        boolean assocSyntax = false;
                        if (par.element instanceof ArgumentsLine) {
                            for (Argument av : ((ArgumentsLine) par.element).args) {
                                for (String s : av.evalString(context)) {
                                    if (s.startsWith("[") && s.contains("]=")) {
                                        int rb = s.indexOf("]=");
                                        assocValues.put(s.substring(1, rb), s.substring(rb + 2));
                                        assocSyntax = true;
                                    } else {
                                        values.add(s);
                                    }
                                }
                            }
                        }
                        if (assocSyntax) {
                            context.vars().setAssocArray(varName, assocValues);
                        } else {
                            context.vars().setArray(varName, values);
                        }
                        args2.remove(0);
                        continue;
                    }
                    if (anodes.size() >= 2
                            && anodes.get(0) instanceof TokenNode && ((TokenNode) anodes.get(0)).token.isWord()
                            && anodes.get(1) instanceof TokenNode && ((TokenNode) anodes.get(1)).token.isEquals()
                    ) {
                        String varName = ((TokenNode) anodes.get(0)).evalString(context);
                        String[] varValues = (anodes.size() > 2) ? new Argument(anodes.subList(2, anodes.size())).evalString(context) : new String[]{""};
                        usingItems.put(varName, String.join(" ", varValues));
                        args2.remove(0);
                    } else {
                        break;
                    }
                }
            }
            for (Argument arg : args2) {
                cmds.addAll(Arrays.asList(arg.evalString(context)));
            }
            if (source) {
                cmds.add(0, "source");
                int code = shell.executePreparedCommand(cmds.toArray(new String[0]), true, true, true, context);
                shell.runPendingProcessSubstitutions();
                return code;
            } else {
                if (cmds.isEmpty() || (cmds.size() == 1 && cmds.get(0).isEmpty())) {
                    if (!usingItems.isEmpty()) {
                        context.vars().set((Map) usingItems);
                    }
                } else {
                    if (!usingItems.isEmpty()) {
                        context = shell.createNewContext(context);
                        context.vars().set(context.vars());
                        context.vars().set((Map) usingItems);
                    }
                    int code = shell.executePreparedCommand(cmds.toArray(new String[0]), true, true, true, context);
                    shell.runPendingProcessSubstitutions();
                    return code;
                }
            }
            return 0;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < args.size(); i++) {
                Argument arg = args.get(i);
                if (i > 0) {
                    sb.append(" ");
                }
                sb.append(arg);
            }
            return sb.toString();
        }
    }

    public class Par implements NshCommandNode {
        NshNode element;

        public Par(NshNode element) {
            this.element = element;
        }

        @Override
        public int eval(NshContext context) {
            return context.nsh().evalNode(
                    ((NshCommandNode) element),
                    context
            );
        }

        @Override
        public String toString() {
            return "(" + element + ')';
        }
    }

    public class UnOpSuffix implements NshCommandNode {
        NshNode a;
        Token op;

        public UnOpSuffix(NshNode a, Token op) {
            this.a = a;
            this.op = op;
        }

        @Override
        public String toString() {
            return a +
                    " " + op;
        }

        @Override
        public int eval(NshContext context) {
            return context.nsh().getEvaluator().evalSuffixOperation(
                    op.type,
                    (NshCommandNode) a,
                    context
            );
        }
    }

    public class CommentedNode implements NshCommandNode {
        NshNode a;
        List<Comments> comments = new ArrayList<>();

        public CommentedNode(NshNode a, Comments comments) {
            if (a instanceof CommentedNode) {
                this.a = ((CommentedNode) a).a;
                this.comments.add(comments);
                this.comments.addAll(((CommentedNode) a).comments);
            } else {
                this.a = a;
                this.comments.add(comments);
            }
        }

        @Override
        public int eval(NshContext context) {
            if (a != null) {
                return context.nsh().evalNode(
                        ((NshCommandNode) a), context
                );
            }
            return 0;
        }

        @Override
        public String toString() {
            return a.toString();
        }
    }

    public class UnOpPrefix implements NshCommandNode {
        NshNode a;
        Token op;

        public UnOpPrefix(Token op, NshNode a) {
            this.a = a;
            this.op = op;
        }

        @Override
        public String toString() {
            return op + " " + a;
        }

        @Override
        public int eval(NshContext context) {
            switch (op.type) {
                case "!": {
                    int r = context.nsh().evalNode(((NshCommandNode) a), context);
                    return r == 0 ? 1 : 0;
                }
            }
            throw new NIllegalArgumentException(NMsg.ofC("not yet implemented UnOpPrefix %s", op.image));
        }
    }

    public class FdRedirectNode implements NshCommandNode {
        private final NshCommandNode node;
        private final Token op;

        public FdRedirectNode(NshCommandNode node, Token op) {
            this.node = node;
            this.op = op;
        }

        @Override
        public int eval(NshContext context) {
            return context.nsh().getEvaluator().evalFdRedirectOperation(op.type, node, context);
        }

        @Override
        public String toString() {
            return node + " " + op.image;
        }
    }

    public class BinOp implements NshCommandNode {
        NshNode a;
        Token op;
        NshNode b;

        public BinOp(NshNode a, Token op, NshNode b) {
            this.a = a;
            this.op = op;
            this.b = b;
        }

        @Override
        public String toString() {
            return a +
                    " " + op +
                    " " + b;
        }

        @Override
        public int eval(NshContext context) {
            if (isFdRedirect(op.type)) {
                return context.nsh().getEvaluator().evalFdRedirectOperation(
                        op.type,
                        (NshCommandNode) a,
                        context
                );
            }
            String cmd = op.isNewline() ? ";" : String.valueOf(op.value);
            return context.nsh().getEvaluator().evalBinaryOperation(
                    cmd,
                    (NshCommandNode) a,
                    (NshCommandNode) b,
                    context
            );
        }
    }

    private static boolean isFdRedirect(String type) {
        return isFdDupToken(type);
    }

    private static List<String> evalArrayExpansion(List<NshNode> nodes, NshContext context) {
        if (nodes.size() != 1 || !(nodes.get(0) instanceof TokenNode)) {
            return null;
        }
        Token token = ((TokenNode) nodes.get(0)).token;
        List<Token> raw;
        if ("${".equals(token.type)) {
            raw = (List<Token>) token.value;
        } else if ("\"".equals(token.type)) {
            List<Token> quoted = (List<Token>) token.value;
            if (quoted.size() != 1 || !"${".equals(quoted.get(0).type)) {
                return null;
            }
            raw = (List<Token>) quoted.get(0).value;
        } else {
            return null;
        }
        List<Token> values = new ArrayList<>();
        for (Token t : raw) {
            if (!t.isWhite() && !t.isNewline()) {
                values.add(t);
            }
        }
        int pos = 0;
        if (pos < values.size() && "#".equals(values.get(pos).type)) {
            return null;
        }
        if (pos >= values.size()) {
            return null;
        }
        String name = String.valueOf(values.get(pos++).value);
        boolean indirect = false;
        if (name.startsWith("!")) {
            indirect = true;
            name = name.substring(1);
        }
        boolean all = false;
        if (pos < values.size() && "[".equals(values.get(pos).type)) {
            pos++;
            if (pos < values.size()) {
                Token idx = values.get(pos++);
                if (!"@".equals(idx.type) && !"*".equals(idx.type)) {
                    return null;
                }
                all = true;
            }
            if (pos < values.size() && "]".equals(values.get(pos).type)) {
                pos++;
            }
        }
        if (!all) {
            return null;
        }
        List<String> arr = context.vars().getArray(name);
        java.util.Map<String, String> assoc = context.vars().getAssocArray(name);
        if (assoc != null) {
            if (indirect) {
                return new ArrayList<>(assoc.keySet());
            }
            return new ArrayList<>(assoc.values());
        }
        if (arr == null) {
            return null;
        }
        if (indirect) {
            return null;
        }
        String rest = rawExpansionText(values.subList(pos, values.size()), context);
        if (rest.startsWith(":")) {
            String[] parts = rest.substring(1).split(":", -1);
            int offset = parseInt(parts.length > 0 ? parts[0].trim() : "0", 0);
            Integer len = parts.length > 1 ? parseInt(parts[1].trim(), -1) : null;
            int from = offset < 0 ? Math.max(0, arr.size() + offset) : Math.min(offset, arr.size());
            int to = len == null ? arr.size() : Math.min(arr.size(), from + Math.max(0, len));
            return new ArrayList<>(arr.subList(from, to));
        }
        return arr;
    }

    public static class Argument implements NshArgumentNode {
        List<NshNode> nodes;

        public Argument(List<NshNode> nodes) {
            this.nodes = nodes;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (NshNode node : nodes) {
                sb.append(node);
            }
            return sb.toString();
        }

        public String[] evalString(NshContext context) {
            List<String> arrayValues = evalArrayExpansion(nodes, context);
            if (arrayValues != null) {
                return arrayValues.toArray(new String[0]);
            }
            StringBuilder sb = new StringBuilder();
            for (NshNode node : nodes) {
                sb.append(evalNodeString(node, context));
            }
            String value = sb.toString();
            boolean quotedOnly = nodes.size() == 1 && nodes.get(0) instanceof TokenNode
                    && ("\"".equals(((TokenNode) nodes.get(0)).token.type)
                    || "'".equals(((TokenNode) nodes.get(0)).token.type));
            if (quotedOnly) {
                return new String[]{value};
            }
            if (value.equals("~")) {
                value = context.getHome();
            } else if (value.startsWith("~/") || value.startsWith("~\\")) {
                String c = context.getHome();
                value = c + value.substring(1);
            }
            boolean wasAntiSlash = false;
            boolean applyWildCard = false;
            for (char c : value.toCharArray()) {
                if (wasAntiSlash) {
                    wasAntiSlash = false;
                } else if (c == '\\') {
                    wasAntiSlash = true;
                } else if (c == '*' || c == '?') {
                    applyWildCard = true;
                    break;
                }
            }
            if (!applyWildCard) {
                // keep backslashes verbatim when there is no glob to resolve; they
                // are meaningful to the command (e.g. echo -e "a\nb")
                return new String[]{value};
            }
            StringBuilder sb2 = new StringBuilder();
            boolean esc = false;
            for (char c : value.toCharArray()) {
                if (esc) {
                    esc = false;
                    sb2.append(c);
                } else if (c == '\\') {
                    esc = true;
                } else {
                    sb2.append(c);
                }
            }
            if (applyWildCard) {
                String[] r;
                if (context.nsh().getOptions().isGlobstar() && value.contains("**")) {
                    r = globstarExpand(value, context);
                } else {
                    NPath pp = NPath.of(value);
                    if (!pp.isAbsolute()) {
                        pp = pp.toAbsolute(context.getDirectory());
                    }
                    r = pp.walkGlob().map(NFunction.of(NPath::toString).withDescription(NDescribables.ofDesc("toString"))).toArray(String[]::new);
                }
                if (r.length > 0) {
                    return r;
                }
                if (context.nsh().getOptions().isFailglob()) {
                    throw new NshException(NMsg.ofC("no match: %s", value), 1);
                }
                if (context.nsh().getOptions().isNullglob()) {
                    return new String[0];
                }
            }
            return new String[]{sb2.toString()};
        }
    }

    public class Comments implements NshNode {
        List<Token> tokens;

        public Comments(List<Token> tokens) {
            this.tokens = tokens;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (Token token : tokens) {
                sb.append(token.getImage());
            }
            return sb.toString();
        }

    }

//    public void pushBack(NshNode n){
//        buffer.addFirst(n);
//    }
}
