package com.gxdevs.mindmint.Utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TrustedClockStateTest {
    private static final long HOUR = 60 * 60 * 1000L;
    private static final long NOON = 1_800_000_000_000L;

    private static TrustedClockState started() {
        TrustedClockState s = new TrustedClockState();
        s.advance(1, 10 * HOUR, 0);
        return s;
    }

    @Test
    public void countsTimeWithinOneBoot() {
        TrustedClockState s = started();
        s.advance(1, 13 * HOUR, 0);
        assertEquals(3 * HOUR, s.total);
    }

    @Test
    public void rebootAddsOnlyTheTimeSinceBoot() {
        TrustedClockState s = started();
        s.advance(2, HOUR, 0);
        assertEquals(HOUR, s.total);
    }

    @Test
    public void rebootIsNoticedWithoutABootCount() {
        TrustedClockState s = started();
        s.advance(1, HOUR, 0);
        assertEquals(HOUR, s.total);
    }

    @Test
    public void networkTimeFillsInTheTimeSwitchedOff() {
        TrustedClockState s = new TrustedClockState();
        s.advance(1, 10 * HOUR, NOON);
        s.advance(2, HOUR, NOON + 9 * HOUR);
        assertEquals(9 * HOUR, s.total);
    }

    @Test
    public void networkTimeNeverTakesTimeAway() {
        TrustedClockState s = new TrustedClockState();
        s.advance(1, 10 * HOUR, NOON);
        s.advance(1, 12 * HOUR, NOON - 5 * HOUR);
        assertEquals(2 * HOUR, s.total);
    }

    @Test
    public void movingTheClockForwardIsIgnored() {
        TrustedClockState s = started();
        s.wallTime(NOON, 0, true);
        s.advance(1, 11 * HOUR, 0);
        assertEquals(NOON + HOUR, s.wallTime(NOON + 25 * HOUR, 0, false));
    }

    @Test
    public void movingTheClockBackIsIgnored() {
        TrustedClockState s = started();
        s.wallTime(NOON, 0, true);
        s.advance(1, 11 * HOUR, 0);
        assertEquals(NOON + HOUR, s.wallTime(NOON - 25 * HOUR, 0, false));
    }

    @Test
    public void aNightSwitchedOffIsBelievedButADayIsNot() {
        TrustedClockState s = started();
        s.wallTime(NOON, 0, true);
        s.advance(2, HOUR, 0);
        assertEquals(NOON + HOUR, s.wallTime(NOON + 30 * HOUR, 0, false));
        assertEquals(NOON + 9 * HOUR, s.wallTime(NOON + 9 * HOUR, 0, false));
    }
}
