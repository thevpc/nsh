package net.thevpc.nsh.util;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Integer arithmetic evaluator used by {@code $(( ... ))} and {@code (( ... ))}.
 * <p>
 * Supports the common Bash operators, variable references, assignment
 * expressions, and prefix increment/decrement.
 *
 * @author thevpc
 */
public final class NshArithmetic {

    private final String text;
    private final Function<String, Long> resolver;
    private final BiConsumer<String, Long> setter;
    private int pos;

    private NshArithmetic(String text, Function<String, Long> resolver, BiConsumer<String, Long> setter) {
        this.text = text;
        this.resolver = resolver;
        this.setter = setter;
    }

    public static long evaluate(String expression) {
        return evaluate(expression, null, null);
    }

    public static long evaluate(String expression, Function<String, Long> resolver) {
        return evaluate(expression, resolver, null);
    }

    public static long evaluate(String expression, Function<String, Long> resolver,
                                BiConsumer<String, Long> setter) {
        if (expression == null || expression.trim().isEmpty()) {
            return 0;
        }
        NshArithmetic p = new NshArithmetic(expression, resolver, setter);
        long value = p.parseAssignment();
        p.skipWhitespace();
        if (p.pos < p.text.length()) {
            throw new IllegalArgumentException("invalid arithmetic expression: " + expression);
        }
        return value;
    }

