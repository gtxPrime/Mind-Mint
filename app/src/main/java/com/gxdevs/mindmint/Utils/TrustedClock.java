package com.gxdevs.mindmint.Utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import java.time.DateTimeException;

/**
 * A clock the user can't move by changing the phone's date, time or by rebooting.
 * Use {@link #now} to measure how long a lock has lasted and {@link #wallTime} to decide what day it is.
 */
public final class TrustedClock {

    private static final String PREFS = "trusted_clock";
    private static final long SAVE_INTERVAL_MS = 30_000L;

    private static TrustedClockState state;
    private static long lastSavedTotal;
    private static int lastSavedBoot;

    private TrustedClock() {
    }

    /** Milliseconds that have certainly passed. Only differences between two calls mean anything. */
    public static synchronized long now(Context context) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        advance(app, networkTime());
        save(app, false);
        return state.total;
    }

    /** The real time of day, as far as it can be established without trusting the user's clock. */
    public static synchronized long wallTime(Context context) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        long network = networkTime();
        advance(app, network);
        long before = state.wallTime;
        long result = state.wallTime(System.currentTimeMillis(), network, isClockSynced(app));
        save(app, before == 0);
        return result;
    }

    private static void advance(Context app, long network) {
        if (state == null) load(app);
        int boot = Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        state.advance(boot, SystemClock.elapsedRealtime(), network);
    }

    private static long networkTime() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                return SystemClock.currentNetworkTimeClock().millis();
            } catch (DateTimeException e) {
                return 0; // Not fetched since boot
            }
        }
        return 0;
    }

    private static boolean isClockSynced(Context app) {
        if (Settings.Global.getInt(app.getContentResolver(), Settings.Global.AUTO_TIME, 0) != 1) return false;
        ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
        Network network = cm != null ? cm.getActiveNetwork() : null;
        NetworkCapabilities caps = network != null ? cm.getNetworkCapabilities(network) : null;
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private static void load(Context app) {
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        TrustedClockState s = new TrustedClockState();
        s.boot = prefs.getInt("boot", TrustedClockState.NO_BOOT);
        s.elapsed = prefs.getLong("elapsed", 0);
        s.total = prefs.getLong("total", 0);
        s.networkTime = prefs.getLong("network_time", 0);
        s.networkTotal = prefs.getLong("network_total", 0);
        s.wallTime = prefs.getLong("wall_time", 0);
        s.wallTotal = prefs.getLong("wall_total", 0);
        s.wallBoot = prefs.getInt("wall_boot", TrustedClockState.NO_BOOT);
        lastSavedTotal = s.total;
        lastSavedBoot = s.boot;
        state = s;
    }

    private static void save(Context app, boolean force) {
        if (!force && state.boot == lastSavedBoot && state.total - lastSavedTotal < SAVE_INTERVAL_MS) return;
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("boot", state.boot)
                .putLong("elapsed", state.elapsed)
                .putLong("total", state.total)
                .putLong("network_time", state.networkTime)
                .putLong("network_total", state.networkTotal)
                .putLong("wall_time", state.wallTime)
                .putLong("wall_total", state.wallTotal)
                .putInt("wall_boot", state.wallBoot)
                .apply();
        lastSavedTotal = state.total;
        lastSavedBoot = state.boot;
    }
}
