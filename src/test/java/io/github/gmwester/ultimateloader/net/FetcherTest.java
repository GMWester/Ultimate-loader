package io.github.gmwester.ultimateloader.net;

import static org.junit.jupiter.api.Assertions.*;

import io.github.gmwester.ultimateloader.util.Files2;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FetcherTest {
    @TempDir Path dir;
    private ServerSocket server;
    private Thread serving;
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private volatile String body = "hello";
    private volatile int status = 200;

    @BeforeEach
    void serve() throws IOException {
        server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        serving = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
                    StringBuilder request = new StringBuilder();
                    for (String line; (line = in.readLine()) != null && !line.isEmpty(); ) request.append(line).append('\n');
                    requests.add(request.toString());
                    byte[] content = body.getBytes(StandardCharsets.UTF_8);
                    OutputStream out = socket.getOutputStream();
                    out.write(("HTTP/1.1 " + status + " X\r\nContent-Length: " + content.length + "\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.ISO_8859_1));
                    out.write(content);
                } catch (IOException e) {
                    // closed
                }
            }
        });
        serving.setDaemon(true);
        serving.start();
    }

    /** A closed server can still answer once if its thread was already waiting for a visitor, so wait for the thread too. */
    @AfterEach
    void stop() throws IOException, InterruptedException {
        server.close();
        serving.join();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getLocalPort() + path;
    }

    @Test
    void downloadsOnceThenUsesTheCopy() throws Exception {
        Fetcher fetcher = new Fetcher(dir);
        Path file = fetcher.get(url("/a.txt"), null, "x/a.txt", "a test file");
        assertEquals("hello", new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        stop();
        assertEquals(file, fetcher.get(url("/a.txt"), null, "x/a.txt", "a test file"));
        assertEquals(1, requests.size());
    }

    @Test
    void aWrongFileIsRefusedAndNotKept() {
        Fetcher fetcher = new Fetcher(dir);
        MissingData e = assertThrows(MissingData.class, () -> fetcher.get(url("/a.txt"), Files2.hash("SHA-1", new byte[0]), "a.txt", "the names for 1.20.1"));
        assertTrue(e.getMessage().contains("the names for 1.20.1"), e.getMessage());
        assertFalse(Files.exists(dir.resolve("a.txt")));
    }

    @Test
    void aDamagedCopyIsReplaced() throws IOException {
        Files.write(dir.resolve("a.txt"), "hel".getBytes(StandardCharsets.UTF_8));
        String sha1 = Files2.hash("SHA-1", "hello".getBytes(StandardCharsets.UTF_8));
        assertEquals(5, Files.size(new Fetcher(dir).get(url("/a.txt"), sha1, "a.txt", "a test file")));
    }

    @Test
    void sayingWhatIsMissingWhenThereIsNoConnection() throws Exception {
        stop();
        MissingData e = assertThrows(MissingData.class, () -> new Fetcher(dir).get(url("/a.txt"), null, "a.txt", "the names for 1.20.1"));
        assertTrue(e.getMessage().startsWith("Could not download the names for 1.20.1 from 127.0.0.1"), e.getMessage());
    }

    @Test
    void aMissingFileOnTheServerIsNotRetried() {
        status = 404;
        assertThrows(MissingData.class, () -> new Fetcher(dir).get(url("/a.txt"), null, "a.txt", "x"));
        assertEquals(1, requests.size());
    }

    @Test
    void requestsSayNothingAboutTheUser() throws IOException {
        new Fetcher(dir).get(url("/a.txt"), null, "a.txt", "x");
        String request = requests.get(0).toLowerCase(java.util.Locale.ROOT);
        assertFalse(request.contains("ultimate"), request);
        assertFalse(request.contains("gmwester"), request);
        assertTrue(request.contains("user-agent: minecraft-mod-loader/1.0\r\n") || request.contains("user-agent: minecraft-mod-loader/1.0\n"), request);
    }
}
