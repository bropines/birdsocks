package io.github.bropines.birdsocks;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.function.BooleanSupplier;

import io.github.bropines.birdsocks.core.GlobalSettings;
import io.github.bropines.birdsocks.core.NetbirdService;
import io.github.bropines.birdsocks.core.NetbirdState;

/** Standalone instrumentation for clean, disposable CI emulators. No NetBird account required. */
public final class NetworkSmoke extends Instrumentation {
    private static final String PASS = "BIRDSOCKS_NETWORK_SMOKE_OK";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        if (args == null || !"true".equals(args.getString("disposableAvd"))
                || !(Build.HARDWARE.startsWith("ranchu") || Build.HARDWARE.startsWith("goldfish"))) {
            finish(Activity.RESULT_CANCELED, new Bundle());
            return;
        }
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            exercise();
            result.putString("stream", PASS);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void exercise() throws Exception {
        Context app = getTargetContext();
        ConnectivityManager manager = app.getSystemService(ConnectivityManager.class);
        startActivitySync(new Intent().setClassName(app, "io.github.bropines.birdsocks.ui.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        NetbirdService.Companion.start(app);
        try {
            await("daemon startup", NetbirdState.INSTANCE::isRunning);
            relay();
            shell("svc data enable");
            // API 24's virtual modem supports data loss but no simulated Wi-Fi.
            if (Build.VERSION.SDK_INT >= 29) {
                shell("svc wifi enable");
                await("Wi-Fi", () -> active(manager, NetworkCapabilities.TRANSPORT_WIFI));
                relay();
                shell("svc wifi disable");
            }
            await("cellular", () -> active(manager, NetworkCapabilities.TRANSPORT_CELLULAR));
            relay();
            shell("svc data disable");
            await("offline", () -> manager.getActiveNetwork() == null);
            relay();
            shell("svc data enable");
            await("cellular recovery", () -> active(manager, NetworkCapabilities.TRANSPORT_CELLULAR));
            relay();
            if (Build.VERSION.SDK_INT >= 29) {
                shell("svc wifi enable");
                await("Wi-Fi recovery", () -> active(manager, NetworkCapabilities.TRANSPORT_WIFI));
                relay();
            }
        } finally {
            // Emulator is deleted after this test, including on failure.
            NetbirdService.Companion.stop(app);
        }
    }

    private void shell(String command) throws IOException {
        try (ParcelFileDescriptor.AutoCloseInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                getUiAutomation().executeShellCommand(command))) {
            while (input.read() != -1) { /* wait for shell completion */ }
        }
    }

    private static boolean active(ConnectivityManager manager, int type) {
        NetworkCapabilities caps = manager.getNetworkCapabilities(manager.getActiveNetwork());
        return caps != null && caps.hasTransport(type);
    }

    private static void await(String stage, BooleanSupplier ready) {
        long end = SystemClock.elapsedRealtime() + 45000;
        while (!ready.getAsBoolean()) {
            if (SystemClock.elapsedRealtime() >= end) throw new AssertionError("Timeout waiting for " + stage);
            SystemClock.sleep(250);
        }
    }

    private void relay() throws IOException {
        if (!NetbirdState.INSTANCE.isRunning()) throw new AssertionError("daemon stopped");
        try (ServerSocket listener = new ServerSocket(); Socket client = new Socket()) {
            listener.bind(new InetSocketAddress("127.0.0.1", 0));
            listener.setSoTimeout(5000);
            client.connect(new InetSocketAddress("127.0.0.1",
                    GlobalSettings.INSTANCE.getSocksPort(getTargetContext())), 5000);
            client.setSoTimeout(10000);
            DataInputStream response = new DataInputStream(client.getInputStream());
            client.getOutputStream().write(new byte[]{5, 1, 0});
            if (response.readUnsignedShort() != 0x0500) throw new AssertionError("SOCKS greeting");
            int port = listener.getLocalPort();
            client.getOutputStream().write(new byte[]{5, 1, 0, 1, 127, 0, 0, 1, (byte)(port >> 8), (byte)port});
            byte[] reply = new byte[10];
            response.readFully(reply);
            if (reply[0] != 5 || reply[1] != 0 || reply[3] != 1) throw new AssertionError("SOCKS connect");
            try (Socket target = listener.accept()) {
                target.setSoTimeout(5000);
                client.getOutputStream().write(42);
                if (target.getInputStream().read() != 42) throw new AssertionError("forward relay");
                target.getOutputStream().write(43);
                if (response.read() != 43) throw new AssertionError("reverse relay");
            }
        }
    }
}
