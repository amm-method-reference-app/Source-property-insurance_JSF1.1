package demo.pi.core;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thin wrapper on java.util.logging (part of JDK 1.4). Messages must never
 * contain passwords, tokens or full SQL parameter values.
 */
public final class Log {
    private static final Logger LOG = Logger.getLogger("demo.pi");

    private Log() {
    }

    public static void info(String message) {
        LOG.log(Level.INFO, message);
    }

    public static void warn(String message) {
        LOG.log(Level.WARNING, message);
    }

    public static void error(String message, Throwable t) {
        LOG.log(Level.SEVERE, message, t);
    }
}
