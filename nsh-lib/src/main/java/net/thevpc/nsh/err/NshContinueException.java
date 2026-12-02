package net.thevpc.nsh.err;

import net.thevpc.nuts.text.NMsg;

/**
 * Control-flow exception used by {@code continue}.
 *
 * @author thevpc
 */
public class NshContinueException extends NshException {

    private final int levels;

    public NshContinueException(int levels) {
        super(NMsg.ofP("continue"), 0);
        this.levels = levels <= 0 ? 1 : levels;
    }

    public int getLevels() {
        return levels;
    }
}
