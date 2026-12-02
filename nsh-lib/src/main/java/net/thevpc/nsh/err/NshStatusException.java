package net.thevpc.nsh.err;

import net.thevpc.nuts.text.NMsg;

/**
 * Carries a non-zero command status that is not an error and should not be
 * printed as one (for example {@code wait} returning a failed job status).
 *
 * @author thevpc
 */
public class NshStatusException extends NshException {

    public NshStatusException(int result) {
        super(NMsg.ofP("status"), result);
    }
}
