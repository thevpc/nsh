package net.thevpc.nsh.test;

import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nuts.io.NTerminal;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.NshConfig;
import net.thevpc.nsh.eval.NshContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class TestExpansion {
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
    public void testPrintf() {
        assertOut("foo-3\n", "printf \"%s-%d\\n\" foo 3");
        assertOut("007    hi\n", "printf \"%03d %5s\\n\" 7 hi");
        assertOut("a\tb\n", "printf \"%b\\n\" 'a\\tb'");
        assertOut("hi\n", "printf -v x \"%s\" hi; echo $x");
    }

    @Test
    public void testExport() {
        assertOut("1\n", "export X=1; /bin/sh -c 'echo $X'");
        Result r = run("export X=1; export -p");
        Assertions.assertTrue(r.out.contains("export X=\"1\""), r.out);
    }

    @Test
    public void testDeclareAndReadonly() {
        assertOut("1\n", "declare -x X=1; /bin/sh -c 'echo $X'");
        Result r = run("declare X=1; declare -p X");
        Assertions.assertTrue(r.out.contains("X=\"1\""), r.out);
        assertOut("one\n", "readonly x=one; x=two; echo $x");
    }

    @Test
    public void testDefaultExpansions() {
        assertOut("def\n", "x=; echo ${x:-def}");
        assertOut("def\n", "unset x; echo ${x-def}");
        assertOut("new\nnew\n", "unset x; echo ${x:=new}; echo $x");
        assertOut("alt\n", "x=set; echo ${x:+alt}");
    }

    @Test
    public void testTrimAndReplace() {
        assertOut("bc\n", "x=abc; echo ${x#a}");
        assertOut("ab\n", "x=abc; echo ${x%c}");
        assertOut("XbcXbc\n", "x=abcabc; echo ${x//a/X}");
        assertOut("bc\n", "x=abc; echo ${x:1:2}");
    }

    @Test
    public void testIndirectExpansion() {
        assertOut("hello\n", "y=x; x=hello; echo ${!y}");
    }

    @Test
    public void testQuotedArrayExpansion() {
        assertOut("[one]\n[two words]\n[three]\n",
                "a=(one \"two words\" three); for x in \"${a[@]}\"; do echo \"[$x]\"; done");
    }

    @Test
    public void testArraySliceAndAppendAndUnset() {
        assertOut("b c\n", "a=(a b c d); echo ${a[@]:1:2}");
        assertOut("a b c\n", "a=(a b); a+=(c); echo ${a[@]}");
        assertOut("a c\n", "a=(a b c); unset 'a[1]'; echo ${a[@]}");
    }

    @Test
    public void testAnsiCQuoting() {
        assertOut("a\tb\n", "echo $'a\\tb'");
        assertOut("A\n", "echo $'\\x41'");
    }

    @Test
    public void testInputProcessSubstitution() {
        assertOut("hello\n", "cat <(echo hello)");
    }

    @Test
    public void testAssociativeArrays() {
        assertOut("1 2\n", "declare -A m; m[a]=1; m[b]=2; echo ${m[a]} ${#m[@]}");
        assertOut("one two\n", "declare -A m; m[one]=1; m[two]=2; echo ${!m[@]}");
        assertOut("1\n", "declare -A m; m[a]=1; m[b]=2; unset 'm[a]'; echo ${#m[@]}");
    }

    @Test
    public void testVariablePrefixExpansion() {
        assertOut("foo1 foo2\n", "foo1=1; foo2=2; echo ${!foo*}");
    }

    @Test
    public void testGlobstarExpansion() {
        NPath folder = NPath.ofTempFolder().resolve("globstar");
        folder.resolve("sub").mkdirs();
        folder.resolve("a.txt").writeString("a");
        folder.resolve("sub").resolve("b.txt").writeString("b");
        Result r = run("set -o globstar; echo " + folder + "/**/*.txt");
        Assertions.assertTrue(r.out.contains("a.txt"), r.out);
        Assertions.assertTrue(r.out.contains("b.txt"), r.out);
    }

    @Test
    public void testOutputProcessSubstitution() {
        net.thevpc.nuts.io.NPath out = net.thevpc.nuts.io.NPath.ofTempFolder().resolve("psub-out.txt");
        Result r = run("echo hello > >(cat > " + out + ")");
        Assertions.assertEquals("", r.out, r.err);
        Assertions.assertEquals("hello\n", net.thevpc.nuts.io.NPath.of(out.toString()).readString());
    }
}
