/**
 * ====================================================================
 * Nuts : Network Updatable Things Service
 * (universal package manager)
 * <br>
 * is a new Open Source Package Manager to help install packages
 * and libraries for runtime execution. Nuts is the ultimate companion for
 * maven (and other build managers) as it helps installing all package
 * dependencies at runtime. Nuts is not tied to java and is a good choice
 * to share shell scripts and other 'things' . Its based on an extensible
 * architecture to help supporting a large range of sub managers / repositories.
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
 * <br>
 * ====================================================================
 */
package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.io.NOut;
import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.Nsh;
import net.thevpc.nsh.cmd.NshBuiltin;
import net.thevpc.nsh.cmd.resolver.NshCommandResolution;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.err.NshStatusException;
import net.thevpc.nsh.parser.nodes.NshFunction;
import net.thevpc.nuts.platform.NEnv;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.List;

/**
 * Created by vpc on 1/7/17.
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class TypeCommand extends NshBuiltinDefault {

    public TypeCommand() {
        super("type", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options config = context.getOptions();
        NSession session = context.getSession();
        NArg a = cmdLine.peek().get();
        if (a.isOption()) {
            String key = a.key();
            if ("-a".equals(key)) {
                config.all = true;
                cmdLine.skip();
                return true;
            }
            if ("-t".equals(key)) {
                config.typeOnly = true;
                cmdLine.skip();
                return true;
            }
            if ("-p".equals(key)) {
                config.pathOnly = true;
                cmdLine.skip();
                return true;
            }
            return false;
        }
        config.commands.add(cmdLine.next().get().image());
        return true;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options config = context.getOptions();
        Nsh shell = context.getShell();
        if (config.typeOnly || config.pathOnly || config.all) {
            boolean missing = false;
            for (String cmd : config.commands) {
                NshBuiltin ic = context.builtins().find(cmd);
                NshFunction fn = context.functions().findFunction(cmd);
                String alias = context.aliases().get(cmd);
                String path = externalPath(cmd);
                if (config.typeOnly) {
                    String t = null;
                    if (fn != null && fn.isEnabled()) {
                        t = "function";
                    } else if (alias != null) {
                        t = "alias";
                    } else if (ic != null && ic.isEnabled()) {
                        t = "builtin";
                    } else if (path != null) {
                        t = "file";
                    }
                    if (t == null) {
                        missing = true;
                    } else {
                        context.out().println(t);
                    }
                } else if (config.pathOnly) {
                    if (path != null) {
                        context.out().println(path);
                    }
                } else {
                    boolean any = false;
                    if (fn != null && fn.isEnabled()) {
                        context.out().println(cmd + " is a function");
                        any = true;
                    }
                    if (alias != null) {
                        context.out().println(cmd + " is aliased to `" + alias + "`");
                        any = true;
                    }
                    if (ic != null && ic.isEnabled()) {
                        context.out().println(cmd + " is a shell builtin");
                        any = true;
                    }
                    if (path != null) {
                        context.out().println(cmd + " is " + path);
                        any = true;
                    }
                    if (!any) {
                        missing = true;
                    }
                }
            }
            if (missing) {
                throw new NshStatusException(1);
            }
            return;
        }
        List<ResultItem> result = new ArrayList<>();
        for (String cmd : config.commands) {
            NshBuiltin ic = context.builtins().find(cmd);
            NshFunction fn = context.functions().findFunction(cmd);
            if (fn != null && fn.isEnabled()) {
                result.add(new ResultItem(
                        cmd,
                        "function",
                        cmd + " is a function"
                ));
            } else if (ic != null && ic.isEnabled()) {
                result.add(new ResultItem(
                        cmd,
                        "builtin",
                        cmd + " is a shell builtin"
                ));
            } else {
                String alias = context.aliases().get(cmd);
                if (alias != null) {
                    result.add(new ResultItem(
                            cmd,
                            "alias",
                            cmd + " is aliased to `" + alias + "`"
                    ));
                } else {
                    NshCommandResolution pp = shell.getCommandTypeResolver().type(cmd, context.getShellContext());
                    if (pp != null) {
                        result.add(new ResultItem(
                                cmd,
                                pp.getType(),
                                pp.getDescription()
                        ));
                    } else {
                        if (ic != null) {
                            result.add(new ResultItem(
                                    cmd,
                                    "error",
                                    cmd + " is disabled"
                            ));
                        } else {
                            result.add(new ResultItem(
                                    cmd,
                                    "error",
                                    cmd + " not found"
                            ));
                        }
                    }
                }
            }
        }
        switch (context.getSession().outputFormat().orDefault()) {
            case PLAIN: {
                for (ResultItem resultItem : result) {
                    NOut.println(resultItem.message);
                }
                break;
            }
            default: {
                NOut.println(result);
            }
        }
    }

    private static String externalPath(String cmd) {
        try {
            return NEnv.of().which(cmd).orNull();
        } catch (Exception ex) {
            return null;
        }
    }

    private static class Options {

        boolean all;
        boolean typeOnly;
        boolean pathOnly;
        List<String> commands = new ArrayList<>();
    }

    private static class ResultItem {

        String command;
        String type;
        String message;

        public ResultItem(String command, String type, String message) {
            this.command = command;
            this.type = type;
            this.message = message;
        }

        public ResultItem() {
        }

    }


    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }
}
