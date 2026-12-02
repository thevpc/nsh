package net.thevpc.nsh.util;

import java.util.function.Function;

/**
 * Minimal integer arithmetic evaluator used by {@code $(( ... ))}.
 *
 * @author thevpc
 */
public final class NshArithmetic {

    private final String text;
    private final Function<String, Long> resolver;
    private int pos;

    private NshArithmetic(String text, Function<String, Long> resolver) {
        this.text = text;
        this.resolver = resolver;
    }

    public static long evaluate(String expression) {
        return evaluate(expression, null);
    }

    public static long evaluate(String expression, Function<String, Long> resolver) {
        if (expression == null || expression.trim().isEmpty()) {
            return 0;
        }
        NshArithmetic p = new NshArithmetic(expression, resolver);
        long value = p.parseOr();
        p.skipWhitespace();
        if (p.pos < p.text.length()) {
            throw new IllegalArgumentException("invalid arithmetic expression: " + expression);
        }
        return value;
    }

    private long parseOr() {
        long v = parseAnd();
        while (true) {
            skipWhitespace();
            if (match("||")) {
                long r = parseAnd();
                v = (v != 0 || r != 0) ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseAnd() {
        long v = parseCompare();
        while (true) {
            skipWhitespace();
            if (match("&&")) {
                long r = parseCompare();
                v = (v != 0 && r != 0) ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseCompare() {
        long v = parseAdd();
        while (true) {
            skipWhitespace();
            if (match("==")) {
                v = v == parseAdd() ? 1 : 0;
            } else if (match("!=")) {
                v = v != parseAdd() ? 1 : 0;
            } else if (match("<=")) {
                v = v <= parseAdd() ? 1 : 0;
            } else if (match(">=")) {
                v = v >= parseAdd() ? 1 : 0;
            } else if (match("<")) {
                v = v < parseAdd() ? 1 : 0;
            } else if (match(">")) {
                v = v > parseAdd() ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseAdd() {
        long v = parseMul();
        while (true) {
            skipWhitespace();
            if (match("+")) {
                v += parseMul();
            } else if (match("-")) {
                v -= parseMul();
            } else {
                return v;
            }
        }
    }

    private long parseMul() {
        long v = parseUnary();
        while (true) {
            skipWhitespace();
            if (match("*")) {
                v *= parseUnary();
            } else if (match("/")) {
                long r = parseUnary();
                if (r == 0) {
                    throw new IllegalArgumentException("division by zero");
                }
                v /= r;
            } else if (match("%")) {
                long r = parseUnary();
                if (r == 0) {
                    throw new IllegalArgumentException("division by zero");
                }
                v %= r;
            } else {
                return v;
            }
        }
    }

    private long parseUnary() {
        skipWhitespace();
        if (match("-")) {
            return -parseUnary();
        }
        if (match("+")) {
            return parseUnary();
        }
        if (match("!")) {
            return parseUnary() == 0 ? 1 : 0;
        }
        return parsePrimary();
    }

    private long parsePrimary() {
        skipWhitespace();
        if (match("(")) {
            long v = parseOr();
            skipWhitespace();
            if (!match(")")) {
                throw new IllegalArgumentException("missing ')'");
            }
            return v;
        }
        int start = pos;
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (Character.isLetterOrDigit(c) || c == 'x' || c == 'X') {
                pos++;
            } else {
                break;
            }
        }
        if (start == pos) {
            throw new IllegalArgumentException("invalid arithmetic expression: " + text);
        }
        String s = text.substring(start, pos);
        if (Character.isDigit(s.charAt(0))) {
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return Long.parseLong(s.substring(2), 16);
            }
            return Long.parseLong(s);
        }
        if (resolver != null) {
            Long v = resolver.apply(s);
            return v == null ? 0 : v;
        }
        return 0;
    }

    private boolean match(String token) {
        if (text.startsWith(token, pos)) {
            pos += token.length();
            return true;
        }
        return false;
    }

    private void skipWhitespace() {
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
    }
}
