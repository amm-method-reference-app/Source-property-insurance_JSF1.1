package demo.pi.web;

import javax.faces.application.FacesMessage;
import javax.faces.context.FacesContext;

import demo.pi.core.Log;
import demo.pi.core.PiException;

/**
 * Turns exceptions into messages that are safe to show: business errors show
 * their message (the contract says it never holds SQL, passwords or stack
 * traces); permission errors show a fixed text; anything else is logged and
 * shown as a generic text.
 */
public final class Messages {
    /** Navigation outcome that leads to the login page. */
    public static final String LOGIN = "login";

    private Messages() {
    }

    /** The text for a user. Never a stack trace and never SQL. */
    public static String text(Throwable t) {
        if (t instanceof PiException) {
            PiException p = (PiException) t;
            String code = p.getCode();
            if (PiException.DENIED.equals(code)) {
                return "You do not have permission.";
            }
            if (PiException.SESSION.equals(code) || PiException.LOCKED.equals(code)) {
                return p.getMessage();
            }
            String m = p.getMessage();
            if (m == null || m.length() == 0) {
                return "The request could not be completed.";
            }
            return m;
        }
        return "An unexpected error occurred. It has been logged.";
    }

    /**
     * Adds an error message for the exception. Returns the navigation outcome
     * "login" for a SESSION failure, otherwise null (stay on the page).
     */
    public static String error(Throwable t) {
        if (!(t instanceof PiException)) {
            Log.error("Unexpected error in the web layer", t);
        } else if (PiException.DB.equals(((PiException) t).getCode())) {
            Log.warn("Database failure shown to a user: " + ((PiException) t).getMessage());
        }
        add(FacesMessage.SEVERITY_ERROR, text(t));
        if (t instanceof PiException && PiException.SESSION.equals(((PiException) t).getCode())) {
            return LOGIN;
        }
        return null;
    }

    public static void info(String text) {
        add(FacesMessage.SEVERITY_INFO, text);
    }

    public static void warn(String text) {
        add(FacesMessage.SEVERITY_WARN, text);
    }

    public static void errorText(String text) {
        add(FacesMessage.SEVERITY_ERROR, text);
    }

    private static void add(FacesMessage.Severity severity, String text) {
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc == null) {
            return;
        }
        fc.addMessage(null, new FacesMessage(severity, text, text));
    }
}
