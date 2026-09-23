package com.gululu.aamediamate.probe;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Bounded, credential-free HTTP endpoint for the network experiment. */
final class ProbeHttp {
    static boolean respond(InputStream input, OutputStream output, int count) throws IOException {
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (header.size() < 4096) {
            if (System.nanoTime() >= deadline) return false;
            int next = input.read();
            if (next < 0) return false;
            header.write(next);
            matched = next == end[matched] ? matched + 1 : (next == '\r' ? 1 : 0);
            if (matched == 4) break;
        }
        if (matched != 4) return false;
        String request = new String(header.toByteArray(), StandardCharsets.US_ASCII);
        if (!request.startsWith("GET / HTTP/1.")) {
            send(output, "404 Not Found", "Not found");
            return false;
        }
        send(output, "200 OK", "<!doctype html><meta charset=utf-8>"
                + "<meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<meta http-equiv=refresh content=2><title>MediaBridge local probe</title>"
                + "<body style='background:#101820;color:white;font:32px sans-serif;padding:40px'>"
                + "<h1>Local connection OK</h1><p>Request " + count + "</p>"
                + "<p>Physical hotspot address. No VPN, DNS, media or Internet service.</p>"
                + "<p>This page refreshes every 2 seconds.</p></body>");
        return true;
    }

    private static void send(OutputStream output, String status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\nCache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        output.write(header.getBytes(StandardCharsets.US_ASCII));
        output.write(bytes);
        output.flush();
    }
}
