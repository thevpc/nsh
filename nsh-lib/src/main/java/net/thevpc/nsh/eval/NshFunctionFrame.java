package net.thevpc.nsh.eval;

import net.thevpc.nsh.err.NshException;
import net.thevpc.nuts.text.NMsg;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tracks the variables saved by {@code local} for each active function call.
 * <p>
 * Function calls share the caller's {@link NshContext} variables (dynamic
 * scoping, like Bash), so a {@code local} declaration saves the previous value
 * once and restores it when the function returns.
 *
 * @author thevpc
 */
public final class NshFunctionFrame {

    private static final String STACK_KEY = NshFunctionFrame.class.getName() + ".stack";

    private final Map<String, SavedVar> saved = new LinkedHashMap<>();

    private static final class SavedVar {
        private final String value;
        private final boolean exported;

        private SavedVar(String value, boolean exported) {
            this.value = value;
            this.exported = exported;
        }
    }

    private NshFunctionFrame() {
    }

    @SuppressWarnings("unchecked")
    private static Deque<NshFunctionFrame> stack(NshContext context) {
        Map<String, Object> props = context.getUserProperties();
        Deque<NshFunctionFrame> deque = (Deque<NshFunctionFrame>) props.get(STACK_KEY);
        if (deque == null) {
            deque = new ArrayDeque<>();
            props.put(STACK_KEY, deque);
        }
        return deque;
    }

    public static boolean isInFunction(NshContext context) {
        return !stack(context).isEmpty();
    }

    public static void push(NshContext context) {
        stack(context).push(new NshFunctionFrame());
    }

    public static void pop(NshContext context) {
        Deque<NshFunctionFrame> deque = stack(context);
        if (deque.isEmpty()) {
            return;
        }
        NshFunctionFrame frame = deque.pop();
        frame.restore(context);
    }

    public static void setLocal(NshContext context, String name, String value) {
        Deque<NshFunctionFrame> deque = stack(context);
        if (deque.isEmpty()) {
            throw new NshException(NMsg.ofC("local: can only be used in a function"), 1);
        }
        NshFunctionFrame frame = deque.peek();
        if (!frame.saved.containsKey(name)) {
            frame.saved.put(name, new SavedVar(
                    context.vars().get(name, null),
                    context.vars().isExported(name)
            ));
        }
        context.vars().set(name, value == null ? "" : value);
    }

    private void restore(NshContext context) {
        for (Map.Entry<String, SavedVar> entry : saved.entrySet()) {
            String name = entry.getKey();
            SavedVar old = entry.getValue();
            if (old.value == null) {
                context.vars().set(name, null);
            } else {
                context.vars().set(name, old.value);
                if (old.exported) {
                    context.vars().export(name);
                } else if (context.vars().isExported(name)) {
                    context.vars().unexport(name);
                }
            }
        }
    }
}
