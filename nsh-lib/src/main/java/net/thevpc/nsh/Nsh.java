/**
 * ====================================================================
 * Doovos (Distributed Object Oriented Operating System)
 * <p>
 * Doovos is a new Open Source Distributed Object Oriented Operating System
 * Design and implementation based on the Java Platform. Actually, it is a try
 * for designing a distributed operation system in top of existing
 * centralized/network OS. Designed OS will follow the object oriented
 * architecture for redefining all OS resources (memory,process,file
 * system,device,...etc.) in a highly distributed context. Doovos is also a
 * distributed Java virtual machine that implements JVM specification on top the
 * distributed resources context.
 * <p>
 * Doovos BIN is a standard implementation for Doovos boot sequence, shell and
 * common application tools. These applications are running onDoovos guest JVM
 * (distributed jvm).
 * <br>
 * <p>
 * Copyright [2020] [thevpc]
 * Licensed under the GNU LESSER GENERAL PUBLIC LICENSE Version 3 (the "License");
 * you may  not use this file except in compliance with the License. You may obtain
 * a copy of the License at https://www.gnu.org/licenses/lgpl-3.0.en.html
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied. See the License for the specific language
 * governing permissions and limitations under the License.
 * <br> ====================================================================
 */
package net.thevpc.nsh;

import net.thevpc.nsh.err.*;
import net.thevpc.nsh.eval.*;
import net.thevpc.nsh.history.NoHistory;
import net.thevpc.nsh.jobs.DefaultNshJobManager;
import net.thevpc.nsh.jobs.NshJobManager;
import net.thevpc.nsh.options.NshOptions;
import net.thevpc.nsh.parser.nodes.*;
import net.thevpc.nuts.app.NApplication;
import net.thevpc.nuts.artifact.*;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.cmdline.NCmdLineHistory;
import net.thevpc.nuts.command.NCommandConfig;
import net.thevpc.nuts.command.NCustomCmd;
import net.thevpc.nuts.command.NExecutionException;
import net.thevpc.nuts.command.NFetch;
import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.core.NStoreKey;
import net.thevpc.nuts.core.NWorkspace;
import net.thevpc.nuts.elem.NDescribables;

import net.thevpc.nuts.ext.NExtensions;
import net.thevpc.nuts.ext.NServiceLoader;
import net.thevpc.nuts.platform.NEnv;
import net.thevpc.nuts.platform.NLauncherOptions;
import net.thevpc.nuts.io.*;

