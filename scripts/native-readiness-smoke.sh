#!/usr/bin/env bash
# Exercises the production JNI bridge on Linux. Only Android logging is stubbed.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
source_dir="$root/app/src/main/cpp"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT

if [[ -z "${JAVA_HOME:-}" ]]; then
    JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
fi

mkdir -p "$temp/android"
cat > "$temp/android/log.h" <<'HEADER'
#define ANDROID_LOG_ERROR 6
#define ANDROID_LOG_DEBUG 3
#define ANDROID_LOG_VERBOSE 2
static inline int __android_log_print(int priority, const char *tag, const char *format, ...) {
    (void)priority;
    (void)tag;
    (void)format;
    return 0;
}
HEADER

sources=("$source_dir"/byedpi/*.c)
native=("$source_dir/byedpi-jni.c")
for source in "${sources[@]}"; do
    [[ "$source" == */win_service.c ]] || native+=("$source")
done

"${CC:-cc}" -shared -fPIC -std=c99 -D_DEFAULT_SOURCE -DANDROID_APP -pthread \
    -I"$temp" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    -Wl,--wrap=daemon,--wrap=listen,--wrap=close \
    "${native[@]}" -o "$temp/libbyedpi.so"

cat > "$temp/ByeDpiProxy.java" <<'JAVA'
package io.github.romanvht.byedpi.core;

import java.net.ServerSocket;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public class ByeDpiProxy {
    private static final String HOST = "127.0.0.1";

    static { System.loadLibrary("byedpi"); }

    private native int jniStartProxy(String[] args);
    private native int jniStopProxy();
    private native boolean jniOwnsListener(String host, int port);

    public static void main(String[] args) throws Exception {
        var proxy = new ByeDpiProxy();
        try (var occupied = new ServerSocket()) {
            occupied.bind(new InetSocketAddress(HOST, 0));
            int port = occupied.getLocalPort();
            boolean collision = args[0].equals("collision");
            if (!collision) occupied.close();

            String[] options = {"ciadpi", "--ip", HOST, "--port", Integer.toString(port),
                "-d1", "-s6+s", "-s15+s", "-s20+s", "-s30+s"};
            FutureTask<Integer> worker = new FutureTask<>(() -> proxy.jniStartProxy(options));
            Thread thread = new Thread(worker, "bye-dpi");
            thread.setDaemon(true);
            thread.start();

            if (collision) {
                check(worker.get() < 0 && !proxy.jniOwnsListener(HOST, port),
                    "A listener owned by another implementation was detected as the native worker");
                System.out.println("PASS: foreign listener rejected");
                return;
            }

            long deadline = System.nanoTime() + 2_000_000_000L;
            while (!proxy.jniOwnsListener(HOST, port) && System.nanoTime() < deadline && !worker.isDone()) {
                Thread.sleep(10);
            }
            check(proxy.jniOwnsListener(HOST, port), "Imported candidate failed to bind");
            check(!proxy.jniOwnsListener("0.0.0.0", port), "Listener accepted a mismatched endpoint");

            verifyHttpForwarding(port);

            check(proxy.jniStopProxy() == 0, "Native listener shutdown failed");
            check(worker.get() == 0 && !proxy.jniOwnsListener(HOST, port), "Listener remained ready after shutdown");
            System.out.println("PASS: relative-offset command, exact JNI listener ownership, SOCKS HTTP forwarding and shutdown");
        }
    }

    private static void verifyHttpForwarding(int port) throws Exception {
        try (var target = new ServerSocket()) {
            target.bind(new InetSocketAddress(HOST, 0));
            var endpoint = new FutureTask<Void>(() -> {
                try (var peer = target.accept()) {
                    peer.setSoTimeout(2_000);
                    var input = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.US_ASCII));
                    check(input.readLine().equals("GET /candidate HTTP/1.1"), "Target received incorrect data");
                    while (!input.readLine().isEmpty()) { }
                    peer.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nContent-Length: 9\r\nConnection: close\r\n\r\nloopback!"
                            .getBytes(StandardCharsets.US_ASCII));
                }
                return null;
            });
            var endpointThread = new Thread(endpoint, "endpoint");
            endpointThread.setDaemon(true);
            endpointThread.start();

            var socks = new Proxy(Proxy.Type.SOCKS, new InetSocketAddress(HOST, port));
            try (var socket = new Socket(socks)) {
                socket.connect(new InetSocketAddress(HOST, target.getLocalPort()), 2_000);
                socket.setSoTimeout(2_000);
                socket.getOutputStream().write(
                    "GET /candidate HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                check(new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII)
                    .endsWith("loopback!"), "SOCKS route did not return HTTP response");
            }
            endpoint.get(2, TimeUnit.SECONDS);
        }
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
JAVA

"$JAVA_HOME/bin/javac" -d "$temp" "$temp/ByeDpiProxy.java"
for scenario in normal collision; do
    timeout 10 "$JAVA_HOME/bin/java" -Djava.library.path="$temp" -cp "$temp" \
        io.github.romanvht.byedpi.core.ByeDpiProxy "$scenario"
done
