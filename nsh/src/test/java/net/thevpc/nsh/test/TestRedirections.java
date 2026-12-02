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

public class TestRedirections {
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

    @Test
    public void testHereDoc() {
        Result r = run("cat <<EOF\nhello\nEOF");
        Assertions.assertEquals("hello\n", r.out, r.err);
    }

    @Test
    public void testHereDocExpansion() {
        Result r = run("x=world\ncat <<EOF\nhello $x\nEOF");
        Assertions.assertEquals("hello world\n", r.out, r.err);
    }

    @Test
    public void testHereDocQuotedDelimiter() {
        Result r = run("x=world\ncat <<'EOF'\nhello $x\nEOF");
        Assertions.assertEquals("hello $x\n", r.out, r.err);
    }

    @Test
    public void testHereDocStripTabs() {
        Result r = run("cat <<-EOF\n\thello\n\tEOF");
        Assertions.assertEquals("hello\n", r.out, r.err);
    }

    @Test
    public void testHereDocInPipeline() {
        Result r = run("cat <<EOF | grep hello\nhello\nworld\nEOF");
        Assertions.assertEquals("hello\n", r.out, r.err);
    }

    @Test
    public void testStderrToStdout() {
        Result r = run("/bin/sh -c \"echo err 1>&2\" 2>&1");
        Assertions.assertEquals("err\n", r.out, r.err);
    }

    @Test
    public void testStdoutToStderr() {
        Result r = run("echo out 1>&2");
        Assertions.assertEquals("", r.out);
        Assertions.assertEquals("out\n", r.err);
    }

    @Test
    public void testCloseStderr() {
        Result r = run("/bin/sh -c \"echo err 1>&2\" 2>&-");
        Assertions.assertEquals("", r.out);
        Assertions.assertFalse(r.err.contains("err\n"), r.err);
    }

    @Test
    public void testStdoutRedirectThenStderrToStdout() {
        NPath file = NPath.ofTempFolder().resolve("both.txt");
        Result r = run("/bin/sh -c \"echo out; echo err 1>&2\" > " + file + " 2>&1");
        Assertions.assertEquals("", r.out);
        String content = NPath.of(file.toString()).readString();
        Assertions.assertTrue(content.contains("out"), content);
        Assertions.assertTrue(content.contains("err"), content);
    }

    @Test
    public void testGenericFdOutput() {
        NPath file = NPath.ofTempFolder().resolve("fd3.txt");
        Result r = run("exec 3> " + file + "; echo hi >&3; echo done");
        Assertions.assertEquals("done\n", r.out);
        Assertions.assertEquals("hi\n", NPath.of(file.toString()).readString());
    }

    @Test
    public void testGenericFdDuplication() {
        NPath file = NPath.ofTempFolder().resolve("fd3err.txt");
        Result r = run("exec 3> " + file + "; /bin/sh -c \"echo err 1>&2\" 2>&3");
        Assertions.assertEquals("", r.out);
        Assertions.assertEquals("err\n", NPath.of(file.toString()).readString());
    }
}
