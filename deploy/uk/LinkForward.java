import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lets the linked worlds reach the database this world keeps: listens on [port] and passes each connection on to the
 * embedded PostgreSQL, whose port changes with every start (line 4 of its postmaster.pid). The database trusts whoever
 * reaches it, so compose publishes this port on the private link's address alone (link.yml).
 */
public final class LinkForward {
    private static final int PORT_LINE = 3;

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(args[0]);
        Path pid = Path.of(args[1], "postmaster.pid");
        try (ServerSocket server = new ServerSocket(port)) {
            while (true) {
                Socket from = server.accept();
                Thread.ofVirtual().start(() -> pass(from, pid));
            }
        }
    }

    private static void pass(Socket from, Path pid) {
        try (from; Socket to = new Socket(InetAddress.getLoopbackAddress(), Integer.parseInt(Files.readAllLines(pid).get(PORT_LINE).trim()))) {
            from.setTcpNoDelay(true);
            to.setTcpNoDelay(true);
            Thread back = Thread.ofVirtual().start(() -> copy(to, from));
            copy(from, to);
            back.join();
        } catch (IOException | InterruptedException | RuntimeException e) {
            System.err.println("link: " + e);
        }
    }

    /** One way until it ends; both sockets close with it, which ends the other. */
    private static void copy(Socket in, Socket out) {
        try (in; out) {
            InputStream source = in.getInputStream();
            OutputStream sink = out.getOutputStream();
            source.transferTo(sink);
        } catch (IOException e) {
            // the other way ended first
        }
    }
}
