package net.thevpc.nsh.eval;

import net.thevpc.nsh.cmd.DefaultNCmdLineComplete;
import net.thevpc.nsh.cmd.NCmdLineComplete;
import net.thevpc.nsh.err.DefaultErrorHandler;
import net.thevpc.nuts.artifact.NDefinition;
import net.thevpc.nuts.artifact.NDescriptor;
import net.thevpc.nuts.artifact.NId;
import net.thevpc.nuts.cmdline.*;
import net.thevpc.nuts.command.NExec;
import net.thevpc.nuts.command.NFetchStrategy;
import net.thevpc.nuts.command.NSearch;
import net.thevpc.nuts.core.NConstants;
import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.core.NWorkspace;
import net.thevpc.nuts.elem.NDescribables;
import net.thevpc.nuts.log.NLog;
import net.thevpc.nuts.platform.NShellFamily;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nuts.io.NPrintStream;
import net.thevpc.nsh.options.autocomplete.NshAutoCompleteCandidate;
import net.thevpc.nsh.cmd.NshBuiltin;
import net.thevpc.nuts.text.NMsg;
import net.thevpc.nuts.util.NFunction;
import net.thevpc.nuts.util.NLiteral;
import net.thevpc.nuts.util.NStringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Created by vpc on 11/4/16.
 */
public abstract class AbstractNshContext implements NshContext {


    private final List<String> args = new ArrayList<>();
    private final NshFdTable fds = new NshFdTable();
    private NSession session;
    private String serviceName;

    @Override
    public NshFdTable fds() {
        return fds;
    }

    @Override
    public InputStream in() {
        return getSession().terminal().in();
    }

    @Override
    public NPrintStream out() {
        return getSession().terminal().out();
    }

    @Override
    public NPrintStream err() {
        return getSession().terminal().err();
    }

    @Override
    public Watcher bindStreams(InputStream out, InputStream err, OutputStream in) {
        WatcherImpl w = new WatcherImpl();
        new Thread(() -> {
            byte[] buffer = new byte[4024];
            int x;
            boolean some = false;
            while (true) {
                if (out != null) {
                    try {
                        if (out.available() > 0) {
                            x = out.read(buffer);
                            if (x > 0) {
                                out().print(buffer, 0, x);
                                some = true;
                            }
                        }
                    } catch (IOException e) {
                        NLog.of(DefaultErrorHandler.class).log(NMsg.ofC("failed : %s", e).asFinestFail(e));
                    }
                }
                if (err != null) {
                    try {
                        if (err.available() > 0) {
                            x = err.read(buffer);
                            if (x > 0) {
                                err().print(buffer, 0, x);
                                some = true;
                            }
                        }
                    } catch (IOException e) {
                        NLog.of(DefaultErrorHandler.class).log(NMsg.ofC("failed : %s", e).asFinestFail(e));
                    }
                }
                if (in != null) {
                    try {
                        if (in().available() > 0) {
                            x = in().read(buffer);
                            if (x > 0) {
                                in.write(buffer, 0, x);
                                some = true;
                            }
                        }
                    } catch (IOException e) {
                        NLog.of(DefaultErrorHandler.class).log(NMsg.ofC("failed : %s", e).asFinestFail(e));
                    }
                }
                if (!some && w.isAskStopped()) {
                    break;
                }
            }
        }).start();
        return w;
    }

    @Override
    public NshContext setOut(PrintStream out) {
        getSession().terminal().out(
                NPrintStream.of(out)
        );
//        commandContext.getTerminal().setOut(workspace.createPrintStream(out,
//                true//formatted
//        ));
        return this;
    }

    public NshContext setErr(PrintStream err) {
        getSession().terminal().err(
                NPrintStream.of(err)
        );
        return this;
    }

    @Override
    public NshContext setIn(InputStream in) {
        getSession().terminal().in(in);
        return this;
    }

    public NshExecutionContext createCommandContext(NshBuiltin command) {
        DefaultNshExecutionContext c = new DefaultNshExecutionContext(this, command);
//        c.setMode(getTerminalMode());
//        c.setVerbose(isVerbose());
        return c;
    }

