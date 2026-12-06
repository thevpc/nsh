package net.thevpc.nsh.test;

import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nuts.io.NTerminal;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.NshConfig;
import net.thevpc.nsh.eval.NshContext;
import net.thevpc.nsh.err.NshQuitException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class TestScripting {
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
    public void testRead() {
        NPath file = NPath.ofTempFolder().resolve("read.txt");
        NPath.of(file.toString()).writeString("hello world\n");
        assertOut("hello-world\n", "read x y < " + file + "; echo \"$x-$y\"");
    }

    @Test
    public void testShift() {
        assertOut("a\nb\n", "f() { echo $1; shift; echo $1; }; f a b");
    }

    @Test
    public void testEval() {
        assertOut("hi\n", "cmd='echo hi'; eval $cmd");
    }

    @Test
    public void testSetErrexit() {
        Assertions.assertEquals("", run("set -e; false; echo no").out);
        assertOut("yes\n", "set -e; set +e; false; echo yes");
    }

    @Test
    public void testPipefail() {
        assertOut("0\n", "false | cat; echo $?");
        assertOut("1\n", "set -o pipefail; false | cat; echo $?");
    }

    @Test
    public void testArithmetic() {
        assertOut("14\n", "echo $((2+3*4))");
        assertOut("20\n", "echo $(((2+3)*4))");
        assertOut("1\n", "echo $((3 > 2))");
        assertOut("10\n", "x=5; echo $((x*2))");
        assertOut("6\n", "x=5; echo $(($x+1))");
        assertOut("1\n2\n3\n", "x=1; echo $((x++)); echo $x; echo $((++x))");
        assertOut("7\n", "x=5; ((x+=2)); echo $x");
        assertOut("1\n8\n", "echo $((5 & 3)); echo $((1<<3))");
        assertOut("2\n", "echo $((1?2:3))");
        assertOut("5\n", "let x=2+3; echo $x");
    }

    @Test
    public void testDoubleBracketExtensions() {
        assertOut("0\n", "[[ /etc/passwd -ef /etc/passwd ]]; echo $?");
        assertOut("0\n", "set -o pipefail; [[ -o pipefail ]]; echo $?");
        assertOut("abc-123\n", "[[ \"abc123\" =~ ([a-z]+)([0-9]+) ]]; echo ${BASH_REMATCH[1]}-${BASH_REMATCH[2]}");
    }

    @Test
    public void testArrays() {
        assertOut("one\n3\none two three\n", "a=(one two three); echo ${a[0]}; echo ${#a[@]}; echo ${a[@]}");
        assertOut("x\n", "a=(one two); a[1]=x; echo ${a[1]}");
    }

    @Test
    public void testDoubleBrackets() {
        assertOut("0\n", "[[ a == a ]]; echo $?");
        assertOut("0\n", "[[ a != b ]]; echo $?");
        assertOut("0\n", "[[ 3 -gt 2 ]]; echo $?");
        assertOut("0\n", "[[ \"abc\" =~ ^a ]]; echo $?");
        assertOut("0\n", "[[ a == a && b == b ]]; echo $?");
        assertOut("0\n", "[[ ! -z x ]]; echo $?");
        assertOut("1\n", "[[ a == b ]]; echo $?");
    }

    @Test
    public void testUnsetVariable() {
        assertOut("\n", "x=one; unset x; echo \"$x\"");
    }

    @Test
    public void testTypeFunction() {
        Result r = run("f() { true; }; type f");
        Assertions.assertTrue(r.out.contains("is a function"), r.out);
    }

    @Test
    public void testExec() {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs());
        NshContext ctx = c.getRootContext();
        ctx.getSession().terminal(NTerminal.ofMem());
        try {
            c.executeScript("exec echo done", ctx);
            Assertions.fail("exec should terminate the shell");
        } catch (NshQuitException e) {
            Assertions.assertEquals(0, e.exitCode());
        }
        Assertions.assertEquals("done\n", ctx.getSession().out().toString());
    }

    @Test
    public void testSetPositionalArgs() {
        assertOut("a b\n", "set -- a b; echo $1 $2");
    }

    @Test
    public void testGetopts() {
        assertOut("a=\nb=val\n", "set -- -a -b val; while getopts \"ab:\" o; do echo \"$o=$OPTARG\"; done");
    }

    @Test
    public void testExitTrap() {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs("-c", "trap 'echo bye' EXIT; echo hi"));
        NshContext ctx = c.getRootContext();
        ctx.getSession().terminal(NTerminal.ofMem());
        c.run();
        Assertions.assertEquals("hi\nbye\n", ctx.getSession().out().toString());
    }

    @Test
    public void testExitWithoutArgumentUsesLastStatus() {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs());
        NshContext ctx = c.getRootContext();
        ctx.getSession().terminal(NTerminal.ofMem());
        try {
            c.executeScript("false; exit", ctx);
            Assertions.fail("exit should terminate the shell");
        } catch (NshQuitException e) {
            Assertions.assertEquals(1, e.exitCode());
        }
    }

    @Test
    public void testNounsetExitsNonInteractiveShell() {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs());
        NshContext ctx = c.getRootContext();
        ctx.getSession().terminal(NTerminal.ofMem());
        try {
            c.executeScript("set -u; echo $NOPE; echo after", ctx);
            Assertions.fail("nounset should terminate the shell");
        } catch (NshQuitException e) {
            Assertions.assertEquals(1, e.exitCode());
        }
        Assertions.assertEquals("", ctx.getSession().out().toString());
    }

    @Test
    public void testMapfile() {
        NPath file = NPath.ofTempFolder().resolve("mapfile.txt");
        NPath.of(file.toString()).writeString("a\nb\n");
        assertOut("2 b\n", "mapfile arr < " + file + "; echo ${#arr[@]} ${arr[1]}");
    }

    @Test
    public void testKillList() {
        Result r = run("kill -l");
        Assertions.assertTrue(r.out.contains("TERM"), r.out);
    }

    @Test
    public void testTypeAndCommandFlags() {
        assertOut("builtin\n", "type -t echo");
        assertOut("function\n", "f() { true; }; type -t f");
        Result p = run("type -p ls");
        Assertions.assertFalse(p.out.trim().isEmpty(), p.out);
        assertOut("echo\n", "command -v echo");
        Result v = run("command -V echo");
        Assertions.assertTrue(v.out.contains("builtin"), v.out);
    }

    @Test
    public void testReadOptions() {
        NPath file = NPath.ofTempFolder().resolve("readopts.txt");
        NPath.of(file.toString()).writeString("abcdef\n");
        assertOut("ab\n", "read -n 2 x < " + file + "; echo $x");
        NPath.of(file.toString()).writeString("one:two\n");
        assertOut("one\n", "read -d : x < " + file + "; echo $x");
        NPath.of(file.toString()).writeString("a b c\n");
        assertOut("a 3\n", "read -a arr < " + file + "; echo ${arr[0]} ${#arr[@]}");
    }

    @Test
    public void testGlobOptions() {
        Result nullglob = run("set -o nullglob; echo x*.definitely-missing; echo after");
        Assertions.assertFalse(nullglob.out.contains("x*.definitely-missing"), nullglob.out);
        Result failglob = run("set -o failglob; echo x*.definitely-missing; echo after");
        Assertions.assertFalse(failglob.out.contains("x*.definitely-missing"), failglob.out);
    }

    @Test
    public void testErrAndReturnTraps() {
        Result err = run("trap 'echo err' ERR; false; echo after");
        Assertions.assertTrue(err.out.contains("err"), err.out);
        Assertions.assertTrue(err.out.contains("after"), err.out);
        Result ret = run("trap 'echo ret' RETURN; f() { true; }; f");
        Assertions.assertTrue(ret.out.contains("ret"), ret.out);
    }

    @Test
    public void testExtglobAndBracketPatterns() {
        assertOut("match\n", "set -o extglob; case foo in @(foo|bar)) echo match;; *) echo no;; esac");
        assertOut("0\n", "set -o extglob; [[ foo == @(foo|bar) ]]; echo $?");
        assertOut("0\n", "[[ foo == f* ]]; echo $?");
        assertOut("1\n", "[[ foo == b* ]]; echo $?");
        assertOut("0\n", "set -o extglob; [[ ab == @(a|b)+(b) ]]; echo $?");
        assertOut("0\n", "set -o extglob; [[ foo == !(bar) ]]; echo $?");
    }

    @Test
    public void testBracketQuotingAndLogicalOperators() {
        assertOut("1\n", "[[ \"a\" == \"a*\" ]]; echo $?");
        assertOut("0\n", "[[ \"a*\" == \"a*\" ]]; echo $?");
        assertOut("1\n", "[[ \"abc\" =~ \"a.c\" ]]; echo $?");
        assertOut("0\n", "[[ \"a.c\" =~ \"a.c\" ]]; echo $?");
        assertOut("1\n", "[[ \"abc\" =~ a\".\"c ]]; echo $?");
        assertOut("0\n", "[[ \"a.c\" =~ a\".\"c ]]; echo $?");
        assertOut("0\n", "[[ \"abc\" =~ a.c ]]; echo $?");
        assertOut("1\n", "[[ foo == \"@(foo|bar)\" ]]; echo $?");
        assertOut("0\n", "[[ \"@(foo|bar)\" == \"@(foo|bar)\" ]]; echo $?");
        assertOut("0\n", "[[ a == a -a b == b ]]; echo $?");
        assertOut("0\n", "[[ a == x -o b == b ]]; echo $?");
        assertOut("0\n", "[[ -e /etc/passwd ]]; echo $?");
    }

    @Test
    public void testGetoptsEdges() {
        assertOut("? x\n", "set -- -x; getopts \":a\" o; echo \"$o $OPTARG\"");
        assertOut(": b\n", "set -- -b; getopts \":b:\" o; echo \"$o $OPTARG\"");
    }
}
