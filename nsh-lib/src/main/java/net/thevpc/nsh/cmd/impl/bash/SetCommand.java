/**
 * ====================================================================
 * Nuts : Network Updatable Things Service
 * (universal package manager)
 * <br>
 * is a new Open Source Package Manager to help install packages and libraries
 * for runtime execution. Nuts is the ultimate companion for maven (and other
 * build managers) as it helps installing all package dependencies at runtime.
 * Nuts is not tied to java and is a good choice to share shell scripts and
 * other 'things' . Its based on an extensible architecture to help supporting a
 * large range of sub managers / repositories.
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
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nsh.parser.nodes.NshFunction;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Created by vpc on 1/7/17.
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class SetCommand extends NshBuiltinDefault {

    public SetCommand() {
        super("set", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        NSession session = context.getSession();
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if ("--".equals(a.image())) {
            cmdLine.skip();
            context.getShellContext().setArgs(cmdLine.toStringArray());
            cmdLine.skipAll();
            options.positionalOnly = true;
            return true;
        }
        if (a.isOption()) {
            String key = a.key();
            if ("-o".equals(key) || "+o".equals(key)) {
                boolean enable = key.startsWith("-");
                cmdLine.skip();
                if (cmdLine.hasNext()) {
                    String name = cmdLine.next().get().image();
                    applyOption(options, name, enable);
                }
                return true;
            }
            if (key.length() == 2 && (key.startsWith("-") || key.startsWith("+"))) {
                boolean enable = key.startsWith("-");
                char c = key.charAt(1);
                cmdLine.skip();
                switch (c) {
                    case 'e':
                        options.errExit = enable;
                        return true;
                    case 'u':
                        options.nounset = enable;
                        return true;
                    case 'x':
                        options.xtrace = enable;
                        return true;
                }
            }
            return false;
        }
        if (a.isNonOption()) {
            if (a.isKeyValue()) {
                options.vars.put(a.key(), a.getStringValue().get());
                cmdLine.skip();
                return true;
            }
        }
        return false;
    }

    private void applyOption(Options options, String name, boolean enable) {
        switch (name) {
            case "pipefail":
                options.pipefail = enable;
                break;
            case "errexit":
            case "e":
                options.errExit = enable;
                break;
            case "nounset":
            case "u":
                options.nounset = enable;
                break;
            case "nullglob":
                options.nullglob = enable;
                break;
            case "failglob":
                options.failglob = enable;
                break;
            case "dotglob":
                options.dotglob = enable;
                break;
            case "extglob":
                options.extglob = enable;
                break;
            case "globstar":
                options.globstar = enable;
                break;
            case "xtrace":
            case "x":
                options.xtrace = enable;
                break;
            default:
                break;
        }
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.errExit != null) {
            context.getShell().getOptions().setErrExit(options.errExit);
        }
        if (options.nounset != null) {
            context.getShell().getOptions().setNounset(options.nounset);
        }
        if (options.pipefail != null) {
            context.getShell().getOptions().setPipefail(options.pipefail);
        }
        if (options.nullglob != null) {
            context.getShell().getOptions().setNullglob(options.nullglob);
        }
        if (options.failglob != null) {
            context.getShell().getOptions().setFailglob(options.failglob);
        }
        if (options.dotglob != null) {
            context.getShell().getOptions().setDotglob(options.dotglob);
        }
        if (options.extglob != null) {
            context.getShell().getOptions().setExtglob(options.extglob);
        }
        if (options.globstar != null) {
            context.getShell().getOptions().setGlobstar(options.globstar);
        }
        if (options.xtrace != null) {
            context.getShell().getOptions().setXtrace(options.xtrace);
        }
        if (options.vars.isEmpty() && options.errExit == null && options.nounset == null
                && options.pipefail == null && options.xtrace == null
                && options.nullglob == null && options.failglob == null && options.dotglob == null
                && options.extglob == null && options.globstar == null
                && !options.positionalOnly) {
            List<String> results = new ArrayList<>();
            for (Map.Entry<Object, Object> entry : context.vars().getAll().entrySet()) {
                results.add(entry.getKey() + "=" + entry.getValue());
            }
            for (NshFunction function : context.functions().getAll()) {
                results.add(function.getDefinition());
            }
            NOut.println(results);
        } else {
            for (Map.Entry<String, String> entry : options.vars.entrySet()) {
                context.vars().set(entry.getKey(), entry.getValue());
            }
        }
    }

    private static class Options {

        LinkedHashMap<String, String> vars = new LinkedHashMap<>();
        Boolean errExit;
        Boolean nounset;
        Boolean pipefail;
        Boolean xtrace;
        Boolean nullglob;
        Boolean failglob;
        Boolean dotglob;
        Boolean extglob;
        Boolean globstar;
        boolean positionalOnly;
    }
    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }
}
