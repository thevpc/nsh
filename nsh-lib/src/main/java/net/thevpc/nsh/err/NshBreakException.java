package net.thevpc.nsh.err;

import net.thevpc.nuts.text.NMsg;

/**
 * Control-flow exception used by {@code break}.
 *
 * @author thevpc
 */
public class NshBreakException extends NshException {

    private final int levels;

    public NshBreakException(int levels) {
        super(NMsg.ofP("break"), 0);
        this.levels = levels <= 0 ? 1 : levels;
    }

    public int getLevels() {
        return levels;
    }
}
