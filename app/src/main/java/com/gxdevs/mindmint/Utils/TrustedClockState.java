package com.gxdevs.mindmint.Utils;

/**
 * The arithmetic behind {@link TrustedClock}, free of Android types so it can be unit-tested.
 * <p>
 * Keeps a count of milliseconds that have certainly passed. Changing the phone's clock never
 * affects it, and a reboot never adds time that can't be proven.
 */
final class TrustedClockState {

    static final int NO_BOOT = Integer.MIN_VALUE;
    static final long WALL_TOLERANCE_MS = 2 * 60 * 1000L;
    static final long MAX_UNPROVEN_OFF_TIME_MS = 12 * 60 * 60 * 1000L;

    int boot = NO_BOOT;
    long elapsed;
    /** Milliseconds known to have passed since this state was created. */
    long total;

    /** Network time last seen, and the value of {@link #total} at that moment. */
    long networkTime;
    long networkTotal;

    /** Wall clock time last believed, the value of {@link #total} then, and the boot it was seen in. */
    long wallTime;
    long wallTotal;
    int wallBoot = NO_BOOT;

    /**
     * @param bootCount   number of times the phone has booted, or any constant if unknown
     * @param elapsedNow  milliseconds since boot, including sleep
     * @param networkNow  time from a network time server, or 0 if unknown
     */
    void advance(int bootCount, long elapsedNow, long networkNow) {
        if (boot != NO_BOOT) {
            boolean sameBoot = bootCount == boot && elapsedNow >= elapsed;
            // After a reboot only the time since boot is certain. The rest needs network time.
            total += sameBoot ? elapsedNow - elapsed : elapsedNow;
        }
        boot = bootCount;
        elapsed = elapsedNow;

        if (networkNow > 0) {
            if (networkTime > 0) {
                total = Math.max(total, networkTotal + (networkNow - networkTime));
            }
            networkTime = networkNow;
            networkTotal = total;
        }
    }

    /**
     * Best estimate of the real time of day. Call {@link #advance} first.
     *
     * @param wallNow      the phone's clock, which the user may have changed
     * @param networkNow   time from a network time server, or 0 if unknown
     * @param wallIsSynced true when the phone sets its clock automatically and is online
     */
    long wallTime(long wallNow, long networkNow, boolean wallIsSynced) {
        if (networkNow > 0) return believe(networkNow);
        if (wallIsSynced || wallTime == 0) return believe(wallNow);

        long expected = wallTime + (total - wallTotal);
        long ahead = wallNow - expected;
        if (Math.abs(ahead) <= WALL_TOLERANCE_MS) return wallNow;
        // Switched off for a while: the clock is rightly ahead of what we could count.
        if (wallBoot != boot && ahead > 0 && ahead <= MAX_UNPROVEN_OFF_TIME_MS) return believe(wallNow);
        return expected;
    }

    private long believe(long wall) {
        wallTime = wall;
        wallTotal = total;
        wallBoot = boot;
        return wall;
    }
}
