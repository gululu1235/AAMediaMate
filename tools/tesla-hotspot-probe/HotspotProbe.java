package com.gululu.aamediamate.probe;

import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.os.Process;

import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.concurrent.*;

/** Standalone shell experiment. Never included in the application APK. */
public final class HotspotProbe {
    private static final String ADDRESS = "100.127.77.1";
    private static final String CLIENT = "100.127.77.2";
    private static final int PORT = 8766;
    private static final File RECOVERY = new File(
            "/data/local/tmp/mediabridge-hotspot-probe/recovery.txt");
    private final Object manager;
    private final Object wifi;
    private final Class<?> requestClass;
    private final Class<?> builderClass;
    private final Class<?> callbackClass;
    private final Method stopMethod;
    private final Method stateMethod;
    private volatile ServerSocket server;
    private boolean changed;

    private HotspotProbe(Context context) throws Exception {
        manager = context.getSystemService("tethering");
        wifi = context.getSystemService(Context.WIFI_SERVICE);
        if (manager == null || wifi == null) throw new IOException("System services unavailable");
        requestClass = Class.forName("android.net.TetheringManager$TetheringRequest");
        builderClass = Class.forName("android.net.TetheringManager$TetheringRequest$Builder");
        callbackClass = Class.forName("android.net.TetheringManager$StartTetheringCallback");
        if (!callbackClass.isInterface()) throw new IOException("Unsupported callback API");
        stopMethod = manager.getClass().getMethod("stopTethering", int.class);
        stateMethod = wifi.getClass().getMethod("getWifiApState");
        // Resolve every privileged method before changing the hotspot.
        request(true);
        manager.getClass().getMethod("startTethering", requestClass, Executor.class, callbackClass);
    }

    public static void main(String[] args) {
        if (Process.myUid() != 2000) {
            System.err.println("Run through adb shell (UID 2000); root is not required.");
            System.exit(1);
        }
        if (Build.VERSION.SDK_INT < 30) {
            System.err.println("This experiment requires Android 11 or newer.");
            System.exit(1);
        }
        if (args.length == 0 || !Arrays.asList("check", "run", "restore").contains(args[0])) {
            System.err.println("Usage: check | run <60..900 seconds> | restore");
            System.exit(1);
        }
        try {
            final int seconds = args[0].equals("run") && args.length == 2
                    ? Integer.parseInt(args[1]) : 300;
            if (seconds < 60 || seconds > 900) throw new IllegalArgumentException("Invalid duration");
            Looper.prepareMainLooper();
            Class<?> threadClass = Class.forName("android.app.ActivityThread");
            Object thread = threadClass.getMethod("systemMain").invoke(null);
            Context system = (Context) threadClass.getMethod("getSystemContext").invoke(thread);
            // Binder attribution must match UID 2000, not the Android system package.
            Context shell = system.createPackageContext("com.android.shell", 0);
            HotspotProbe probe = new HotspotProbe(shell);
            new Thread(() -> {
                int result = 0;
                try (FileChannel channel = FileChannel.open(new File(RECOVERY.getParentFile(), "probe.lock").toPath(),
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                     FileLock lock = channel.tryLock()) {
                    if (lock == null) throw new IOException("Another probe is running; wait for it to finish");
                    if (args[0].equals("restore")) probe.restoreSaved();
                    else if (args[0].equals("check")) probe.check();
                    else probe.run(seconds);
                } catch (Throwable error) {
                    result = 1;
                    Throwable cause = error instanceof InvocationTargetException
                            ? ((InvocationTargetException) error).getTargetException() : error;
                    System.err.println("PROBE_FAILED: " + cause);
                }
                System.exit(result);
            }, "hotspot-probe").start();
            Looper.loop();
        } catch (Throwable error) {
            System.err.println("PREFLIGHT_FAILED: " + error);
            System.exit(1);
        }
    }

    private Object request(boolean custom) throws Exception {
        Object builder = builderClass.getConstructor(int.class).newInstance(0); // TETHERING_WIFI
        if (custom) {
            Class<?> link = Class.forName("android.net.LinkAddress");
            Constructor<?> address = link.getConstructor(String.class);
            builderClass.getMethod("setStaticIpv4Addresses", link, link).invoke(builder,
                    address.newInstance(ADDRESS + "/24"), address.newInstance(CLIENT + "/24"));
        }
        return builderClass.getMethod("build").invoke(builder);
    }

    private int state() throws Exception { return (Integer) stateMethod.invoke(wifi); }

    private void check() throws Exception {
        int apState = state();
        System.out.println("SDK=" + Build.VERSION.SDK_INT + " hotspotState=" + apState
                + " (11=disabled, 13=enabled)");
        if (RECOVERY.exists()) throw new IOException("Recovery pending. Run -Action Restore first.");
        if (apState != 11 && apState != 13) throw new IOException("Hotspot is busy or failed");
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            for (InetAddress address : Collections.list(network.getInetAddresses())) {
                if (address instanceof Inet4Address
                        && address.getHostAddress().startsWith("100.127.77.")) {
                    throw new IOException("Candidate subnet already assigned to " + network.getName()
                            + ". Stop the MediaBridge virtual-address mode first.");
                }
            }
        }
        System.out.println("PREFLIGHT_OK: API exists; this does NOT prove system permission or Tesla access.");
    }

