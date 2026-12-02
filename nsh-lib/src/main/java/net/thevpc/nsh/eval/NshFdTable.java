package net.thevpc.nsh.eval;

import java.util.HashMap;
import java.util.Map;

/**
 * File descriptor overrides for a shell context. Descriptors 0, 1 and 2 fall
 * back to {@code in()}, {@code out()} and {@code err()} when no override is
 * present.
 *
 * @author thevpc
 */
public class NshFdTable {

    private final Map<Integer, Object> fds = new HashMap<>();

    public Object get(int fd) {
        return fds.get(fd);
    }

    public boolean contains(int fd) {
        return fds.containsKey(fd);
    }

    public void set(int fd, Object value) {
        fds.put(fd, value);
    }

    public void remove(int fd) {
        fds.remove(fd);
    }

    public NshFdTable copy() {
        NshFdTable c = new NshFdTable();
        c.fds.putAll(fds);
        return c;
    }
}
