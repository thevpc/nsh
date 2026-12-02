package net.thevpc.nsh.eval;

import java.util.Map;

/**
 * Tracks shell control-flow nesting for the current shell context.
 *
 * @author thevpc
 */
public final class NshControlFlow {

    private static final String LOOP_DEPTH_KEY = NshControlFlow.class.getName() + ".loopDepth";

    private NshControlFlow() {
    }

    public static void enterLoop(NshContext context) {
        setLoopDepth(context, loopDepth(context) + 1);
    }

    public static void exitLoop(NshContext context) {
        setLoopDepth(context, Math.max(0, loopDepth(context) - 1));
    }

    public static int loopDepth(NshContext context) {
        Object v = context.getUserProperties().get(LOOP_DEPTH_KEY);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    private static void setLoopDepth(NshContext context, int depth) {
        Map<String, Object> props = context.getUserProperties();
        props.put(LOOP_DEPTH_KEY, depth);
    }
}