    private long parseAssignment() {
        int save = pos;
        skipWhitespace();
        String name = parseIdentifier();
        if (name != null) {
            skipWhitespace();
            String op = null;
            for (String candidate : new String[]{"<<=", ">>=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "="}) {
                if (text.startsWith(candidate, pos)) {
                    op = candidate;
                    break;
                }
            }
            if (op != null) {
                pos += op.length();
                long right = parseAssignment();
                long value;
                if ("=".equals(op)) {
                    value = right;
                } else {
                    long old = getVar(name);
                    switch (op.charAt(0)) {
                        case '+':
                            value = old + right;
                            break;
                        case '-':
                            value = old - right;
                            break;
                        case '*':
                            value = old * right;
                            break;
                        case '/':
                            if (right == 0) {
                                throw new IllegalArgumentException("division by zero");
                            }
                            value = old / right;
                            break;
                        case '%':
                            if (right == 0) {
                                throw new IllegalArgumentException("division by zero");
                            }
                            value = old % right;
                            break;
                        case '&':
                            value = old & right;
                            break;
                        case '|':
                            value = old | right;
                            break;
                        case '^':
                            value = old ^ right;
                            break;
                        case '<':
                            value = old << right;
                            break;
                        case '>':
                            value = old >> right;
                            break;
                        default:
                            value = right;
                            break;
                    }
                }
                if (setter != null) {
                    setter.accept(name, value);
                }
                return value;
            }
        }
        pos = save;
        long value = parseOr();
        skipWhitespace();
        if (match("?")) {
            long whenTrue = parseAssignment();
            skipWhitespace();
            if (!match(":")) {
                throw new IllegalArgumentException("missing ':' in ternary expression");
            }
            long whenFalse = parseAssignment();
            return value != 0 ? whenTrue : whenFalse;
        }
        return value;
    }

    private long parseOr() {
        long v = parseAnd();
        while (true) {
            skipWhitespace();
            if (match("||")) {
                v = (v != 0 || parseAnd() != 0) ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseAnd() {
        long v = parseBitOr();
        while (true) {
            skipWhitespace();
            if (match("&&")) {
                v = (v != 0 && parseBitOr() != 0) ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseBitOr() {
        long v = parseBitXor();
        while (true) {
            skipWhitespace();
            if (match("|")) {
                v |= parseBitXor();
            } else {
                return v;
            }
        }
    }

    private long parseBitXor() {
        long v = parseBitAnd();
        while (true) {
            skipWhitespace();
            if (match("^")) {
                v ^= parseBitAnd();
            } else {
                return v;
            }
        }
    }

    private long parseBitAnd() {
        long v = parseEquality();
        while (true) {
            skipWhitespace();
            if (match("&")) {
                v &= parseEquality();
            } else {
                return v;
            }
        }
    }

    private long parseEquality() {
        long v = parseCompare();
        while (true) {
            skipWhitespace();
            if (match("==")) {
                v = v == parseCompare() ? 1 : 0;
            } else if (match("!=")) {
                v = v != parseCompare() ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseCompare() {
        long v = parseShift();
        while (true) {
            skipWhitespace();
            if (match("<=")) {
                v = v <= parseShift() ? 1 : 0;
            } else if (match(">=")) {
                v = v >= parseShift() ? 1 : 0;
            } else if (match("<")) {
                v = v < parseShift() ? 1 : 0;
            } else if (match(">")) {
                v = v > parseShift() ? 1 : 0;
            } else {
                return v;
            }
        }
    }

    private long parseShift() {
        long v = parseAdd();
        while (true) {
            skipWhitespace();
            if (match("<<")) {
                v <<= parseAdd();
            } else if (match(">>")) {
                v >>= parseAdd();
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
        if (match("++")) {
            String name = parseIdentifier();
            long v = getVar(name) + 1;
            if (setter != null) {
                setter.accept(name, v);
            }
            return v;
        }
        if (match("--")) {
            String name = parseIdentifier();
            long v = getVar(name) - 1;
            if (setter != null) {
                setter.accept(name, v);
            }
            return v;
        }
        if (match("-")) {
            return -parseUnary();
        }
        if (match("+")) {
            return parseUnary();
        }
        if (match("~")) {
            return ~parseUnary();
        }
        if (match("!")) {
            return parseUnary() == 0 ? 1 : 0;
        }
        int save = pos;
        skipWhitespace();
        String postfixName = parseIdentifier();
        if (postfixName != null) {
            skipWhitespace();
            if (match("++")) {
                long old = getVar(postfixName);
                if (setter != null) {
                    setter.accept(postfixName, old + 1);
                }
                return old;
            }
            if (match("--")) {
                long old = getVar(postfixName);
                if (setter != null) {
                    setter.accept(postfixName, old - 1);
                }
                return old;
            }
        }
        pos = save;
        return parsePrimary();
    }

    private long parsePrimary() {
        skipWhitespace();
        if (match("(")) {
            long v = parseAssignment();
            skipWhitespace();
            if (!match(")")) {
                throw new IllegalArgumentException("missing ')'");
            }
            return v;
        }
        int start = pos;
        String id = parseIdentifier();
        if (id != null) {
            return getVar(id);
        }
        start = pos;
        if (text.startsWith("0x", pos) || text.startsWith("0X", pos)) {
            pos += 2;
            while (pos < text.length() && Character.digit(text.charAt(pos), 16) >= 0) {
                pos++;
            }
            return Long.parseLong(text.substring(start + 2, pos), 16);
        }
        while (pos < text.length() && Character.isDigit(text.charAt(pos))) {
            pos++;
        }
        if (start == pos) {
            throw new IllegalArgumentException("invalid arithmetic expression: " + text);
        }
        return Long.parseLong(text.substring(start, pos));
    }

    private String parseIdentifier() {
        skipWhitespace();
        if (pos >= text.length()) {
            return null;
        }
        char c = text.charAt(pos);
        if (!Character.isLetter(c) && c != '_') {
            return null;
        }
        int start = pos++;
        while (pos < text.length()) {
            c = text.charAt(pos);
            if (Character.isLetterOrDigit(c) || c == '_') {
                pos++;
            } else {
                break;
            }
        }
        return text.substring(start, pos);
    }

    private long getVar(String name) {
        if (resolver == null || name == null) {
            return 0;
        }
        Long v = resolver.apply(name);
        return v == null ? 0 : v;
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
