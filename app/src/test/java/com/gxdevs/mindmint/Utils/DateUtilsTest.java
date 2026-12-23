package com.gxdevs.mindmint.Utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DateUtilsTest {
    private static final long HOUR = 60 * 60 * 1000L;

    @Test
    public void daysWithAClockChangeCountAsOneDay() {
        assertEquals(0, DateUtils.daysBetween(0, 0));
        assertEquals(1, DateUtils.daysBetween(0, 23 * HOUR));
        assertEquals(1, DateUtils.daysBetween(0, 25 * HOUR));
        assertEquals(2, DateUtils.daysBetween(0, 47 * HOUR));
    }
}