import net.thevpc.nuts.log.NMsgIntent;
import net.thevpc.nuts.security.NSecurityManager;
import net.thevpc.nuts.reflect.NScorableContext;
import net.thevpc.nsh.options.autocomplete.NshCompleter;
import net.thevpc.nsh.cmd.resolver.NCommandTypeResolver;
import net.thevpc.nsh.cmd.resolver.NshCommandTypeResolver;
import net.thevpc.nsh.cmd.NshBuiltin;
import net.thevpc.nsh.cmd.NshBuiltinCore;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.history.DefaultNshHistory;
import net.thevpc.nsh.history.NshHistory;
import net.thevpc.nsh.options.DefaultNshOptionsParser;
import net.thevpc.nsh.options.NshOptionsParser;
import net.thevpc.nsh.parser.NshParser;
import net.thevpc.nsh.sys.NshToNutsExternalExecutor;
import net.thevpc.nsh.sys.NshExternalExecutor;
import net.thevpc.nsh.util.ByteArrayPrintStream;
import net.thevpc.nsh.util.MemResult;
import net.thevpc.nuts.text.NMsg;
import net.thevpc.nuts.text.NText;
import net.thevpc.nuts.text.NTextStyle;
import net.thevpc.nuts.time.NClock;
import net.thevpc.nuts.log.NLog;
import net.thevpc.nuts.util.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Year;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public class Nsh {
    private static final HashSet<String> CONTEXTUAL_BUILTINS = new HashSet<>(Arrays.asList(
            "showerr", "cd", "set", "unset", "enable",
            "login", "logout", "help", "version", "alias",
            "unalias", "exit"
    ));


    public static final String ENV_PATH = "PATH";
    public static final String ENV_HOME = "HOME";
    private static final Logger LOG = Logger.getLogger(Nsh.class.getName());
    private final NshOptions options;
    private final NshHistory history;
    private final NshJobManager jobManager = new DefaultNshJobManager();
    private final Map<String, String> traps = new LinkedHashMap<>();
    private final ThreadLocal<Boolean> trapRunning = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<Integer> evalDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Boolean> runningProcessSubstitutions = ThreadLocal.withInitial(() -> false);
    private final List<OutputProcessSubstitution> pendingOutputProcessSubstitutions = new ArrayList<>();
    private final List<Thread> processSubstitutionThreads = new ArrayList<>();
    private final List<NshVarListener> listeners = new ArrayList<>();
    protected NshContext rootContext;
    private NClock bootStartMillis;
    private NshEvaluator evaluator;
    private NshErrorHandler errorHandler;
    private NshExternalExecutor externalExecutor;
    private NshCommandTypeResolver commandTypeResolver;
    private NId appId = null;
    private String serviceName = null;
    private Supplier<NMsg> headerMessageSupplier = null;
    private NshConfig configuration;

    public Nsh() {
        this(new NshConfig());
    }

    public Nsh(NshConfig configuration) {
        if (configuration == null) {
            configuration = new NshConfig();
        } else {
            configuration = configuration.copy();
        }
        this.configuration = configuration;
        headerMessageSupplier = configuration.getHeaderMessageSupplier();
        serviceName = configuration.getServiceName();
        String[] args = resolveArgs(configuration.getArgs());
        NshOptionsParser nshOptionsParser = configuration.getOptionsParser();
        NshEvaluator evaluator = configuration.getEvaluator();
        NshCommandTypeResolver commandTypeResolver = configuration.getCommandTypeResolver();
        NshErrorHandler errorHandler = configuration.getErrorHandler();
        NshExternalExecutor externalExecutor = configuration.getExternalExecutor();
        NId appId = configuration.getAppId();

        this.appId = appId;
        this.bootStartMillis = NApplication.of().startTime();
        //super.setCwd(workspace.getConfigManager().getCwd());
        if (this.appId == null) {
            this.appId = NApplication.of().id().orNull();
            if (this.appId == null) {
                this.appId = NId.getForClass(Nsh.class).orNull();
            }
        }
        if (this.appId == null) {
            throw new IllegalArgumentException("unable to resolve application id");
        }
        if (serviceName == null) {
            serviceName = this.appId.artifactId();
        }

        serviceName = resolveServiceName(serviceName, appId);
        if (commandTypeResolver == null) {
            this.commandTypeResolver = new NCommandTypeResolver();
//            this.commandTypeResolver = new DefaultNshCommandTypeResolver();
        } else {
            this.commandTypeResolver = commandTypeResolver;
        }
        if (errorHandler == null) {
            this.errorHandler = new DefaultErrorHandler();
        } else {
            this.errorHandler = errorHandler;
        }
        if (evaluator == null) {
            this.evaluator = new DefaultNshEvaluator();
//            this.evaluator = new NshEvaluatorBase();
        } else {
            this.evaluator = evaluator;
        }
        Boolean includeHistory = configuration.getIncludeHistory();
        if (includeHistory == null) {
            includeHistory = true;
        }
        if(includeHistory) {
            NshHistory history = configuration.getHistory();
            if (history == null) {
                this.history = new DefaultNshHistory();
            } else {
                this.history = history;
            }
        }else{
            this.history = new NoHistory();
        }
        if (nshOptionsParser == null) {
            nshOptionsParser = new DefaultNshOptionsParser();
        }
        NshOptions initialOptions = configuration.getOptions();
        NshOptions resolvedOptions;
        if (initialOptions != null) {
            resolvedOptions = initialOptions.copy();
            if (args.length > 0) {
                resolvedOptions = nshOptionsParser.parse(NCmdLine.of(args), resolvedOptions);
            }
        } else {
            resolvedOptions = nshOptionsParser.parse(NCmdLine.of(args));
        }
        this.options = resolvedOptions;
        if (externalExecutor == null) {
            boolean includeExternalExecutor = configuration.getIncludeExternalExecutor() != null && configuration.getIncludeExternalExecutor();
            if (includeExternalExecutor) {
                this.externalExecutor = new NshToNutsExternalExecutor();
//                this.externalExecutor = new NshNoExternalExecutor();
            }
        } else {
            this.externalExecutor = externalExecutor;
        }
        if (options.getServiceName() == null) {
            options.setServiceName(serviceName == null ? "nsh" : serviceName);
        }

        NshContext _rootContext = getRootContext();

        NWorkspace.of().setProperty(NshContext.class.getName(), _rootContext);
        _rootContext.setSession(NSession.of());
        //add default commands
        List<NshBuiltin> allCommand = new ArrayList<>();
        NScorableContext constraints = NScorableContext.of(this);

        Predicate<NshBuiltin> filter = new NshBuiltinPredicate(configuration);
        NExtensions extensions = NExtensions.of();
        for (NshBuiltin command : NServiceLoader.of(NshBuiltin.class, Nsh.class, Thread.currentThread().getContextClassLoader())
                .loadAll(this)) {
            NshBuiltin old = _rootContext.builtins().find(command.getName());
            if (old != null && extensions.getInstanceScorable(old,NshBuiltin.class).get().getScore(constraints) >= extensions.getInstanceScorable(command,NshBuiltin.class).get().getScore(constraints)) {
                continue;
            }
            if (filter.test(command)) {
                allCommand.add(command);
            }
        }
        _rootContext.builtins().set(allCommand.toArray(new NshBuiltin[0]));
        _rootContext.getUserProperties().put(NshContext.class.getName(), _rootContext);

        try {
            NPath histFile = this.history.getHistoryFile();
            if (histFile == null) {
                histFile = NPath.of(NStoreKey.ofVar(this.appId)).resolve((serviceName == null ? "" : serviceName) + ".history");
                this.history.setHistoryFile(histFile);
                if (histFile.exists()) {
                    this.history.load(histFile);
                }
            }
        } catch (Exception ex) {
            NLog.of(Nsh.class)
                    .log(NMsg.ofC("error resolving history file %s", this.history.getHistoryFile()).asError(ex));
        }
        NWorkspace.of().setProperty(NshHistory.class.getName(), this.history);

    }

    private static String[] resolveArgs(String[] args) {
        if (args != null) {
            return args;
        }
        try {
            NApplication app = NApplication.of();
            if (app != null) {
                List<String> a = app.arguments();
                if (a != null) {
                    return a.toArray(new String[0]);
                }
            }
        } catch (Exception ex) {
            // ignore
        }
        return new String[0];
    }

    private static String resolveServiceName(String serviceName, NId appId) {
        if ((serviceName == null || serviceName.trim().isEmpty())) {
            if (appId == null) {
                appId = NId.getForClass(Nsh.class).get();
            }
            serviceName = appId.artifactId();
        }
        return serviceName;
    }

    public static void uninstallFromNuts() {
        NLog log = NLog.of(Nsh.class);
        log.log(NMsg.ofP("[nsh] uninstallation...").withLevel(Level.CONFIG).withIntent(NMsgIntent.NOTICE));
        try {
            try {
                NWorkspace.of().removeCommandFactory("nsh");
            } catch (Exception notFound) {
                //ignore!
            }
            Set<String> uninstalled = new TreeSet<>();
            for (NCustomCmd command : NWorkspace.of().findCommandsByOwner(NApplication.of().id().orNull())) {
                try {
                    NWorkspace.of().removeCommand(command.name());
                    uninstalled.add(command.name());
                } catch (Exception ex) {
                    if (NSession.of().isPlainTrace()) {
                        NSession.of().err().println(NMsg.ofC("unable to unregister %s.",
                                NText.ofStyled(command.name(), NTextStyle.primary3())
                        ));
                    }
                }
            }
            if (!uninstalled.isEmpty()) {
                log.log(NMsg.ofC("[nsh] unregistered %s nsh commands : %s", uninstalled.size(),
                        String.join(", ", uninstalled))
                        .withLevel(Level.CONFIG).withIntent(NMsgIntent.NOTICE)
                );
            }
        } catch (Exception ex) {
            //ignore
        }
    }

    public void addVarListener(NshVarListener listener) {
        this.listeners.add(listener);
    }

    public void removeVarListener(NshVarListener listener) {
        this.listeners.add(listener);
    }

    public NshVarListener[] getVarListeners() {
        return listeners.toArray(new NshVarListener[0]);
    }

    public NshEvaluator getEvaluator() {
        return evaluator;
    }

    public void setEvaluator(NshEvaluator evaluator) {
        this.evaluator = evaluator;
    }

    public NshCommandTypeResolver getCommandTypeResolver() {
        return commandTypeResolver;
    }

    public void setCommandTypeResolver(NshCommandTypeResolver whichResolver) {
        this.commandTypeResolver = whichResolver;
    }

    public NshExternalExecutor getExternalExecutor() {
        return externalExecutor;
    }

    public NshJobManager getJobManager() {
        return jobManager;
    }

    public Map<String, String> getTraps() {
        return traps;
    }

    public boolean hasTrap(String signal) {
        String command = traps.get(signal);
        return command != null && !command.isEmpty();
    }

    public void registerOutputProcessSubstitution(NshCommandNode command, NPath path, NshContext context) {
        synchronized (pendingOutputProcessSubstitutions) {
            pendingOutputProcessSubstitutions.add(new OutputProcessSubstitution(command, path, context));
        }
    }

    public OutputProcessSubstitution takeOutputProcessSubstitution(String path) {
        if (path == null) {
            return null;
        }
        synchronized (pendingOutputProcessSubstitutions) {
            for (int i = 0; i < pendingOutputProcessSubstitutions.size(); i++) {
                OutputProcessSubstitution item = pendingOutputProcessSubstitutions.get(i);
                if (path.equals(item.path.toString()) || path.equals(item.path.toAbsolute().toString())) {
                    pendingOutputProcessSubstitutions.remove(i);
                    return item;
                }
            }
        }
        return null;
    }

    public Thread startProcessSubstitutionConsumer(final OutputProcessSubstitution item,
                                                   final InputStream consumerInput) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    NshContext child = createNewContext(item.context);
                    child.setIn(consumerInput);
                    evalNode(item.command, child);
                } catch (Exception ex) {
                    // a process substitution consumer failure must not break the shell
                } finally {
                    synchronized (processSubstitutionThreads) {
                        processSubstitutionThreads.remove(Thread.currentThread());
                    }
                    try {
                        consumerInput.close();
                    } catch (Exception ex) {
                        // ignore
                    }
                    try {
                        item.path.delete();
                    } catch (Exception ex) {
                        // ignore
                    }
                }
            }
        }, "nsh-psub-out");
        thread.setDaemon(true);
        synchronized (processSubstitutionThreads) {
            processSubstitutionThreads.add(thread);
        }
        thread.start();
        return thread;
    }

    public void joinProcessSubstitutions() {
        List<Thread> threads;
        synchronized (processSubstitutionThreads) {
            if (processSubstitutionThreads.isEmpty()) {
                return;
            }
            threads = new ArrayList<>(processSubstitutionThreads);
            processSubstitutionThreads.clear();
        }
        for (Thread thread : threads) {
            if (thread == Thread.currentThread()) {
                continue;
            }
            try {
                thread.join(30000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public void runPendingProcessSubstitutions() {
        if (Boolean.TRUE.equals(runningProcessSubstitutions.get())) {
            return;
        }
        runningProcessSubstitutions.set(true);
        try {
            List<OutputProcessSubstitution> pending;
            synchronized (pendingOutputProcessSubstitutions) {
                if (pendingOutputProcessSubstitutions.isEmpty()) {
                    return;
                }
                pending = new ArrayList<>(pendingOutputProcessSubstitutions);
                pendingOutputProcessSubstitutions.clear();
            }
            for (OutputProcessSubstitution item : pending) {
                NshContext child = createNewContext(item.context);
                try (InputStream in = item.path.inputStream()) {
                    child.setIn(in);
                    evalNode(item.command, child);
                } catch (Exception ex) {
                    // a process substitution consumer failure must not break the shell
                } finally {
                    try {
                        item.path.delete();
                    } catch (Exception ex) {
                        // ignore
                    }
                }
            }
        } finally {
            runningProcessSubstitutions.set(false);
        }
    }

    public static class OutputProcessSubstitution {
        final NshCommandNode command;
        final NPath path;
        final NshContext context;

        OutputProcessSubstitution(NshCommandNode command, NPath path, NshContext context) {
            this.command = command;
            this.path = path;
            this.context = context;
        }

        public NshCommandNode getCommand() {
            return command;
        }

        public NPath getPath() {
            return path;
        }

        public NshContext getContext() {
            return context;
        }
    }

    public void runTrap(String signal, NshContext context) {        if (Boolean.TRUE.equals(trapRunning.get())) {
            return;
        }
        String command = traps.get(signal);
        if (command == null || command.isEmpty()) {
            return;
        }
        trapRunning.set(true);
        try {
            executeScript(command, context);
        } catch (Throwable ex) {
            // a trap must not break the shell
        } finally {
            trapRunning.set(false);
        }
    }

    public void runExitTraps(NshContext context) {
        String command = traps.get("EXIT");
        if (command != null && !command.isEmpty()) {
            traps.remove("EXIT");
            try {
                executeScript(command, context);
            } catch (Throwable ex) {
                // an EXIT trap must not hide the shell's own exit
            }
        }
    }

    public void setExternalExecutor(NshExternalExecutor externalExecutor) {
        this.externalExecutor = externalExecutor;
    }

    public NshErrorHandler getErrorHandler() {
        return errorHandler;
    }

    public void setErrorHandler(NshErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
    }

    public List<String> findFiles(final String namePattern, boolean exact, String parent) {
        if (exact) {
            String[] all = NPath.of(parent).stream()
                    .filter(NPredicate.of((NPath x) -> namePattern.equals(x.name())).withDescription(NDescribables.ofDesc("name='" + namePattern + "'")))
                    .map(NFunction.of(NPath::toString).withDescription(NDescribables.ofDesc("toString"))).toArray(String[]::new);
            return Arrays.asList(all);
        } else {
            final Pattern o = Pattern.compile(namePattern);
            String[] all = NPath.of(parent).stream()
                    .filter(NPredicate.of((NPath x) -> o.matcher(x.name()).matches()).withDescription(NDescribables.ofDesc("name~~'" + namePattern + "'")))
                    .map(NFunction.of(NPath::toString).withDescription(NDescribables.ofDesc("toString"))).toArray(String[]::new);
            return Arrays.asList(all);
        }
    }

    protected NshContext createRootContext(String serviceName, String[] args) {
        return createContext(null, null, null, null, serviceName, args);
    }

    public NshContext createNewContext(NshContext parentContext) {
        return createNewContext(parentContext, parentContext.getServiceName(), parentContext.getArgsArray());
    }

    public NshContext createNewContext(NshContext ctx, String serviceName, String[] args) {
        return createContext(ctx, null, null, null, serviceName, args);
    }

    public NshContext createInlineContext(NshContext ctx, String serviceName, String[] args) {
        if (ctx == null) {
            ctx = getRootContext();
        }
        NshContextForSource c = new NshContextForSource(ctx);
        c.setServiceName(serviceName);
        c.setArgs(args);
        return c;
    }

    /**
     * Creates a context for a redirection. Unlike a pipeline stage or a
     * background job, a redirected command is not a subshell: it must share
     * variables/functions with its parent, but it needs its own copied session
     * so that only its streams are replaced.
     */
    public NshContext createRedirectContext(NshContext ctx) {
        if (ctx == null) {
            ctx = getRootContext();
        }
        NshContextForSource c = new NshContextForSource(ctx);
        c.setServiceName(ctx.getServiceName());
        c.setArgs(ctx.getArgsArray());
        c.setSession(ctx.getSession().copy());
        c.setFds(ctx.fds().copy());
        return c;
    }

    public NshCommandNode createCommandNode(String[] args) {
        return NshParser.createCommandNode(args);
    }

    public NshContext getRootContext() {
        if (rootContext == null) {
            rootContext = createRootContext(options.getServiceName(), options.getCommandArgs().toArray(new String[0]));
        }
        return rootContext;
    }

    public void executeLine(String line, boolean storeResult, NshContext context) {
        if (context == null) {
            context = getRootContext();
        }
        boolean success = false;
        if (line.trim().length() > 0 && !line.trim().startsWith("#")) {
            try {
                getHistory().add(line);
                NshCommandNode nn = parseScript(line);
                int i = context.nsh().evalNode(nn, context);
                success = i == 0;
            } catch (NshQuitException e) {
                throw e;
            } catch (Throwable e) {
                if (storeResult) {
                    onResult(e, context);
                } else {
                    if (e instanceof RuntimeException) {
                        throw e;
                    }
                    if (e instanceof Error) {
                        throw e;
                    }
                    throw new RuntimeException(e);
                }
            }
            if (storeResult) {
                if (success) {
                    onResult(null, context);
                    try {
                        history.save();
                    } catch (Exception e) {
                        //e.printStackTrace();
                    }
                }
            }
        }
    }

    public int onResult(int r, NshContext context) {
        context.setLastResult(new NshResult(r, null, null));
        return r;
    }

    public int onResult(Throwable th, NshContext context) {
        if (th == null) {
            context.setLastResult(new NshResult(0, null, null));
            return 0;
        }
        if (th instanceof NshQuitException) {
            throw (NshQuitException) th;
        }
        if (getErrorHandler().isQuitException(th)) {
            if (th instanceof RuntimeException) {
                throw (RuntimeException) th;
            }
            throw new NshQuitException(th, 100);
        }

        if (th instanceof NshStatusException) {
            int errorCode = ((NshStatusException) th).exitCode();
            context.setLastResult(new NshResult(errorCode, null, null));
            return errorCode;
        }

        if (th instanceof NshException) {
            NshException je = (NshException) th;
            int errorCode = je.exitCode();
            String lastErrorMessage = getErrorHandler().errorToMessage(th);
            context.setLastResult(new NshResult(errorCode, lastErrorMessage, th));
            if (errorCode != NExecutionException.SUCCESS) {
                getErrorHandler().onError(lastErrorMessage, th, context);
            }
            return errorCode;
        }

        int errorCode = getErrorHandler().errorToCode(th);
        String lastErrorMessage = getErrorHandler().errorToMessage(th);
        context.setLastResult(new NshResult(errorCode, lastErrorMessage, th));
        if (errorCode != 0) {
            getErrorHandler().onError(lastErrorMessage, th, context);
        }
        return errorCode;
    }

    public int onResult(int errorCode, Throwable th, NshContext context) {
        if (errorCode != 0) {
            if (th == null) {
                th = new RuntimeException("error occurred. Error Code #" + errorCode);
            }
        } else {
            th = null;
        }
        String lastErrorMessage = th == null ? null : getErrorHandler().errorToMessage(th);
        context.setLastResult(new NshResult(errorCode, lastErrorMessage, th));
        if (errorCode != 0) {
            getErrorHandler().onError(lastErrorMessage, th, context);
        }
        return errorCode;
    }

    public int executeCommand(String[] command, NshContext context) {
        context.setServiceName(command[0]);
        context.setArgs(Arrays.copyOfRange(command, 1, command.length));
        return context.nsh().evalNode(createCommandNode(command), context);
    }

    public void addToHistory(String[] command) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < command.length; i++) {
            String arg = command[i];
            if (i > 0) {
                sb.append(" ");
            }
            if (arg.contains(" ")) {
                sb.append("\"").append(arg).append("\"");
            } else {
                sb.append(arg);
            }
        }
        getHistory().add(sb.toString());
    }

    public int executePreparedCommand(String[] command,
                                      boolean considerAliases, boolean considerBuiltins, boolean considerExternal,
                                      NshContext context
    ) {
        return executePreparedCommand(command, considerAliases, true, considerBuiltins, considerExternal, context);
    }

    public int executePreparedCommand(String[] command,
                                      boolean considerAliases, boolean considerFunctions,
                                      boolean considerBuiltins, boolean considerExternal,
                                      NshContext context
    ) {
        context.nsh().traceExecution(() -> String.join(" ", command), context);
        String cmdToken = command[0];
        NPath cmdPath = NPath.of(cmdToken);
        if (!cmdPath.isName()) {
            if (isScriptFile(cmdPath)) {
                return executeServiceFile(createNewContext(context, cmdPath.toString(),
                        Arrays.copyOfRange(command, 1, command.length)), false);
            } else {
                final NshExternalExecutor externalExec = getExternalExecutor();
                if (externalExec == null) {
                    throw new NshException(NMsg.ofC("not found %s", cmdToken), 101);
                }
                return externalExec.execExternalCommand(command, context);
            }
        } else {
            List<String> cmds = new ArrayList<>(Arrays.asList(command));
            String a = considerAliases ? context.aliases().get(cmdToken) : null;
            if (a != null) {
                NshNode node0 = null;
                try {
//                    NshParser parser = new NshParser();
//                    node0 = parser.parse(a);

                    node0 = NshParser.fromString(a).parse();

                } catch (Exception ex) {
                    Logger.getLogger(Nsh.class.getName()).log(Level.SEVERE, null, ex);
                }
                if (node0 instanceof NshCmdLineNode) {
                    NshCmdLineNode nn = (NshCmdLineNode) node0;
                    List<String> newCmd = new ArrayList<>();
                    for (NshArgumentNode item : nn) {
                        newCmd.addAll(Arrays.asList(item.evalString(context)));
                    }
                    for (int i = 1; i < cmds.size(); i++) {
                        newCmd.add(cmds.get(i));
                    }
                    cmds.clear();
                    cmds.addAll(newCmd);
                } else {
                    throw new IllegalArgumentException("invalid  alias " + a);
                }
            } else {
                a = cmdToken;
            }
            if (!cmds.isEmpty()) {
                // alias expansion may have changed the command name
                a = cmds.get(0);
            }
            NshFunction nshFunction = considerFunctions ? context.functions().findFunction(a) : null;
            if (nshFunction != null && nshFunction.isEnabled()) {
                try {
                    return nshFunction.exec(cmds.toArray(new String[0]), context);
                } catch (NshException ex) {
                    throw ex;
                } catch (Exception ex) {
                    throw new NshException(NMsg.ofC("%s", ex), ex, 1);
                }
            }
            NshBuiltin nshCommand = considerBuiltins ? context.builtins().find(a) : null;
            if (nshCommand != null && nshCommand.isEnabled()) {
                ArrayList<String> arg2 = new ArrayList<String>(cmds);
                arg2.remove(0);
                nshCommand.exec(arg2.toArray(new String[0]), context.createCommandContext(nshCommand));
                return 0;
            } else {
                if (considerExternal) {
                    final NshExternalExecutor externalExec = getExternalExecutor();
                    if (externalExec == null) {
                        throw new NshException(NMsg.ofC("not found %s", cmdToken), 101);
                    }
                    return externalExec.execExternalCommand(cmds.toArray(new String[0]), context);
                } else {
                    throw new NshException(NMsg.ofC("not found %s", cmdToken), 101);
                }
            }
        }
    }

    private boolean isScriptFile(NPath cmdPath) {
        if (cmdPath.name().endsWith(".nsh")) {
            return true;
        }
        if (cmdPath.name().endsWith(".sh")) {
            return true;
        }
        if (cmdPath.exists()) {
            try {
                String firstLine = cmdPath.lines().findFirst().orElse(null);
                if (firstLine != null) {
                    if (firstLine.startsWith("#!/bin/sh")) {
                        return true;
                    }
                    if (firstLine.startsWith("#!/bin/bash")) {
                        return true;
                    }
                    if (firstLine.startsWith("#!/bin/nsh")) {
                        return true;
                    }
                }
            } catch (Exception ex) {
                // binary files are not scripts; decoding their first line may fail
            }
        }
        return false;
    }

    public void run() {
        try {
            if (NApplication.of().completePosition() != null) {
                return;
            }
            NshContext rootContext = getRootContext();
            if (getOptions().isHelp()) {
                executeHelp(rootContext);
                return;
            }
            if (getOptions().isVersion()) {
                executeVersion(rootContext);
                return;
            }
            String[] commandArgs = getOptions().getCommandArgs().toArray(new String[0]);
            if (getOptions().isCommand()) {
                rootContext.setArgs(new String[0]);
                int r = 0;
                try {
                    if (commandArgs.length == 0) {
                        //
                    } else if (commandArgs.length == 1) {
                        r = executeServiceStream(rootContext, getOptions().getServiceName(), new ByteArrayInputStream(commandArgs[0].getBytes()));
                    } else {
                        boolean bashMode = getOptions().isBash() || getOptions().isPosix();
                        String firstArg = commandArgs[0];
                        if (!bashMode && !firstArg.contains(" ") && !firstArg.contains("\t") && !firstArg.contains("\n") && !firstArg.contains(";")) {
                            r = executeServiceStream(rootContext, getOptions().getServiceName(), new ByteArrayInputStream(
                                    NCmdLine.of(commandArgs).toString().getBytes()
                            ));
                        } else {
                            String script = firstArg;
                            String script0 = commandArgs[1];
                            String[] scriptArgs = Arrays.copyOfRange(commandArgs, 2, commandArgs.length);
                            rootContext.setServiceName(script0);
                            rootContext.setArgs(scriptArgs);
                            r = executeServiceStream(rootContext, script0, new ByteArrayInputStream(script.getBytes()));
                        }
                    }
                } catch (NshQuitException q) {
                    r = q.exitCode();
                }
                if (r == NExecutionException.SUCCESS) {
                    return;
                }
                onQuit(new NshQuitException(r));
                return;
            }
            if (getOptions().isReadCommandsFromStdIn()) {
                int r = 0;
                try {
                    r = executeServiceStream(rootContext, "in", rootContext.in());
                } catch (NshQuitException q) {
                    r = q.exitCode();
                }
                if (r == NExecutionException.SUCCESS) {
                    return;
                }
                onQuit(new NshQuitException(r));
                return;
            }

            if (!getOptions().getFiles().isEmpty()) {
                int r = 0;
                for (String file : getOptions().getFiles()) {
                    try {
                        r = executeServiceFile(createNewContext(rootContext, file, commandArgs), false);
                    } catch (NshQuitException q) {
                        r = q.exitCode();
                    }
                    if (r != 0) {
                        break;
                    }
                }
                if (r == NExecutionException.SUCCESS) {
                    return;
                }
                onQuit(new NshQuitException(r));
                return;
            }
            if (getOptions().isEffectiveInteractive()) {
                executeInteractive(rootContext);
            }
        } catch (NExecutionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new NExecutionException(NMsg.ofC("%s", ex), ex, NExecutionException.ERROR_1);
        } finally {
            runExitTraps(getRootContext());
        }
    }

    protected String readInteractiveLine(NshContext context) {
        NTerminal terminal = context.getSession().terminal();
        return terminal.readLine(getPromptString(context));
    }

    protected void printHeader(NPrintStream out) {
        NMsg m = null;
        if (headerMessageSupplier != null) {
            m = headerMessageSupplier.get();
            if (m == null) {
                return;
            }
        }
        if (m == null) {
            NDescriptor resultDescriptor = null;
            if (appId != null) {
                try {
                    resultDescriptor = NFetch.of(appId)
                            .dependencyFilter(NDependencyFilter.ofRunnable())
                            .getResultDescriptor();
                } catch (Exception ex) {
                    //just ignore
                }
            }
            NDescriptorContributor contributor = null;
            if (resultDescriptor != null) {
                for (NDescriptorContributor c : resultDescriptor.developers()) {
                    contributor = c;
                    break;
                }
            }
            String copyRight = null;
            if (resultDescriptor != null && resultDescriptor.licenses() != null) {
                for (NDescriptorLicense license : resultDescriptor.licenses()) {
                    if (!NBlankable.isBlank(license.date())) {
                        copyRight = license.date();
                        break;
                    }
                }
            }
            if (resultDescriptor != null && resultDescriptor.licenses() != null) {
                for (NDescriptorLicense license : resultDescriptor.licenses()) {
                    if (!NBlankable.isBlank(license.name())) {
                        copyRight = license.name();
                        break;
                    }
                }
            }
            if (NBlankable.isBlank(copyRight)) {
                copyRight = String.valueOf(Year.now().getValue());
            }
            m = NMsg.ofC("%s v%s (c) %s",
                    NMsg.ofStyledPrimary1(NStringUtils.firstNonNull(serviceName, "app")),
                    (appId == null || appId.version().isBlank()) ?
                            getRootContext().getWorkspace().runtimeId().version() :
                            appId.version()
                    , NStringUtils.firstNonBlank(contributor == null ? null : NStringUtils.firstNonBlankStripped(
                            contributor.name(),
                            contributor.email(),
                            contributor.id()
                    ),"thevpc"),
                    copyRight
            );
        }
        out.println(m);
    }

    protected void executeHelp(NshContext context) {
        context.out().println("Syntax : nsh [<FILE>]\n");
        context.out().println("    <FILE> : if present content will be processed as input\n");
    }

    protected void executeVersion(NshContext context) {
        context.out().println(NApplication.of().id().get().version());
    }

    protected void executeInteractive(NshContext context) {
        NSystemTerminal.enableRichTerm();
        NPath appVarFolder = NApplication.of().varFolder();
        if (appVarFolder == null) {
            appVarFolder = NPath.of(NStoreKey.ofVar(NId.get("net.thevpc.nsh:nsh").get()));
        }
        NIO.of().systemTerminal()
                .commandAutoCompleteResolver(new NshCompleter())
                .commandHistory(
                        NCmdLineHistory.of()
                                .path(appVarFolder.resolve("nsh-history.hist"))
                );
        prepareContext(getRootContext());
        printHeader(context.out());
        if (getOptions().isLogin()) {
            executeLoginScripts();
        }

        while (true) {
            String line = null;
            try {
                line = readInteractiveLine(context);
            } catch (NCancelException ex) {
                throw ex;
            } catch (Exception ex) {
                onResult(ex, context);
                break;
            }
            if (line == null) {
                break;
            }
            if (line.trim().length() > 0) {
                try {
                    executeLine(line, true, context);
                } catch (NCancelException ex) {
                    onQuit(new NshQuitException(NExecutionException.INTERRUPT));
                    return;
                } catch (NshQuitException q) {
                    if (getOptions().isLogin()) {
                        executeLogoutScripts();
                    }
                    if (q.exitCode() == NExecutionException.SUCCESS) {
                        return;
                    }
                    onQuit(q);
                    return;
                }
            }
        }
        if (getOptions().isLogin()) {
            executeLogoutScripts();
        }
        onQuit(new NshQuitException(0));
    }

    private void executeLoginScripts() {
        if (!getOptions().isNoProfile()) {
            for (String profileFile : new String[]{
                    "/etc/profile",
                    (getOptions().isPosix()) ? null : "~/.bash_profile",
                    (getOptions().isPosix()) ? null : "~/.bash_login",
                    "~/.profile",
                    getOptions().isBash() || getOptions().isPosix() ? null : getOptions().getStartupScript()
            }) {
                if (profileFile != null) {
                    if (profileFile.startsWith("~/") || profileFile.startsWith("~\\")) {
                        profileFile = System.getProperty("user.home") + profileFile.substring(1);
                    }
                    executeServiceFile(createNewContext(getRootContext(), profileFile, new String[0]), true);
                }
            }
        }
    }

    private void executeLogoutScripts() {
        if (!getOptions().isNoProfile()) {
            for (String profileFile : new String[]{
                    (getOptions().isPosix()) ? null : "~/.bash_logout",
                    (getOptions().isBash() || getOptions().isPosix()) ? null : getOptions().getStartupScript()
            }) {
                if (profileFile != null) {
                    if (profileFile.startsWith("~/") || profileFile.startsWith("~\\")) {
                        profileFile = System.getProperty("user.home") + profileFile.substring(1);
                    }
                    executeServiceFile(createNewContext(getRootContext(), profileFile, new String[0]), true);
                }
            }
        }
    }

    protected void onQuit(NshQuitException quitException) {
        getHistory().save();
        if (quitException.exitCode() == 0) {
            return;
        }
        throw new NExecutionException(NMsg.ofC("%s", quitException), quitException.exitCode());
//        throw quitException;
    }

    public int executeServiceFile(NshContext context, boolean ignoreIfNotFound) {
        String file = context.getServiceName();
        if (file != null) {
            file = NPath.of(file).toAbsolute(context.getDirectory()).toString();
        }
        if (file == null || !NPath.of(file).exists()) {
            if (ignoreIfNotFound) {
                return 0;
            }
            throw new NshException(NMsg.ofC("file not found : %s", file), 1);
        }
        try (InputStream stream = NPath.of(file).inputStream()) {
            return executeServiceStream(context, file, stream);
        } catch (IOException ex) {
            throw new NshException(ex, 1);
        }
    }

    public int executeServiceStream(NshContext context, String serviceName, InputStream stream) {
        context.setServiceName(serviceName);
        NshCommandNode ii = parseScript(stream);
        if (ii == null) {
            return 0;
        }
        NshContext c = context.setRootNode(ii);//.setParent(null);
        return context.nsh().evalNode(ii, c);
    }

    public int executeScript(String text, NshContext context) {
        if (context == null) {
            context = getRootContext();
        }
        if (text == null || text.trim().isEmpty()) {
            return 0;
        }
        NshCommandNode ii = parseScript(text);
        if (ii == null) {
            return 0;
        }
        NshContext c = context.setRootNode(ii);//.setParent(null);
        return evalNode(ii, c);
    }

    public int evalNode(NshCommandNode node, NshContext context) {
        int depth = evalDepth.get();
        evalDepth.set(depth + 1);
        try {
            return evalNode0(node, context);
        } finally {
            evalDepth.set(depth);
            if (depth == 0) {
                runPendingProcessSubstitutions();
                joinProcessSubstitutions();
            }
        }
    }

    private int evalNode0(NshCommandNode node, NshContext context) {
        if (hasTrap("DEBUG")) {
            runTrap("DEBUG", context);
        }
        try {
            int r = node.eval(context);
            onResult(r, context);
            if (r != 0 && hasTrap("ERR")) {
                runTrap("ERR", context);
            }
            return r;
        } catch (NshUniformException th) {
            if (th.isQuit()) {
                onResult(null, context);
                th.throwQuit();
                return 0;
            } else {
                onResult(th, context);
                throw th;
            }
        } catch (NshQuitException th) {
            throw th;
        } catch (NshReturnException th) {
            throw th;
        } catch (NshBreakException th) {
            throw th;
        } catch (NshContinueException th) {
            throw th;
        } catch (NshStatusException th) {
            onResult(th, context);
            return th.exitCode();
        } catch (Exception th) {
            if (getErrorHandler().isQuitException(th)) {
                onResult(null, context);
                throw new NshUniformException(getErrorHandler().errorToCode(th), true, th);
            }
            onResult(th, context);
            context.err().println(NMsg.ofC("error: %s", th));
            int code = getErrorHandler().errorToCode(th);
            if (code != 0 && hasTrap("ERR")) {
                runTrap("ERR", context);
            }
            return code;
        }
    }

    public int safeEval(NshCommandNode n, NshContext context) {
        boolean success = false;
        try {
            n.eval(context);
            success = true;
        } catch (Exception ex2) {
            return onResult(ex2, context);
        }
        if (success) {
            return onResult(null, context);
        }
        throw new IllegalArgumentException("Unexpected behaviour");
    }

    //    public String getPromptString() {
//        return getPromptString(getRootContext());
//    }
    protected NMsg getPromptString(NshContext context) {
        NSession session = context.getSession();
//        String wss = ws == null ? "" : new File(getRootContext().getAbsolutePath(ws.config().getWorkspaceLocation().toString())).getName();
        String login = null;
        if (session != null) {
            login = NSecurityManager.of().currentUsername();
        }
        String prompt = ((login != null && login.length() > 0 && !"anonymous".equals(login)) ? (login + "@") : "");
        if (!NBlankable.isBlank(getRootContext().getServiceName())) {
            prompt = prompt + getRootContext().getServiceName();
        }
        prompt += "> ";
        return NMsg.ofP(prompt);
    }

    protected String getPromptString0(NshContext context) {

        String promptValue = context.vars().getAll().getProperty("PS1");
        if (promptValue == null) {
            promptValue = "\\u> ";
        }
        char[] promptChars = promptValue.toCharArray();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < promptChars.length; i++) {
            char c = promptChars[i];
            if (c == '\\' && i < (promptChars.length - 1)) {
                i++;
                c = promptChars[i];
                switch (c) {
                    case 'W': {
                        s.append(context.getDirectory());
                        break;
                    }
                    case 'u': {
                        s.append(context.vars().getAll().getProperty("USER", "anonymous"));
                        break;
                    }
                    case 'h': {
                        String h = context.vars().getAll().getProperty("HOST", "nowhere");
                        if (h.contains(".")) {
                            h = h.substring(0, h.indexOf('.'));
                        }
                        s.append(h);
                        break;
                    }
                    case 'H': {
                        s.append(context.vars().getAll().getProperty("HOST", "nowhere"));
                        break;
                    }
                    default: {
                        s.append('\\').append(c);
                        break;
                    }
                }
            } else {
                s.append(c);
            }
        }
        return s.toString();

    }

    //    public String evalAsString(String param, NshContext context) {
//        Properties envs = new Properties();
//        Properties processEnvs = context.vars().getAll();
//        for (Entry<Object, Object> entry : processEnvs.entrySet()) {
//            envs.put(entry.getKey(), entry.getValue());
//        }
//        StringBuilder sb = new StringBuilder();
//        for (int i = 0; i < param.length(); i++) {
//            char c = param.charAt(i);
//            if (c == '$') {
//                StringBuilder var = new StringBuilder();
//                i++;
//                if (i < param.length()) {
//                    if (param.charAt(i) != '{') {
//                        while (i < param.length()
//                                && ((param.charAt(i) >= 'a' && param.charAt(i) <= 'z')
//                                || (param.charAt(i) >= 'A' && param.charAt(i) <= 'Z')
//                                || (param.charAt(i) >= 'O' && param.charAt(i) <= '9')
//                                || (param.charAt(i) == '_'))) {
//                            var.append(param.charAt(i++));
//                        }
//                        i--;
//                    } else {
//                        i++;//ignore '{'
//                        while (i < param.length() && (param.charAt(i) != '}')) {
//                            var.append(param.charAt(i++));
//                        }
//                    }
//                } else {
//                    var.append('$');
//                }
//                Object obj = envs.get(var.toString());
//                sb.append(obj == null ? "" : String.valueOf(obj));
//            } else {
//                sb.append(c);
//            }
//        }
//        return sb.toString();
//    }
//
//    public String[] findExecFilesInPath(String filePath, String[] classNames, NshContext context) {
//        ArrayList<String> found = new ArrayList<String>();
//        File f = new File(filePath);
//        if (!f.exists()) {
//            return new String[0];
//        }
//        if (f.isDirectory()) {
//            for (String ff : classNames) {
//                File f2 = new File(f, ff);
//                if (f2.exists()) {
//                    found.add(f2.getPath());
//                }
//            }
//        }
//        return found.toArray(new String[found.size()]);
//    }
//
//    public String[] findClassesInPath(String filePath, String[] classNames, NshContext context) {
//        System.out.printf("findClassesInPath : path=%s should contain? %s\n", filePath, Arrays.asList(classNames).toString());
//        ArrayList<String> found = new ArrayList<String>();
//        String[] expanded = context.expandPaths(filePath/*, null*/);
//        System.out.printf("path=%s expanded to %s\n", filePath, Arrays.asList(expanded));
//        for (String fp : expanded) {
//            System.out.printf("\tfindClassesInPath : path=%s should contain? %s\n", fp, Arrays.asList(classNames));
//            File f = new File(fp);
//            if (f.exists()) {
//                String[] fileCls = new String[classNames.length];
//                for (int i = 0; i < fileCls.length; i++) {
//                    fileCls[i] = classNames[i].replace('.', '/') + ".class";
//
//                }
//                List<String> clsNames = Arrays.asList(fileCls);
//                if (f.isDirectory()) {
//                    for (String ff : fileCls) {
//                        if (new File(f, ff).exists()) {
//                            found.add(ff);
//                        }
//                    }
//                } else {
//                    ZipFile zipFile = null;
//                    boolean fileFound = false;
//                    try {
//                        System.out.printf("lookup into %s for %s\n", fp, clsNames);
//                        // open a zip file for reading
//                        zipFile = new ZipFile(fp);
//                        // get an enumeration of the ZIP file entries
//                        Enumeration<? extends ZipEntry> e = zipFile.entries();
//                        while (e.hasMoreElements()) {
//                            ZipEntry entry = e.nextElement();
//                            String entryName = entry.getName();
//                            for (String ff : fileCls) {
//                                if (entryName.equals(ff)) {
//                                    found.add(ff);
//                                    break;
//                                }
//                            }
//                            if (found.size() == classNames.length) {
//                                break;
//                            }
//                        }
//
//                    } catch (IOException ioe) {
//                        //return found;
//                    } finally {
//                        try {
//                            if (zipFile != null) {
//                                zipFile.close();
//                            }
//                        } catch (IOException ioe) {
//                            System.err.printf("Error while closing zip file %s\n", ioe);
//                        }
//                    }
//                }
//            }
//        }
//        return found.toArray(new String[found.size()]);
//    }
    public void prepareContext(NshContext context) {
//        try {
//            cwd = new File(".").getCanonicalPath();
//        } catch (IOException ex) {
//            cwd = new File(".").getAbsolutePath();
//        }
        context.vars().set(NEnv.of().env());
        setUndefinedStartupEnv("USER", System.getProperty("user.name"), context);
        setUndefinedStartupEnv("LOGNAME", System.getProperty("user.name"), context);
        setUndefinedStartupEnv(Nsh.ENV_PATH, ".", context);
        setUndefinedStartupEnv("PWD", System.getProperty("user.dir"), context);
        setUndefinedStartupEnv(Nsh.ENV_HOME, System.getProperty("user.home"), context);
        setUndefinedStartupEnv("PS1", ">", context);
        setUndefinedStartupEnv("IFS", " \t\n", context);
    }

    private void setUndefinedStartupEnv(String name, String defaultValue, NshContext context) {
        if (context.vars().get(name) == null) {
            context.vars().set(name, defaultValue);
        }
    }

    public NshScript parseScript(InputStream stream) {
        NshNode node0 = null;
        try {
            node0 = NshParser.fromInputStream(stream).parse();
            if (node0 == null) {
                return null;
            }
        } catch (Exception ex) {
            Logger.getLogger(Nsh.class.getName()).log(Level.SEVERE, null, ex);
        }
        if (node0 instanceof NshCommandNode) {
            return new NshScript((NshCommandNode) node0);
        }
        throw new IllegalArgumentException("expected node " + node0);
    }

    public NshScript parseScript(String scriptString) {
        NshNode node0 = null;
        try {
            node0 = NshParser.fromString(scriptString).parse();
            if (node0 == null) {
                return null;
            }
        } catch (Exception ex) {
            Logger.getLogger(Nsh.class.getName()).log(Level.SEVERE, null, ex);
        }
        if (node0 instanceof NshCommandNode) {
            return new NshScript((NshCommandNode) node0);
        }
        throw new IllegalArgumentException("expected node " + scriptString);
    }
//    public String escapeStringForDoubleQuotes(String s) {
//        StringBuilder sb=new StringBuilder();
//        for (char c: s.toCharArray()) {
//            switch (c){
//                case '\\':
//                case '(':
//                case ')':
//                case '&':
//                case '|':
//                    {
//                    sb.append('\\');
//                    sb.append(c);
//                    break;
//                }
//                default:{
//                    sb.append(c);
//                }
//            }
//        }
//        return sb.toString();
//    }

    public String escapeString(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\':
                case '&':
                case '!':
                case '$':
                case '`':
                case '?':
                case '*':
                case '[':
                case ']': {
                    sb.append('\\');
                    sb.append(c);
                    break;
                }
                default: {
                    sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    public String escapePath(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '?':
                case '*':
                case '[':
                case ']': {
                    sb.append('\\');
                    sb.append(c);
                    break;
                }
                default: {
                    sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    public void traceExecution(Supplier<String> msg, NshContext context) {
        if (getOptions().isXtrace()) {
            String txt = msg.get();
            context.err().println("+ " + txt);
        }
    }

    /**
     * Returns a copy of the engine configuration used to instantiate this shell.
     *
     * @return shell engine configuration copy
     * @see NshConfig
     */
    public NshConfig getConfig() {
        return configuration.copy();
    }

    /**
     * Returns the runtime invocation options and flags for this shell session.
     *
     * @return shell options and flags
     * @see NshOptions
     */
    public NshOptions getOptions() {
        return options;
    }

    public NshHistory getHistory() {
        return history;
    }

    public String getVersion() {
        NId nutsId = NId.getForClass(getClass()).orNull();
        if (nutsId == null) {
            return "dev";
        }
        return nutsId.version().value();
    }

    public MemResult executeCommand(String[] command) {
        return executeCommand(command, (String) null);
    }

    public MemResult executeCommand(String[] command, String in) {
        StringBuilder out = new StringBuilder();
        StringBuilder err = new StringBuilder();
        ByteArrayPrintStream oout = new ByteArrayPrintStream();
        ByteArrayPrintStream oerr = new ByteArrayPrintStream();
        NshContext newContext = createNewContext(getRootContext(), command[0], Arrays.copyOfRange(command, 1, command.length));
        newContext.setIn(new ByteArrayInputStream(in == null ? new byte[0] : in.getBytes()));
        newContext.setOut(oout);
        newContext.setErr(oerr);
        int r = executeCommand(command, newContext);
        out.append(oout);
        err.append(oerr);
        return new MemResult(out.toString(), err.toString(), r);
    }

    public NshContext createContext(NshContext ctx, NshNode root, NshNode parent, NshVariables env, String serviceName, String[] args) {
        return new DefaultNshContext(this, root, parent, ctx, env, serviceName, args);
    }

    public void installToNuts() {
        NSession session = NSession.of();
        NLog log = NLog.of(Nsh.class);
        if (session.isTrace() || session.isYes()) {
            log.log(NMsg.ofC("[nsh] activating options trace=%s yes=%s", session.isTrace(), session.isYes())
                    .withLevel(Level.CONFIG).withIntent(NMsgIntent.NOTICE)
            );
        }
        String nshIdStr = NApplication.of().id().get().shortName();
        NshBuiltin[] commands = getRootContext().builtins().getAll();
        Set<String> reinstalled = new TreeSet<>();
        Set<String> firstInstalled = new TreeSet<>();
        for (NshBuiltin command : commands) {
            if (!CONTEXTUAL_BUILTINS.contains(command.getName())) {
                // avoid recursive definition!
                // disable trace, summary will be traced later!
                if (session.workspace()
                        .addCommand(new NCommandConfig()
                                .factoryId("nsh")
                                .name(command.getName())
                                .command(nshIdStr, "-c", command.getName())
                                .owner(NApplication.of().id().orNull())
                                .helpCommand(nshIdStr, "-c", "help", "--ntf", command.getName())
                        )) {
                    reinstalled.add(command.getName());
                } else {
                    firstInstalled.add(command.getName());
                }
            }
        }

        if (!firstInstalled.isEmpty()) {
            log.log(NMsg.ofC("[nsh] registered %s nsh commands : %s", firstInstalled.size(),
                    String.join(", ", firstInstalled))
                    .withLevel(Level.CONFIG).withIntent(NMsgIntent.NOTICE)
            );
        }
        if (!reinstalled.isEmpty()) {
            log.log(NMsg.ofC("[nsh] re-registered %s nsh commands : %s", reinstalled.size(),
                    String.join(", ", reinstalled))
                    .withLevel(Level.CONFIG).withIntent(NMsgIntent.NOTICE)
            );
        }
        if (session.isPlainTrace()) {
            if (!firstInstalled.isEmpty()) {
                NOut.println(NMsg.ofC("registered %s nsh commands : %s",
                        NText.ofStyled("" + firstInstalled.size(), NTextStyle.primary3()),
                        NText.ofStyled(String.join(", ", firstInstalled), NTextStyle.primary3())
                ));
            }
            if (!reinstalled.isEmpty()) {
                NOut.println(NMsg.ofC("re-registered %s nsh commands : %s",
                        NText.ofStyled("" + reinstalled.size(), NTextStyle.primary3()),
                        NText.ofStyled(String.join(", ", reinstalled), NTextStyle.primary3())
                ));
            }
        }
        if (NWorkspace.of().bootOptions().initScripts()
                .onEmpty(true)
                .orElse(false)) {
            boolean initLaunchers = NWorkspace.of().bootOptions().initLaunchers()
                    .onEmpty(true)
                    .orElse(false);
            NWorkspace.of().addLauncher(
                    new NLauncherOptions()
                            .id(NApplication.of().id().orNull())
                            .createScript(true)
                            .createDesktopLauncher(initLaunchers ? NSupportMode.PREFERRED : NSupportMode.NEVER)
                            .createMenuLauncher(initLaunchers ? NSupportMode.SUPPORTED : NSupportMode.NEVER)
                            .openTerminal(true)
            );
        }
        session.workspace().saveConfig(false);
    }

    private static class NshBuiltinPredicate implements Predicate<NshBuiltin> {
        private final NshConfig configuration;

        boolean includeCoreBuiltins;
        boolean includeDefaultBuiltins;

        public NshBuiltinPredicate(NshConfig configuration) {
            this.configuration = configuration;
            includeCoreBuiltins = configuration.getIncludeCoreBuiltins() == null || configuration.getIncludeCoreBuiltins();
            includeDefaultBuiltins = configuration.getIncludeDefaultBuiltins() != null && configuration.getIncludeDefaultBuiltins();
        }

        @Override
        public boolean test(NshBuiltin nshBuiltin) {
            if (!includeCoreBuiltins) {
                if (nshBuiltin instanceof NshBuiltinCore) {
                    return false;
                }
            }
            if (!includeDefaultBuiltins) {
                if (nshBuiltin instanceof NshBuiltinDefault) {
                    return false;
                }
            }
            Predicate<NshBuiltin> filter = configuration.getBuiltinFilter();
            if (filter != null) {
                if (!filter.test(nshBuiltin)) {
                    return false;
                }
            }
            return true;
        }
    }
}
