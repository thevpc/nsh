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
 *
 * <br>
 * <p>
 * Copyright [2020] [thevpc]
 * Licensed under the GNU LESSER GENERAL PUBLIC LICENSE Version 3 (the "License");
 * you may  not use this file except in compliance with the License. You may obtain
 * a copy of the License at https://www.gnu.org/licenses/lgpl-3.0.en.html
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and limitations under the
 * License.
 * <br>
 * ====================================================================
 */
package net.thevpc.nsh.sys;

import net.thevpc.nsh.eval.NshContext;
import net.thevpc.nsh.jobs.NshJob;

import java.io.*;

/**
 * Executes external (operating system) commands using a plain
 * {@link ProcessBuilder}.
 * <p>
 * The shell streams are wired explicitly so that an external command can take
 * part in pipelines and redirections exactly like a builtin command does.
 * The previous implementation delegated to {@code NExec.system()}; that path
 * has its own streaming race for short lived processes (the output pump may be
 * stopped before the process output has been copied), which left external
 * commands silently producing no output.
 *
 * @author thevpc
 */
public class NshToNutsExternalExecutor implements NshExternalExecutor {

    @Override
    public int execExternalCommand(String[] command, NshContext context) {
        if (command == null || command.length == 0) {
            return 0;
        }
        ProcessBuilder pb = new ProcessBuilder(command);
        java.util.Properties exported = context.vars().getExported();
        for (String name : exported.stringPropertyNames()) {
            pb.environment().put(name, exported.getProperty(name));
        }
        String dir = context.getDirectory();
        if (dir != null && !dir.isEmpty()) {
            pb.directory(new File(dir));
        }
        final Process process;
        try {
            process = pb.start();
            NshJob currentJob = context.nsh().getJobManager().currentJob();
            if (currentJob != null) {
                currentJob.attachProcess(process);
            }
        } catch (IOException ex) {
            context.err().println("nsh: " + command[0] + ": " + ex.getMessage());
            context.err().flush();
            return 127;
        }

        final OutputStream shellOut = context.out() == null ? null : context.out().asOutputStream();
        final OutputStream shellErr = context.err() == null ? null : context.err().asOutputStream();
        final InputStream shellIn = context.in();

        Thread outPump = pump(process.getInputStream(), shellOut, process, "nsh-exec-out", false);
        Thread errPump = pump(process.getErrorStream(), shellErr, process, "nsh-exec-err", false);
        Thread inPump = null;
        if (shellIn == null) {
            closeQuietly(process.getOutputStream());
        } else {
            inPump = pump(shellIn, process.getOutputStream(), process, "nsh-exec-in", true);
        }
        try {
            int code = process.waitFor();
            joinQuietly(outPump);
            joinQuietly(errPump);
            if (shellOut != null) {
                try {
                    shellOut.flush();
                } catch (IOException ex) {
                    // ignore
                }
            }
            if (shellErr != null && shellErr != shellOut) {
                try {
                    shellErr.flush();
                } catch (IOException ex) {
                    // ignore
                }
            }
            return code;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.destroy();
            return 130;
        } finally {
            closeQuietly(process.getInputStream());
            closeQuietly(process.getErrorStream());
            closeQuietly(process.getOutputStream());
            if (inPump != null) {
                inPump.interrupt();
            }
        }
    }

    private static Thread pump(final InputStream in, final OutputStream out,
                               final Process process, String name, final boolean closeOut) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[8192];
                try {
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        if (out != null) {
                            out.write(buffer, 0, n);
                        }
                    }
                } catch (IOException ex) {
                    // the reader on the other side went away (for example
                    // `head`); stop the producer the same way a SIGPIPE would
                    process.destroy();
                } finally {
                    if (out != null) {
                        try {
                            out.flush();
                        } catch (IOException ex) {
                            // ignore
                        }
                        if (closeOut) {
                            closeQuietly(out);
                        }
                    }
                }
            }
        }, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static void joinQuietly(Thread t) {
        if (t != null) {
            try {
                t.join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ex) {
                // ignore
            }
        }
    }
}
