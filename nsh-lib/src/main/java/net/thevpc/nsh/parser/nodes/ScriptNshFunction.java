package net.thevpc.nsh.parser.nodes;

import net.thevpc.nsh.eval.NshContext;
import net.thevpc.nsh.eval.NshFunctionFrame;
import net.thevpc.nsh.err.NshReturnException;

import java.util.Arrays;

/**
 * Function implemented by a parsed script body.
 *
 * @author thevpc
 */
public class ScriptNshFunction implements NshFunction {

    private final String name;
    private final NshCommandNode body;
    private final String definition;
    private boolean enabled = true;

    public ScriptNshFunction(String name, NshCommandNode body, String definition) {
        this.name = name;
        this.body = body;
        this.definition = definition;
    }

    @Override
    public int exec(String[] command, NshContext context) {
        NshContext functionContext = context.nsh().createInlineContext(
                context,
                command[0],
                Arrays.copyOfRange(command, 1, command.length)
        );
        NshFunctionFrame.push(functionContext);
        try {
            if (body == null) {
                return 0;
            }
            return context.nsh().evalNode(body, functionContext);
        } catch (NshReturnException e) {
            return e.exitCode();
        } finally {
            context.nsh().runTrap("RETURN", functionContext);
            NshFunctionFrame.pop(functionContext);
        }
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getDefinition() {
        return definition;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
