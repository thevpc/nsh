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
 *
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

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltin;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.err.NshStatusException;
import net.thevpc.nsh.parser.nodes.NshFunction;
import net.thevpc.nuts.platform.NEnv;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Created by vpc on 1/7/17.
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class CommandCommand extends NshBuiltinDefault {

    public CommandCommand() {
        super("command", Options.class);
    }


    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        NSession session = context.getSession();
        Options options = context.getOptions();
        NArg a = null;
        //inverse configuration order
        if ((a = cmdLine.nextFlag("-v").orNull()) != null) {
            options.mode = "v";
            return true;
        } else if ((a = cmdLine.nextFlag("-V").orNull()) != null) {
            options.mode = "V";
            return true;
        } else if (context.configureFirst(cmdLine)) {
            return true;
        } else if ((a = cmdLine.nextFlag("-p").orNull()) != null) {
            options.p = a.getBooleanValue().get();
        } else if (!cmdLine.isNextOption()) {
            if (options.commandName == null) {
                options.commandName = cmdLine.next().get().image();
            }
            options.args.add(options.commandName);
            options.args.addAll(Arrays.asList(cmdLine.toStringArray()));
            cmdLine.skipAll();
            return true;
        }
        return false;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.mode != null && options.commandName != null) {
            String cmd = options.commandName;
            NshBuiltin builtin = context.builtins().find(cmd);
            NshFunction function = context.functions().findFunction(cmd);
            String alias = context.aliases().get(cmd);
            String path = null;
            try {
                path = NEnv.of().which(cmd).orNull();
            } catch (Exception ex) {
                // ignore
            }
            String kind = null;
            String value = null;
            if (function != null && function.isEnabled()) {
                kind = "function";
            } else if (alias != null) {
                kind = "alias";
                value = alias;
            } else if (builtin != null && builtin.isEnabled()) {
                kind = "builtin";
            } else if (path != null) {
                kind = "file";
                value = path;
            }
            if (kind == null) {
                throw new NshStatusException(1);
            }
            if ("V".equals(options.mode)) {
                if ("alias".equals(kind)) {
                    context.out().println(cmd + " is aliased to `" + value + "`");
                } else if ("file".equals(kind)) {
                    context.out().println(cmd + " is " + value);
                } else {
                    context.out().println(cmd + " is a shell " + kind);
                }
            } else {
                context.out().println(value == null ? cmd : value);
            }
            return;
        }
        if (options.commandName != null) {
            context.getShell().executePreparedCommand(options.args.toArray(new String[0]),
                    false, false, true, true, context.getShellContext());
        }
    }

    private static class Options {

        boolean p;
        String mode;
        String commandName;
        List<String> args = new ArrayList<>();
    }

    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }

}
