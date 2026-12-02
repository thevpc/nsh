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
package net.thevpc.nsh.cmd.impl.posix;

import net.thevpc.nuts.cmdline.NArg;
import net.thevpc.nuts.cmdline.NCmdLine;
import net.thevpc.nuts.command.NExecutionException;
import net.thevpc.nuts.io.NPath;
import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nsh.cmd.NshBuiltinDefault;
import net.thevpc.nsh.eval.NshExecutionContext;
import net.thevpc.nuts.text.NMsg;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;


/**
 * Created by vpc on 1/7/17.
 */
@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class HeadCommand extends NshBuiltinDefault {
    public HeadCommand() {
        super("head", Options.class);
    }

    @Override
    protected boolean nextOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        NArg a = cmdLine.peek().get();
        if (!a.isOption()) {
            String path = cmdLine.next().get().image();
            String file = NPath.of(path).toAbsolute(context.getDirectory()).toString();
            options.files.add(file);
            return true;
        }
        String key = a.getKey().asString().orElse("");
        if ((key.equals("-n") || key.equals("--lines"))) {
            cmdLine.skip();
            if (cmdLine.hasNext()) {
                options.max = Math.abs(cmdLine.next().get().asInt().orElse(10));
            }
            return true;
        }
        if (a.getKey().asInt().isPresent()) {
            options.max = Math.abs(a.getKey().asInt().get());
            cmdLine.skip();
            return true;
        }
        return false;
    }

    @Override
    protected void main(NCmdLine cmdLine, NshExecutionContext context) {
        Options options = context.getOptions();
        if (options.files.isEmpty()) {
            head(context.in(), options.max, context);
            return;
        }
        for (String file : options.files) {
            head(NPath.of(file).inputStream(), options.max, context);
        }
    }

    private void head(java.io.InputStream in, int max, NshExecutionContext context) {
        try {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
                String line;
                int count = 0;
                while (count < max && (line = r.readLine()) != null) {
                    context.out().println(line);
                    count++;
                }
            }
        } catch (IOException ex) {
            throw new NExecutionException(NMsg.ofC("%s", ex), ex, NExecutionException.ERROR_3);
        }
    }

    private static class Options {

        int max = 10;
        List<String> files = new ArrayList<>();
    }
    @Override
    protected boolean nextNonOption(NArg arg, NCmdLine cmdLine, NshExecutionContext context) {
        return nextOption(arg, cmdLine, context);
    }
}
