package com.gululu.aamediamate.probe;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Host-side checks; no Android device or hotspot changes. */
public final class ProbeHttpTest {
    public static void main(String[] args) throws Exception {
        check("GET / HTTP/1.1\r\nHost: 100.127.77.1:8766\r\n\r\n", true, "200 OK");
        check("POST / HTTP/1.1\r\n\r\n", false, "404 Not Found");
        check("GET /api/state HTTP/1.1\r\n\r\n", false, "404 Not Found");
        check("GET / HTTP/1.1\r\n", false, "");
        check("GET / HTTP/1.1\r\nX: " + "a".repeat(5000), false, "");
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<Boolean> served = worker.submit(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(2000);
                    return ProbeHttp.respond(socket.getInputStream(), socket.getOutputStream(), 42);
                }
            });
            try (Socket client = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                client.setSoTimeout(3000);
                client.getOutputStream().write("GET / HTTP/1.1\r\nHost: test\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                String response = new String(client.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                if (!response.contains("Request 42") || !served.get(3, TimeUnit.SECONDS)) {
                    throw new AssertionError("TCP response failed");
                }
            }
        } finally { worker.shutdownNow(); }
        System.out.println("PASS: 5 HTTP boundary checks and one real TCP request. Android APIs not tested.");
    }

    private static void check(String request, boolean expected, String status) throws Exception {
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        boolean served = ProbeHttp.respond(new ByteArrayInputStream(request.getBytes(StandardCharsets.US_ASCII)),
                response, 1);
        String text = response.toString(StandardCharsets.UTF_8);
        if (served != expected || (!status.isEmpty() && !text.startsWith("HTTP/1.1 " + status))
                || (status.isEmpty() && response.size() != 0)) throw new AssertionError("Unexpected response");
        if (!status.isEmpty()) {
            int separator = text.indexOf("\r\n\r\n");
            int bytes = text.substring(separator + 4).getBytes(StandardCharsets.UTF_8).length;
            if (!text.contains("Content-Length: " + bytes + "\r\n")) throw new AssertionError("Wrong length");
        }
    }
}
