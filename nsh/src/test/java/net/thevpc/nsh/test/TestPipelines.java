package net.thevpc.nsh.test;

import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nuts.io.NTerminal;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.NshConfig;
import net.thevpc.nsh.eval.NshContext;
import net.thevpc.nsh.util.MemResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class TestPipelines {
    @BeforeAll
    static void openWorkspace() {
        TestUtils.openNewTestWorkspace("--verbose");
    }

    private static Nsh newShell() {
        return new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs());
    }

    private static class Result {
        String out;
        String err;
        int code;
    }

    private static Result run(String script) {
        Nsh c = newShell();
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
        Assertions.assertEquals(expected, r.out, "script: " + script + "\nerr: " + r.err);
    }

    @Test
    public void testCatStdin() {
        Nsh c = newShell();
        MemResult r = c.executeCommand(new String[]{"cat"}, "hello\n");
        Assertions.assertEquals("hello\n", r.out());
    }

    @Test
    public void testSimplePipe() {
        assertOut("hello\n", "echo hello | cat");
    }

    @Test
    public void testMultiStagePipe() {
        assertOut("hello\n", "echo hello | cat | cat");
    }

    @Test
    public void testPipeToHead() {
        assertOut("a\nb\nc\n", "echo -e \"a\\nb\\nc\"");
        assertOut("a\nb\n", "echo -e \"a\\nb\\nc\" | head -2");
    }

    @Test
    public void testPipeToGrep() {
        assertOut("hello\n", "echo hello | grep hello");
        assertOut("", "echo hello | grep world");
    }

    @Test
    public void testPipeToWc() {
        assertOut("      1       2      12 \n", "echo hello world | wc");
    }

    @Test
    public void testStdoutRedirect() {
        NPath file = NPath.ofTempFolder().resolve("out.txt");
        assertOut("", "echo hello > " + file);
        assertOut("hello\n", "cat " + file);
    }

    @Test
    public void testAppendRedirect() {
        NPath file = NPath.ofTempFolder().resolve("out.txt");
        assertOut("", "echo one > " + file + "; echo two >> " + file);
        assertOut("one\ntwo\n", "cat " + file);
    }

    @Test
    public void testStdinRedirect() {
        NPath file = NPath.ofTempFolder().resolve("in.txt");
        NPath.of(file.toString()).writeString("redirected\n");
        assertOut("redirected\n", "cat < " + file);
    }

    @Test
    public void testPipeWithRedirect() {
        NPath file = NPath.ofTempFolder().resolve("out.txt");
        assertOut("", "echo piped | cat > " + file);
        assertOut("piped\n", "cat " + file);
    }

    @Test
    public void testAndOr() {
        assertOut("ok\n", "true && echo ok");
        assertOut("ok\n", "false || echo ok");
        assertOut("", "false && echo ok");
        assertOut("", "true || echo ok");
    }

    @Test
    public void testAndOrWithoutSpaces() {
        assertOut("a\nb\n", "echo a&&echo b");
        assertOut("b\n", "false||echo b");
        assertOut("a\nb\n", "echo a && echo b");
    }

    @Test
    public void testChainedAndOr() {
        assertOut("one\ntwo\n", "true && echo one && echo two");
        assertOut("one\n", "false || echo one || echo two");
        assertOut("yes\n", "false && echo no || echo yes");
        assertOut("yes\n", "true || echo no && echo yes");
    }

    @Test
    public void testLsAndLs() {
        Result once = run("ls");
        Result twice = run("ls && ls");
        Assertions.assertFalse(once.out.isEmpty());
        Assertions.assertEquals(once.out + once.out, twice.out);
    }

    @Test
    public void testBackgroundSuffixWithoutSpaces() throws Exception {
        NPath file = NPath.ofTempFolder().resolve("bg.txt");
        Result r = run("echo bg > " + file + "&");
        Assertions.assertEquals(0, r.code);
        Assertions.assertTrue(waitForFile(file, 5000), "background command did not run");
        Assertions.assertEquals("bg\n", NPath.of(file.toString()).readString());
    }

    @Test
    public void testBackgroundSuffixLs() throws Exception {
        NPath file = NPath.ofTempFolder().resolve("ls.txt");
        Result r = run("ls > " + file + "&");
        Assertions.assertEquals(0, r.code);
        Assertions.assertTrue(waitForFile(file, 5000), "background ls did not run");
    }

    @Test
    public void testBackgroundBinaryOperator() throws Exception {
        NPath file = NPath.ofTempFolder().resolve("bg2.txt");
        Result r = run("echo bg > " + file + " & echo after");
        Assertions.assertEquals("after\n", r.out);
        Assertions.assertTrue(waitForFile(file, 5000), "background command did not run");
        Assertions.assertEquals("bg\n", NPath.of(file.toString()).readString());
    }

    private static boolean waitForFile(NPath file, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (NPath.of(file.toString()).exists()) {
                return true;
            }
            Thread.sleep(20);
        }
        return NPath.of(file.toString()).exists();
    }

    @Test
    public void testSequenceContinuesAfterFailure() {
        assertOut("ok\n", "false; echo ok");
        assertOut("1\n", "test 2 -lt 1; echo $?");
        assertOut("0\n", "true; echo $?");
    }

    @Test
    public void testCommandLinePipe() {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs("-c", "echo hello | cat"));
        NshContext ctx = c.getRootContext();
        NSession session = ctx.getSession();
        session.terminal(NTerminal.ofMem());
        c.run();
        Assertions.assertEquals("hello\n", session.out().toString());
    }

    @Test
    public void testTrailingCommentIsIgnored() {
        assertOut("hi\n", "echo hi # this is a comment");
    }

    @Test
    public void testParenthesesAndNegation() {
        assertOut("ok\n", "! false && echo ok");
        assertOut("ok\n", "(echo ok)");
    }

    @Test
    public void testStderrRedirect() {
        NPath file = NPath.ofTempFolder().resolve("err.txt");
        assertOut("", "/no/such/nsh-command 2> " + file);
        Assertions.assertTrue(NPath.of(file.toString()).readString().contains("nsh-command"));
    }

    @Test
    public void testExternalCommandsInPipelines() {
        assertOut("hello\n", "/bin/echo hello | cat");
        assertOut("hello\n", "echo hello | /bin/cat");
    }

    @Test
    public void testPipeTransfersMoreThanItsBuffer() throws Exception {
        net.thevpc.nsh.util.NshPipe pipe = net.thevpc.nsh.util.NshPipe.of(1024);
        final byte[] data = new byte[300 * 1024];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) i;
        }
        Thread writer = new Thread(() -> {
            try (java.io.OutputStream out = pipe.outputStream()) {
                out.write(data);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
        writer.start();
        java.io.ByteArrayOutputStream received = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        try (java.io.InputStream in = pipe.inputStream()) {
            while ((n = in.read(buffer)) > 0) {
                received.write(buffer, 0, n);
            }
        }
        writer.join();
        Assertions.assertArrayEquals(data, received.toByteArray());
    }
}
