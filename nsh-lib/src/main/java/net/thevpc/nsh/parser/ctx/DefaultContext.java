package net.thevpc.nsh.parser.ctx;

import net.thevpc.nsh.parser.AbstractContext;
import net.thevpc.nsh.parser.NshParser;
import net.thevpc.nsh.parser.StrReader;
import net.thevpc.nsh.parser.Token;

public class DefaultContext extends AbstractContext {

    public DefaultContext(NshParser jshp) {
        super(jshp);
    }

    private Token tryReadFdRedirect() {
        StrReader reader = this.reader.strReader();
        int p = 0;
        while (isDigit(reader.getChar(p))) {
            p++;
        }
        if (p == 0) {
            return null;
        }
        int c = reader.getChar(p);
        if (c != '>' && c != '<') {
            return null;
        }
        int q = p + 1;
        if (reader.getChar(q) == '&') {
            q++;
            if (reader.getChar(q) == '-') {
                q++;
            } else {
                while (isDigit(reader.getChar(q))) {
                    q++;
                }
            }
        } else if (c == '>') {
            if (reader.getChar(q) == '>') {
                q++;
            }
        } else if (c == '<') {
            if (reader.getChar(q) == '<') {
                q++;
                if (reader.getChar(q) == '-') {
                    q++;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < q; i++) {
            int r = reader.read();
            if (r < 0) {
                break;
            }
            sb.append((char) r);
        }
        return new Token(sb.toString(), sb.toString(), sb.toString());
    }

    private static boolean isDigit(int c) {
        return c >= '0' && c <= '9';
    }

    private Token readAnsiCString(StrReader reader) {
        StringBuilder sb = new StringBuilder();
        while (true) {
            int r = reader.read();
            if (r < 0 || r == '\'') {
                break;
            }
            if (r == '\\') {
                int n = reader.read();
                if (n < 0) {
                    break;
                }
                switch ((char) n) {
                    case 'n':
                        sb.append('\n');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 'a':
                        sb.append('\u0007');
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case 'v':
                        sb.append('\u000b');
                        break;
                    case '\\':
                        sb.append('\\');
                        break;
                    case '\'':
                        sb.append('\'');
                        break;
                    case '"':
                        sb.append('"');
                        break;
                    case 'x': {
                        StringBuilder hex = new StringBuilder();
                        while (hex.length() < 2) {
                            int c = reader.peekChar();
                            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) {
                                hex.append((char) reader.read());
                            } else {
                                break;
                            }
                        }
                        if (hex.length() > 0) {
                            sb.append((char) Integer.parseInt(hex.toString(), 16));
                        }
                        break;
                    }
                    case '0': {
                        StringBuilder oct = new StringBuilder();
                        while (oct.length() < 3) {
                            int c = reader.peekChar();
                            if (c >= '0' && c <= '7') {
                                oct.append((char) reader.read());
                            } else {
                                break;
                            }
                        }
                        if (oct.length() > 0) {
                            sb.append((char) Integer.parseInt(oct.toString(), 8));
                        }
                        break;
                    }
                    default:
                        sb.append((char) n);
                        break;
                }
            } else {
                sb.append((char) r);
            }
        }
        return new Token("STR", sb.toString(), sb.toString());
    }

    private Token tryReadFdDupWithoutPrefix() {
        StrReader reader = this.reader.strReader();
        int c = reader.peekChar();
        if (c != '>' && c != '<') {
            return null;
        }
        if (reader.getChar(1) != '&') {
            return null;
        }
        int t = reader.getChar(2);
        if (t != '-' && !isDigit(t)) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append((char) reader.read());
        sb.append((char) reader.read());
        if (t == '-') {
            sb.append((char) reader.read());
        } else {
            while (isDigit(reader.peekChar())) {
                sb.append((char) reader.read());
            }
        }
        return new Token(sb.toString(), sb.toString(), sb.toString());
    }

    public Token nextToken() {
        StrReader reader = this.reader.strReader();        int r = reader.peekChar();
        if (r < 0) {
            return null;
        }
        char rc=(char)r;
        if (r <= 32) {
            return this.reader.lexer().continueReadWhite();
        }
        if (r == '#') {
            return this.reader.lexer().processContext("#" ,new SharpContext(this.reader));
        }
        if (reader.readString("$((")) {
            return this.reader.lexer().processContext("$((" ,new DollarPar2Context(this.reader));
        }
        if (reader.readString("((")) {
            return this.reader.lexer().processContext("((" ,new Par2Context(this.reader));
        }
        if (reader.readString("$(")) {
            return this.reader.lexer().processContext("$(" ,new DollarParContext(this.reader));
        }
        if (reader.readString("${")) {
            return this.reader.lexer().processContext("${" ,new DollarCurlBracketContext(this.reader));
        }
        if (reader.readString("<(")) {
            return this.reader.lexer().processContext("<(", new DollarParContext(this.reader));
        }
        if (reader.readString(">(")) {
            return this.reader.lexer().processContext(">(", new DollarParContext(this.reader));
        }
        if (reader.readString("$'")) {
            return readAnsiCString(reader);
        }
        if (reader.readString("$\"")) {
            return this.reader.lexer().processContext("\"", new DoubleQuotedContext(this.reader));
        }
        if (rc == '$') {
            return this.reader.lexer().continueReadDollarWord();
        }
        Token fdRedirect = tryReadFdRedirect();
        if (fdRedirect != null) {
            return fdRedirect;
        }
        Token fdDup = tryReadFdDupWithoutPrefix();
        if (fdDup != null) {
            return fdDup;
        }
        for (String s : new String[]{
                "&>>",
                "&>>",
                "&1>>",
                "&2>>",
                "&1>",
                "&2>",
                "2>&1",
                "1>&2",
                "2>&-",
                "1>&-",
                ">&2",
                ">&1",
                "<&0",
                "&>",
                "&<",
                "1>>",
                "2>>",
                "1>",
                "2>",
                "<<<",
                "<<-",
                "<<",
                ">>>",
                ">>",
                ">=",
                "<=",
                "==>",
                "==",
                "=~",
                "=",
                "||",
                "|&",
                "@@",
                "@",
                "&&",
                "&",
                ";;&",
                ";;",
                ";&",
                ";",
                ",",
                ":",
                "))",
                "[[",
                "]]",
                ")",
                "{",
                "}",
        }) {
            if (reader.readString(s)) {
                return new Token(s, s,s);
            }
        }
        if (reader.readString("!=")) {
            return new Token("!=", "!=", "!=");
        }
        if (rc == '!') {
            reader.read();
            return new Token("!", "!", "!");
        }
        if (reader.isWordChar(rc)) {
            return this.reader.lexer().continueReadWord();
        }
        if (rc == '`') {
            reader.read();
            return this.reader.lexer().processContext(String.valueOf(rc),new AntiQuotedContext(this.reader));
        }
        if (rc == '\"') {
            reader.read();
            return this.reader.lexer().processContext(String.valueOf(rc),new DoubleQuotedContext(this.reader));
        }
        if (rc == '\'') {
            reader.read();
            return this.reader.lexer().processContext(String.valueOf(rc),new SimpleQuotedContext(this.reader));
        }
        reader.read();
        return new Token(String.valueOf(rc), String.valueOf(rc), String.valueOf(rc));
    }
}
