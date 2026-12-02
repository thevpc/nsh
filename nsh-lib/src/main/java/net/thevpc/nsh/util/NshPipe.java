package net.thevpc.nsh.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * A small bounded, thread-safe in-memory pipe used to connect two commands of
 * a shell pipeline.
 * <p>
 * {@link java.io.PipedInputStream}/{@link java.io.PipedOutputStream} are not
 * well suited for shell pipelines: they are tied to the thread that created
 * them and can fail with {@code Write end dead} or {@code Pipe closed} when
 * the producer and consumer run on different (possibly short lived) threads.
 * This implementation only relies on a shared buffer and on explicit
 * end-of-stream signalling.
 *
 * @author thevpc
 */
public final class NshPipe {

    private final byte[] buffer;
    private int readIndex;
    private int writeIndex;
    private int count;
    private boolean writerClosed;
    private boolean readerClosed;

    private final InputStream in = new InputStream() {
        @Override
        public int read() throws IOException {
            synchronized (NshPipe.this) {
                while (count == 0) {
                    if (writerClosed || readerClosed) {
                        return -1;
                    }
                    waitForData();
                }
                int b = buffer[readIndex] & 0xff;
                readIndex = (readIndex + 1) % buffer.length;
                count--;
                NshPipe.this.notifyAll();
                return b;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            synchronized (NshPipe.this) {
                while (count == 0) {
                    if (writerClosed || readerClosed) {
                        return -1;
                    }
                    waitForData();
                }
                int n = Math.min(len, count);
                int first = Math.min(n, buffer.length - readIndex);
                System.arraycopy(buffer, readIndex, b, off, first);
                if (n > first) {
                    System.arraycopy(buffer, 0, b, off + first, n - first);
                }
                readIndex = (readIndex + n) % buffer.length;
                count -= n;
                NshPipe.this.notifyAll();
                return n;
            }
        }

        @Override
        public int available() throws IOException {
            synchronized (NshPipe.this) {
                return count;
            }
        }

        @Override
        public void close() {
            synchronized (NshPipe.this) {
                readerClosed = true;
                NshPipe.this.notifyAll();
            }
        }
    };

    private final OutputStream out = new OutputStream() {
        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return;
            }
            int written = 0;
            while (written < len) {
                synchronized (NshPipe.this) {
                    while (count == buffer.length) {
                        if (readerClosed) {
                            throw new IOException("broken pipe");
                        }
                        NshPipe.this.waitForSpace();
                    }
                    if (writerClosed) {
                        throw new IOException("pipe closed");
                    }
                    if (readerClosed) {
                        throw new IOException("broken pipe");
                    }
                    int n = Math.min(len - written, buffer.length - count);
                    int first = Math.min(n, buffer.length - writeIndex);
                    System.arraycopy(b, off + written, buffer, writeIndex, first);
                    if (n > first) {
                        System.arraycopy(b, off + written + first, buffer, 0, n - first);
                    }
                    writeIndex = (writeIndex + n) % buffer.length;
                    count += n;
                    written += n;
                    NshPipe.this.notifyAll();
                }
            }
        }

        @Override
        public void flush() {
            // nothing to do, data is immediately visible to the reader
        }

        @Override
        public void close() {
            synchronized (NshPipe.this) {
                writerClosed = true;
                NshPipe.this.notifyAll();
            }
        }
    };

    private NshPipe(int size) {
        this.buffer = new byte[size];
    }

    public static NshPipe of(int size) {
        return new NshPipe(size <= 0 ? 64 * 1024 : size);
    }

    public static NshPipe of() {
        return of(64 * 1024);
    }

    public InputStream inputStream() {
        return in;
    }

    public OutputStream outputStream() {
        return out;
    }

    private void waitForData() throws IOException {
        try {
            wait();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    private void waitForSpace() throws IOException {
        try {
            wait();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }
}
