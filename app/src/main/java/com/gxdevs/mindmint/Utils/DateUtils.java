package com.gxdevs.mindmint.Utils;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class DateUtils {
    // A new one every time: SimpleDateFormat isn't thread-safe. Locale.US keeps the digits 0-9 in
    // every language, because these strings are stored and compared.
    private static SimpleDateFormat dateFormat() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    }

    public static String format(long timeMs, TimeZone zone) {
        SimpleDateFormat format = dateFormat();
        format.setTimeZone(zone);
        return format.format(new Date(timeMs));
    }

    /**
     * Get today's date string in yyyy-MM-dd format
     */
    public static String getTodayDateString() {
        return dateFormat().format(new Date());
    }

    /**
     * Get yesterday's date string in yyyy-MM-dd format
     */
    public static String getYesterdayDateString() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -1);
        return dateFormat().format(cal.getTime());
    }

    /**
     * Get start of day timestamp (00:00:00)
     */
    public static long getStartOfDayMs(Date date) {
        Calendar cal = Calendar.getInstance();
        cal.setTime(date);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /**
     * Get end of day timestamp (23:59:59.999)
     */
    public static long getEndOfDayMs(Date date) {
        Calendar cal = Calendar.getInstance();
        cal.setTime(date);
        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.MILLISECOND, 999);
        return cal.getTimeInMillis();
    }

    /**
     * Get start of day timestamp for today
     */
    public static long getStartOfTodayMs() {
        return getStartOfDayMs(new Date());
    }

    /**
     * Get end of day timestamp for today
     */
    public static long getEndOfTodayMs() {
        return getEndOfDayMs(new Date());
    }

    /**
     * Get start of day timestamp for a specific date string (yyyy-MM-dd)
     */
    public static long getStartOfDayMs(String dateString) {
        try {
            Date date = dateFormat().parse(dateString);
            return getStartOfDayMs(date);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Get end of day timestamp for a specific date string (yyyy-MM-dd)
     */
    public static long getEndOfDayMs(String dateString) {
        try {
            Date date = dateFormat().parse(dateString);
            return getEndOfDayMs(date);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Whole days between two starts of day. Rounds, because a day with a clock change has 23 or 25 hours. */
    public static long daysBetween(long earlierStartOfDay, long laterStartOfDay) {
        return Math.round((laterStartOfDay - earlierStartOfDay) / (24.0 * 60 * 60 * 1000));
    }

    /**
     * Check if two dates are on the same day
     */
    public static boolean isSameDay(Date date1, Date date2) {
        if (date1 == null || date2 == null) return false;
        Calendar cal1 = Calendar.getInstance();
        cal1.setTime(date1);
        Calendar cal2 = Calendar.getInstance();
        cal2.setTime(date2);
        return cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR) &&
               cal1.get(Calendar.DAY_OF_YEAR) == cal2.get(Calendar.DAY_OF_YEAR);
    }

    /**
     * Check if a date is yesterday
     */
    public static boolean isYesterday(Date date) {
        if (date == null) return false;
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -1);
        return isSameDay(date, cal.getTime());
    }

    /**
     * Get date string for N days ago
     */
    public static String getDateStringDaysAgo(int daysAgo) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo);
        return dateFormat().format(cal.getTime());
    }

    /**
     * Get start date for a week (7 days ago from today)
     */
    public static String getWeekStartDateString() {
        return getDateStringDaysAgo(6); // Today + 6 days ago = 7 days total
    }

    /**
     * Get start date for a month (30 days ago from today)
     */
    public static String getMonthStartDateString() {
        return getDateStringDaysAgo(29); // Today + 29 days ago = 30 days total
    }
}

