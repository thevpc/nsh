package net.thevpc.nsh.test;

import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.io.NTerminal;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.NshConfig;
import net.thevpc.nsh.eval.NshContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class TestJobs {
    @BeforeAll
    static void openWorkspace() {
        TestUtils.openNewTestWorkspace("--verbose");
    }

    private static class Result {
        String out;
        String err;
        int code;
        long elapsed;
    }

    private static Result run(String script) {
        Nsh c = new Nsh(new NshConfig()
                .setIncludeDefaultBuiltins(true).setIncludeExternalExecutor(true)
                .setArgs());
        NshContext ctx = c.getRootContext();
        NSession session = ctx.getSession();
        session.terminal(NTerminal.ofMem());
        Result r = new Result();
        long start = System.currentTimeMillis();
        r.code = c.executeScript(script, ctx);
        r.elapsed = System.currentTimeMillis() - start;
        r.out = session.out().toString();
        r.err = session.err().toString();
        return r;
    }

    @Test
    public void testJobsListsBackgroundJob() {
        Result r = run("/bin/sleep 0.3 & jobs");
        Assertions.assertTrue(r.out.contains("[1]"), r.out);
        Assertions.assertTrue(r.out.contains("/bin/sleep"), r.out);
    }

    @Test
    public void testWaitWaitsAndReturnsStatus() {
        Result ok = run("/bin/sleep 0.1 & wait; echo $?");
        Assertions.assertEquals("0\n", ok.out);

        Result failed = run("false & wait; echo $?");
        Assertions.assertEquals("1\n", failed.out);
    }

    @Test
    public void testLastBackgroundJobId() {
        Result r = run("/bin/sleep 0.1 & id=$!; wait; echo $id");
        Assertions.assertEquals("1\n", r.out);
    }

    @Test
    public void testKillJob() {
        Result r = run("/bin/sleep 5 & kill %1; wait");
        Assertions.assertTrue(r.elapsed < 4000, "kill did not stop the job: " + r.elapsed + "ms");
    }

    @Test
    public void testDisown() {
        Result r = run("/bin/sleep 0.1 & disown; jobs");
        Assertions.assertEquals("", r.out);
    }

    @Test
    public void testFgWaits() {
        Result r = run("/bin/sleep 0.1 & fg; echo $?");
        Assertions.assertEquals("0\n", r.out);
    }

    @Test
    public void testWaitAny() {
        Result r = run("/bin/sleep 0.1 & /bin/sleep 5 & wait -n");
        Assertions.assertTrue(r.elapsed < 3000, "wait -n did not return after the first job: " + r.elapsed);
    }
}
