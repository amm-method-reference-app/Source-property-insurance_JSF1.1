package demo.pi.core;

import java.util.regex.Pattern;

/**
 * Money is a long count of cents everywhere: in the database, in services and
 * in beans. Text only appears at the screen edge (parse and format).
 * Rounding is half up on non-negative values.
 */
public final class Money {
    /** 999,999,999,999.99 in cents. Larger inputs are refused. */
    public static final long MAX_CENTS = 99999999999999L;

    private static final Pattern AMOUNT = Pattern.compile(
            "-?\\$?([0-9]{1,3}(,[0-9]{3})+|[0-9]{1,12})(\\.[0-9]{1,2})?");

    private Money() {
    }

    /** Parses "1,234.56", "$12", "7.5" into cents. Throws VALIDATION. */
    public static long parse(String text) {
        if (text == null || text.trim().length() == 0) {
            throw PiException.validation("An amount is required.");
        }
        String t = text.trim();
        if (!AMOUNT.matcher(t).matches()) {
            throw PiException.validation("Enter an amount like 1234.56.");
        }
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch != ',' && ch != '$') {
                sb.append(ch);
            }
        }
        String s = sb.toString();
        boolean negative = s.startsWith("-");
        if (negative) {
            s = s.substring(1);
        }
        int dot = s.indexOf('.');
        String whole = dot < 0 ? s : s.substring(0, dot);
        String frac = dot < 0 ? "00" : s.substring(dot + 1);
        if (frac.length() == 1) {
            frac = frac + "0";
        }
        long cents = Long.parseLong(whole) * 100L + Long.parseLong(frac);
        if (cents > MAX_CENTS) {
            throw PiException.validation("The amount is too large.");
        }
        return negative ? -cents : cents;
    }

    /** Parses a strictly positive amount. */
    public static long parsePositive(String text, String label) {
        long c;
        try {
            c = parse(text);
        } catch (PiException e) {
            throw PiException.validation(label + ": " + e.getMessage());
        }
        if (c <= 0) {
            throw PiException.validation(label + " must be greater than zero.");
        }
        return c;
    }

    /** Parses a zero-or-positive amount. */
    public static long parseNonNegative(String text, String label) {
        long c;
        try {
            c = parse(text);
        } catch (PiException e) {
            throw PiException.validation(label + ": " + e.getMessage());
        }
        if (c < 0) {
            throw PiException.validation(label + " cannot be negative.");
        }
        return c;
    }

    /** 123456 becomes "1,234.56". */
    public static String format(long cents) {
        boolean negative = cents < 0;
        long abs = negative ? -cents : cents;
        String whole = Long.toString(abs / 100L);
        StringBuffer sb = new StringBuffer();
        int first = whole.length() % 3;
        if (first > 0) {
            sb.append(whole.substring(0, first));
        }
        for (int i = first; i < whole.length(); i += 3) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(whole.substring(i, i + 3));
        }
        long frac = abs % 100L;
        sb.append('.');
        if (frac < 10) {
            sb.append('0');
        }
        sb.append(frac);
        return negative ? "-" + sb.toString() : sb.toString();
    }

    /** cents * bp / 10000, rounded half up. Both arguments must be non-negative. */
    public static long mulBp(long cents, long bp) {
        if (cents < 0 || bp < 0) {
            throw new IllegalArgumentException("negative");
        }
        if (bp != 0 && cents > (Long.MAX_VALUE - 5000L) / bp) {
            throw PiException.limit("The amount is too large to calculate.");
        }
        return (cents * bp + 5000L) / 10000L;
    }

    /** a + b with an overflow check. */
    public static long add(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0) {
            throw PiException.limit("The amount is too large.");
        }
        return r;
    }

    /** Splits total cents into n parts that add back up to total (remainder goes to the first parts). */
    public static long[] split(long total, int n) {
        if (n < 1) {
            throw new IllegalArgumentException("n");
        }
        long[] parts = new long[n];
        long base = total / n;
        long rest = total - base * n;
        for (int i = 0; i < n; i++) {
            parts[i] = base + (i < rest ? 1 : 0);
        }
        return parts;
    }
}
