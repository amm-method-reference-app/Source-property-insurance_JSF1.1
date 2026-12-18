package demo.pi.core;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Input checks. Every check trims, then validates, and throws
 * PiException.VALIDATION with a message that names the field.
 */
public final class Validate {
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern STATE = Pattern.compile("[A-Z]{2}");
    private static final Pattern POSTAL = Pattern.compile("[0-9]{5}(-[0-9]{4})?");
    private static final Pattern PHONE = Pattern.compile("[0-9 ()+.-]{7,20}");
    private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9._]{2,39}");

    private Validate() {
    }

    /** The trimmed text for key, or "" when absent. */
    public static String get(Map in, String key) {
        Object v = in == null ? null : in.get(key);
        return v == null ? "" : v.toString().trim();
    }

    public static String required(String value, String label, int maxLen) {
        String v = value == null ? "" : value.trim();
        if (v.length() == 0) {
            throw PiException.validation(label + " is required.");
        }
        if (v.length() > maxLen) {
            throw PiException.validation(label + " must be at most " + maxLen + " characters.");
        }
        return v;
    }

    /** Null when empty. */
    public static String optional(String value, String label, int maxLen) {
        String v = value == null ? "" : value.trim();
        if (v.length() == 0) {
            return null;
        }
        if (v.length() > maxLen) {
            throw PiException.validation(label + " must be at most " + maxLen + " characters.");
        }
        return v;
    }

    public static String email(String value, boolean required) {
        String v = value == null ? "" : value.trim();
        if (v.length() == 0) {
            if (required) {
                throw PiException.validation("Email is required.");
            }
            return null;
        }
        if (v.length() > 120 || !EMAIL.matcher(v).matches()) {
            throw PiException.validation("Email address is not valid.");
        }
        return v;
    }

    public static String phone(String value, boolean required) {
        String v = value == null ? "" : value.trim();
        if (v.length() == 0) {
            if (required) {
                throw PiException.validation("Phone is required.");
            }
            return null;
        }
        if (!PHONE.matcher(v).matches()) {
            throw PiException.validation("Phone number is not valid.");
        }
        return v;
    }

    public static String state(String value) {
        String v = value == null ? "" : value.trim().toUpperCase();
        if (!STATE.matcher(v).matches()) {
            throw PiException.validation("State must be two letters.");
        }
        return v;
    }

    public static String postal(String value) {
        String v = value == null ? "" : value.trim();
        if (!POSTAL.matcher(v).matches()) {
            throw PiException.validation("Postal code must be 12345 or 12345-6789.");
        }
        return v;
    }

    public static String username(String value) {
        String v = value == null ? "" : value.trim().toLowerCase();
        if (!USERNAME.matcher(v).matches()) {
            throw PiException.validation("User name must be 3-40 characters: lower-case letters, digits, dot, underscore.");
        }
        return v;
    }

    public static int intRange(String value, String label, int min, int max) {
        String v = value == null ? "" : value.trim();
        int n;
        try {
            n = Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw PiException.validation(label + " must be a whole number.");
        }
        if (n < min || n > max) {
            throw PiException.validation(label + " must be between " + min + " and " + max + ".");
        }
        return n;
    }

    public static long id(String value, String label) {
        String v = value == null ? "" : value.trim();
        long n;
        try {
            n = Long.parseLong(v);
        } catch (NumberFormatException e) {
            throw PiException.validation(label + " is not valid.");
        }
        if (n < 1) {
            throw PiException.validation(label + " is not valid.");
        }
        return n;
    }

    public static String oneOf(String value, String label, String[] allowed) {
        String v = value == null ? "" : value.trim();
        for (int i = 0; i < allowed.length; i++) {
            if (allowed[i].equals(v)) {
                return v;
            }
        }
        throw PiException.validation(label + " is not one of the allowed values.");
    }

    public static boolean isOneOf(String value, String[] allowed) {
        for (int i = 0; i < allowed.length; i++) {
            if (allowed[i].equals(value)) {
                return true;
            }
        }
        return false;
    }
}
