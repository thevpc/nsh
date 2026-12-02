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
package net.thevpc.nsh.eval;

import net.thevpc.nuts.core.NSession;
import net.thevpc.nuts.io.NTerminal;
import net.thevpc.nsh.parser.nodes.NshCommandNode;

import java.util.logging.Level;

/**
 * @author thevpc
 */
public class DefaultNshEvaluator extends NshEvaluatorBase {

    @Override
    public String evalCommandAndReturnString(NshCommandNode command, NshContext context) {
        DefaultNshContext newCtx = (DefaultNshContext) context.nsh().createNewContext(context);
        NSession session = newCtx.getSession().copy();
        newCtx.setSession(session);
        session.logTermLevel(Level.OFF);

        NTerminal out = NTerminal.ofMem();
        session.terminal(out);
        context.nsh().evalNode(command, newCtx);
        String str = evalFieldSubstitutionAfterCommandSubstitution(out.out().toString(), context);
        String s = context.nsh().escapeString(str);
        context.err().print(session.err().toString());
        return s;
    }
}
