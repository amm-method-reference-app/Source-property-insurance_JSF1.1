package demo.pi.core;

/**
 * The one checked-by-convention error type of the application. The code says
 * what kind of failure it is; the message is safe to show to a user.
 * Never put passwords, SQL text or stack traces in the message.
 */
public class PiException extends RuntimeException {
    public static final String VALIDATION = "VALIDATION";
    public static final String DENIED = "DENIED";
    public static final String SESSION = "SESSION";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String CONFLICT = "CONFLICT";
    public static final String STATE = "STATE";
    public static final String LIMIT = "LIMIT";
    public static final String DB = "DB";
    public static final String LOCKED = "LOCKED";

    private final String code;

    public PiException(String code, String message) {
        super(message);
        this.code = code;
    }

    public PiException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public static PiException validation(String message) {
        return new PiException(VALIDATION, message);
    }

    public static PiException denied(String message) {
        return new PiException(DENIED, message);
    }

    public static PiException notFound(String what) {
        return new PiException(NOT_FOUND, what + " was not found.");
    }

    public static PiException conflict(String message) {
        return new PiException(CONFLICT, message);
    }

    public static PiException state(String message) {
        return new PiException(STATE, message);
    }

    public static PiException limit(String message) {
        return new PiException(LIMIT, message);
    }

    public static PiException session(String message) {
        return new PiException(SESSION, message);
    }
}
