package com.zcj.control;

import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The timeout of a call must cover the whole answer, not only the headers. */
class ServiceClientTest {

    /**
     * A server that sends the status line and headers at once, announces a body of
     * 100 bytes, sends only part of it and then stalls without closing the connection.
     */
    private static ServerSocket stallingServer(CountDownLatch release) throws Exception {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                socket.getInputStream().read(new byte[4096]);   // the request
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                        + "Content-Length: 100\r\n\r\n{\"status\":").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                release.await(30, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // closed by the test
            }
        });
        thread.setDaemon(true);
        thread.start();
        return server;
    }

    @Test
    void stalledBodyIsCutAtTheDeadline() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try (ServerSocket server = stallingServer(release)) {
            String url = "http://localhost:" + server.getLocalPort() + "/ingest/1342";
            long start = System.nanoTime();

            assertThrows(HttpTimeoutException.class,
                    () -> new ServiceClient().post(url, Duration.ofMillis(500)));

            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            assertTrue(elapsedMs < 5_000, "the call returned after " + elapsedMs + " ms");
        } finally {
            release.countDown();
        }
    }

    @Test
    void completeAnswerWithinTheDeadlineIsReturned() throws Exception {
        try (FakeServices services = new FakeServices()) {
            ServiceClient.Reply reply = new ServiceClient().get(services.url() + "/status", Duration.ofSeconds(5));
            assertEquals(200, reply.status());
        }
    }
}
