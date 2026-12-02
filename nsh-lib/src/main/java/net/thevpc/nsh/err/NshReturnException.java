package net.thevpc.nsh.err;

import net.thevpc.nuts.text.NMsg;

/**
 * Control-flow exception used by {@code return}. It must only be caught by a
 * function boundary.
 *
 * @author thevpc
 */
public class NshReturnException extends NshException {

    public NshReturnException(int result) {
        super(NMsg.ofP("return"), result);
    }
}