    private void start(boolean custom) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        int[] error = {-1};
        Object callback = java.lang.reflect.Proxy.newProxyInstance(callbackClass.getClassLoader(),
                new Class<?>[]{callbackClass}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "onTetheringStarted": error[0] = 0; done.countDown(); return null;
                        case "onTetheringFailed": error[0] = (Integer) args[0]; done.countDown(); return null;
                        case "toString": return "MediaBridgeHotspotProbeCallback";
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == args[0];
                        default: return null;
                    }
                });
        manager.getClass().getMethod("startTethering", requestClass, Executor.class, callbackClass)
                .invoke(manager, request(custom), (Executor) Runnable::run, callback);
        if (!done.await(30, TimeUnit.SECONDS)) throw new IOException("Start callback timed out");
        if (error[0] != 0) throw new IOException("Tethering start error=" + error[0]);
        awaitState(13);
    }

    private void stop() throws Exception {
        stopMethod.invoke(manager, 0);
        awaitState(11);
    }

    private void awaitState(int expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            if (state() == expected) return;
            Thread.sleep(250);
        }
        throw new IOException("Hotspot did not reach state " + expected + "; actual=" + state());
    }

    private NetworkInterface awaitAddress() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            NetworkInterface network = NetworkInterface.getByInetAddress(InetAddress.getByName(ADDRESS));
            if (network != null && network.isUp() && !network.isPointToPoint()
                    && !network.isLoopback()) return network;
            Thread.sleep(250);
        }
        throw new IOException("Static address not present on a physical interface. API success is insufficient.");
    }

    private void run(int seconds) throws Exception {
        check();
        boolean wasEnabled = state() == 13;
        // A recovery journal is durable before the first hotspot mutation; no SSID/password is stored.
        if (!RECOVERY.createNewFile()) throw new IOException("Another probe or recovery is pending");
        try (FileOutputStream file = new FileOutputStream(RECOVERY)) {
            file.write((wasEnabled ? "enabled\n" : "disabled\n").getBytes(StandardCharsets.US_ASCII));
            file.getFD().sync();
        }
        changed = true;
        Thread cleanup = new Thread(() -> {
            try { restoreSaved(); }
            catch (Exception error) { System.err.println("RESTORE_FAILED: " + error + "; run -Action Restore"); }
        }, "hotspot-probe-cleanup");
        Runtime.getRuntime().addShutdownHook(cleanup);
        try {
            System.out.println("RESTARTING_HOTSPOT: existing clients will disconnect.");
            stop();
            start(true);
            NetworkInterface network = awaitAddress();
            server = new ServerSocket();
            server.bind(new InetSocketAddress(ADDRESS, PORT));
            server.setSoTimeout(1000);
            System.out.println("READY: http://" + ADDRESS + ":" + PORT + "/ interface=" + network.getName()
                    + " client=" + CLIENT + " remainingSeconds=" + seconds);
            System.out.println("Only ONE DHCP client. Test another phone first, disconnect it, then test Tesla.");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            int count = 0;
            while (System.nanoTime() < deadline) {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(2000);
                    String peer = client.getInetAddress().getHostAddress();
                    System.out.println("TCP_ACCEPTED: peer=" + peer);
                    if (!CLIENT.equals(peer) && !ADDRESS.equals(peer)) continue;
                    if (ProbeHttp.respond(client.getInputStream(), client.getOutputStream(), ++count)) {
                        System.out.println("HTTP_SERVED: peer=" + peer + " count=" + count);
                    }
                } catch (SocketTimeoutException ignored) {
                    // Bound idle waits and slow clients so the recovery deadline is still reached.
                } catch (IOException error) {
                    System.out.println("CLIENT_IO: " + error.getClass().getSimpleName());
                }
            }
        } finally {
            try { restoreSaved(); }
            finally { Runtime.getRuntime().removeShutdownHook(cleanup); }
        }
    }

    private synchronized void restoreSaved() throws Exception {
        if (server != null) { server.close(); server = null; }
        if (!RECOVERY.exists()) {
            if (changed) throw new IOException("Recovery journal disappeared; restore hotspot manually");
            System.out.println("NOTHING_TO_RESTORE");
            return;
        }
        String previous = new String(Files.readAllBytes(RECOVERY.toPath()), StandardCharsets.US_ASCII).trim();
        if (!previous.equals("enabled") && !previous.equals("disabled")) {
            throw new IOException("Invalid recovery journal; restore hotspot manually");
        }
        stop();
        if (previous.equals("enabled")) start(false);
        if (!RECOVERY.delete()) throw new IOException("Could not remove recovery journal");
        changed = false;
        System.out.println("RESTORED: hotspot=" + previous + "; default address allocation restored.");
    }
}
