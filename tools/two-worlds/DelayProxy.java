import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.LinkedBlockingQueue;

/** java DelayProxy.java listen target ms cut: passes connections on, each byte [ms] later each way; while the file [cut] exists the link is down. */
public final class DelayProxy {
    private record Chunk(long due, byte[] bytes) {}

    public static void main(String[] args) throws IOException {
        int target = Integer.parseInt(args[1]);
        long delay = Long.parseLong(args[2]);
        Path cut = Path.of(args[3]);
        try (ServerSocket server = new ServerSocket(Integer.parseInt(args[0]), 50, InetAddress.getLoopbackAddress())) {
            while (true) {
                Socket from = server.accept();
                Thread.ofVirtual().start(() -> {
                    try {
                        Thread.sleep(delay * 2);
                        if (Files.exists(cut)) {
                            from.close();
                            return;
                        }
                        Socket to = new Socket(InetAddress.getLoopbackAddress(), target);
                        from.setTcpNoDelay(true);
                        to.setTcpNoDelay(true);
                        pass(from, to, delay, cut);
                        pass(to, from, delay, cut);
                    } catch (IOException | InterruptedException e) {
                        close(from);
                    }
                });
            }
        }
    }

    private static void pass(Socket in, Socket out, long delay, Path cut) {
        LinkedBlockingQueue<Chunk> queue = new LinkedBlockingQueue<>();
        Thread.ofVirtual().start(() -> {
            byte[] buffer = new byte[16384];
            try {
                for (int n = in.getInputStream().read(buffer); n >= 0; n = in.getInputStream().read(buffer)) {
                    queue.add(new Chunk(System.nanoTime() + delay * 1_000_000, java.util.Arrays.copyOf(buffer, n)));
                }
            } catch (IOException e) {
                // closed: the end follows what's queued
            }
            queue.add(new Chunk(System.nanoTime() + delay * 1_000_000, new byte[0]));
        });
        Thread.ofVirtual().start(() -> {
            try {
                while (true) {
                    Chunk chunk = queue.take();
                    long wait = (chunk.due - System.nanoTime()) / 1_000_000;
                    if (wait > 0) Thread.sleep(wait);
                    if (chunk.bytes.length == 0 || Files.exists(cut)) break;
                    out.getOutputStream().write(chunk.bytes);
                }
            } catch (IOException | InterruptedException e) {
                // the other end is gone
            }
            close(in);
            close(out);
        });
    }

    private static void close(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            // closed already
        }
    }
}
