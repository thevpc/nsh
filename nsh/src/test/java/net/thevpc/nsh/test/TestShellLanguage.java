package net.thevpc.nsh.test;

import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.io.NTerminal;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.NshConfig;
import net.thevpc.nsh.eval.NshContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class TestShellLanguage {
    @BeforeAll
    static void openWorkspace() {
        TestUtils.openNewTestWorkspace("--verbose");
    }

    private static class Result {
        String out;
        String err;
        int code;
    }

    private static Result run(String script) {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs());
        NshContext ctx = c.getRootContext();
        NSession session = ctx.getSession();
        session.terminal(NTerminal.ofMem());
        Result r = new Result();
        r.code = c.executeScript(script, ctx);
        r.out = session.out().toString();
        r.err = session.err().toString();
        return r;
    }

    private static void assertOut(String expected, String script) {
        Result r = run(script);
        Assertions.assertEquals(expected, r.out, "script: " + script + "\nerr: " + r.err + "\ncode: " + r.code);
    }

    @Test
    public void testFunctionDefinitionAndCall() {
        assertOut("hello\n", "greet() { echo hello; }; greet");
    }

    @Test
    public void testFunctionKeywordForm() {
        assertOut("hello\n", "function greet { echo hello; }; greet");
        assertOut("hello\n", "function greet() { echo hello; }; greet");
    }

    @Test
    public void testFunctionArguments() {
        assertOut("a b\n", "f() { echo \"$1 $2\"; }; f a b");
        assertOut("2\na\n", "f() { echo $#; echo $1; }; f a b");
    }

    @Test
    public void testFunctionReturnStatus() {
        assertOut("7\n", "f() { return 7; }; f; echo $?");
        assertOut("start\n3\n", "f() { echo start; return 3; echo never; }; f; echo $?");
        assertOut("1\n", "f() { false; return; }; f; echo $?");
    }

    @Test
    public void testLocalVariables() {
        assertOut("local\nglobal\n", "x=global; f() { local x=local; echo $x; }; f; echo $x");
    }

    @Test
    public void testFunctionOverridesBuiltinAndCommandBypassesIt() {
        assertOut("1\n", "true() { false; }; true; echo $?");
        assertOut("0\n", "true() { false; }; command true; echo $?");
    }

    @Test
    public void testUnsetFunction() {
        assertOut("0\n", "f() { true; }; unset -f f; echo $?");
    }

    @Test
    public void testIf() {
        assertOut("yes\n", "if true; then echo yes; fi");
        assertOut("yes\n", "if false; then echo no; else echo yes; fi");
        assertOut("b\n", "if false; then echo a; elif true; then echo b; else echo c; fi");
    }

    @Test
    public void testFor() {
        assertOut("1\n2\n3\n", "for i in 1 2 3; do echo $i; done");
        assertOut("a\nb\n", "for i in a b\ndo echo $i\ndone");
    }

    @Test
    public void testWhileUntil() {
        assertOut("ok\n", "while false; do echo no; done; echo ok");
        assertOut("ok\n", "until true; do echo no; done; echo ok");
    }

    @Test
    public void testCase() {
        assertOut("match\n", "case foo in f*) echo match;; *) echo no;; esac");
        assertOut("no\n", "case bar in f*) echo match;; *) echo no;; esac");
    }

    @Test
    public void testCaseFallthrough() {
        assertOut("one\ntwo\n", "case a in a) echo one ;& b) echo two;; esac");
        assertOut("one\nother\n", "case a in a) echo one ;;& b) echo two;; *) echo other;; esac");
    }

    @Test
    public void testBreakContinue() {
        assertOut("1\n", "for i in 1 2 3; do [ \"$i\" = 2 ] && break; echo $i; done");
        assertOut("1\n3\n", "for i in 1 2 3; do [ \"$i\" = 2 ] && continue; echo $i; done");
    }

    @Test
    public void testBraceGroup() {
        assertOut("a\nb\n", "{ echo a; echo b; }");
    }
}
