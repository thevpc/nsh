package net.thevpc.nsh.cmd.impl.bash;

import net.thevpc.nuts.spi.NComponentScope;
import net.thevpc.nuts.spi.NScopeType;
import net.thevpc.nuts.reflect.NScore;
import net.thevpc.nuts.reflect.NScorable;

@NComponentScope(NScopeType.WORKSPACE)
@NScore(fixed = NScorable.DEFAULT_SCORE)
public class ReadonlyCommand extends DeclareCommand {
    public ReadonlyCommand() {
        super("readonly", true);
    }
}