    @Override
    public List<NshAutoCompleteCandidate> resolveAutoCompleteCandidates(String commandName, List<String> autoCompleteWords, String autoCompleteLine, NArgCompletePosition wordPos) {
        NshBuiltin command = this.builtins().find(commandName);
        NCmdLineComplete autoComplete = new DefaultNCmdLineComplete(wordPos);
        if (command != null) {
            command.autoComplete(new DefaultNshExecutionContext(this, command), autoComplete, commandName, autoCompleteWords, autoCompleteLine);
        } else {
            List<NId> nutsIds = NSearch.of()
                    .fetchStrategy(NFetchStrategy.OFFLINE)
                    .addId(commandName)
                    .latest(true)
                    .getResultIds().toList();
            if (nutsIds.size() == 1) {
                NId selectedId = nutsIds.get(0);
                NDefinition def = NSearch.of()
                        .fetchStrategy(NFetchStrategy.OFFLINE)
                        .addId(selectedId)
                        .getResultDefinitions().findFirst().get();
                NDescriptor d = def.descriptor();
                String nuts_autocomplete_support = NStringUtils.strip(d.getPropertyValue("nuts.autocomplete").flatMap(NLiteral::asString).get());
                if (d.isNutsApplication()
                        || "true".equalsIgnoreCase(nuts_autocomplete_support)
                        || "supported".equalsIgnoreCase(nuts_autocomplete_support)) {
                    NExec t = NExec.of()
                            .grabAll()
                            .command(
                                    selectedId
                                            .longName(),
                                    "--nuts-exec-mode=auto-complete, " + wordPos
                            )
                            .command(autoCompleteWords)
                            .run();
                    if (t.exitCode() == 0) {
                        String rr = t.grabbedOut();
                        for (String s : rr.split("\n")) {
                            s = s.trim();
                            if (s.length() > 0) {
                                if (s.startsWith(NConstants.Apps.AUTO_COMPLETE_CANDIDATE_PREFIX)) {
                                    s = s.substring(NConstants.Apps.AUTO_COMPLETE_CANDIDATE_PREFIX.length()).trim();
                                    NCmdLine args = NCmdLine.of(s, NShellFamily.BASH).expandSimpleOptions(false);
                                    String value = null;
                                    String display = null;
                                    if (args.hasNext()) {
                                        value = args.next().get().image();
                                        if (args.hasNext()) {
                                            display = args.next().get().image();
                                        }
                                    }
                                    if (value != null) {
                                        if (display == null) {
                                            display = value;
                                        }
                                        autoComplete.addCandidate(
                                                NArgCompleteCandidate.of(
                                                        value
                                                )
                                        );
                                    }
                                } else {
                                    //ignore all the rest!
                                    break;
                                }
                            }
                        }
                    }
                }
            }

        }
        List<NshAutoCompleteCandidate> all = new ArrayList<>();
        for (NArgCompleteCandidate a : autoComplete.candidates()) {
            all.add(new NshAutoCompleteCandidate(a.value(), a.display()));
        }
        return all;
    }

    @Override
    public String getAbsolutePath(String path) {
        if (NPath.of(path).isAbsolute()) {
            return getFileSystem().getAbsolutePath(path, getSession());
        }
        return getFileSystem().getAbsolutePath(getDirectory() + "/" + path, getSession());
    }

    @Override
    public String[] expandPaths(String path) {
        return NPath.of(path).walkGlob().map(NFunction.of(NPath::toString).withDescription(NDescribables.ofDesc("toString"))).toArray(String[]::new);
    }

    @Override
    public void copyFrom(NshContext other) {
        if (other != null) {
            setSession(other.getSession() == null ? null : other.getSession().copy());
            setAliases(other.aliases());
            setBuiltins(other.builtins());
            setRootNode(other.getRootNode());
            setParentNode(other.getParentNode());
            setFileSystem(other.getFileSystem());
            setDirectory(other.getDirectory());
            setFunctionManager(other.functions());
        }
    }

    @Override
    public String getServiceName() {
        return serviceName;
    }

    @Override
    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    @Override
    public void setArgs(String[] args) {
        this.args.clear();
        this.args.addAll(Arrays.asList(args));
    }

    @Override
    public String getArg(int index) {
        List<String> argsList = getArgsList();
        if (index >= 0 && index < argsList.size()) {
            String r = argsList.get(index);
            return r == null ? "" : r;
        }
        return "";
    }

    @Override
    public int getArgsCount() {
        return args.size();
    }

    @Override
    public String[] getArgsArray() {
        return args.toArray(new String[0]);
    }

    @Override
    public List<String> getArgsList() {
        return args;
    }

    @Override
    public NSession getSession() {
        return session;
    }

    @Override
    public NshContext setSession(NSession session) {
        this.session = session;
        return this;
    }

    @Override
    public NWorkspace getWorkspace() {
        return getSession().workspace();
    }

}
