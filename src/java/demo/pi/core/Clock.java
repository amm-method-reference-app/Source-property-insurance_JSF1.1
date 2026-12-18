package demo.pi.core;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * The only place the application reads the system time, and the only place
 * dates are parsed and formatted. All values are UTC. Tests can freeze time.
 */
public final class Clock {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static Date fixed;

    private Clock() {
    }

    public static synchronized Date now() {
        if (fixed != null) {
            return new Date(fixed.getTime());
        }
        return new Date();
    }

    /** For tests only. */
    public static synchronized void setFixed(Date when) {
        fixed = when == null ? null : new Date(when.getTime());
    }

    public static synchronized void clearFixed() {
        fixed = null;
    }

    public static TimeZone utc() {
        return UTC;
    }

    /** Parses yyyy-MM-dd as midnight UTC. Throws VALIDATION. */
    public static Date parseDate(String text, String label) {
        if (text == null || text.trim().length() == 0) {
            throw PiException.validation(label + " is required.");
        }
        String t = text.trim();
        if (t.length() != 10 || t.charAt(4) != '-' || t.charAt(7) != '-') {
            throw PiException.validation(label + " must be a date in the form yyyy-mm-dd.");
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
        f.setTimeZone(UTC);
        f.setLenient(false);
        try {
            return f.parse(t);
        } catch (ParseException e) {
            throw PiException.validation(label + " is not a valid date.");
        }
    }

    public static String formatDate(Date d) {
        if (d == null) {
            return "";
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
        f.setTimeZone(UTC);
        return f.format(d);
    }

    public static String formatStamp(Date d) {
        if (d == null) {
            return "";
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        f.setTimeZone(UTC);
        return f.format(d) + " UTC";
    }

    public static Date startOfDay(Date d) {
        Calendar c = new GregorianCalendar(UTC);
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTime();
    }

    public static Date addDays(Date d, int days) {
        Calendar c = new GregorianCalendar(UTC);
        c.setTime(d);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTime();
    }

    public static Date addMonths(Date d, int months) {
        Calendar c = new GregorianCalendar(UTC);
        c.setTime(d);
        c.add(Calendar.MONTH, months);
        return c.getTime();
    }

    public static Date addMinutes(Date d, int minutes) {
        return new Date(d.getTime() + (long) minutes * 60000L);
    }

    /** Whole days from a to b (b later gives a positive number), by calendar day. */
    public static int daysBetween(Date a, Date b) {
        long ms = startOfDay(b).getTime() - startOfDay(a).getTime();
        return (int) (ms / 86400000L);
    }

    public static int yearOf(Date d) {
        Calendar c = new GregorianCalendar(UTC);
        c.setTime(d);
        return c.get(Calendar.YEAR);
    }
}
