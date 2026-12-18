package demo.pi.web;

import java.io.Serializable;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.Map;

import javax.faces.context.FacesContext;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Hex;
import demo.pi.db.Db;

/**
 * Per-session state: who is signed in (the Ctx), when the user was last seen
 * (idle check against session.idleMinutes), the permission flags used only to
 * hide menu items (services enforce every permission), the one-time form
 * tokens and a one-shot flash message shown after a redirect.
 *
 * Managed bean "sessionBean" (session scope). The filter and the servlets read
 * it as the session attribute of the same name.
 */
public class SessionBean implements Serializable {
    public static final String NAME = "sessionBean";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_TOKENS = 100;
    private static final String REQ_TOKEN = "demo.pi.web.formToken";
    private static final String REQ_FLASH = "demo.pi.web.flash";

    /** Not serialized: after a container restart the user signs in again. */
    private transient Ctx ctx;
    private String userName = "";
    private String role = "";
    private long lastSeen;
    private final HashMap perm = new HashMap();
    private final LinkedList tokens = new LinkedList();
    /** "I:" or "E:" followed by the text, until the next page takes it. */
    private String flash;

    public SessionBean() {
        resetPerms();
    }

    // ------------------------------------------------------------ sign-in state

    public synchronized void start(Ctx c) {
        ctx = c;
        userName = c.getUser();
        role = c.getRole();
        lastSeen = Clock.now().getTime();
        tokens.clear();
        resetPerms();
        for (int i = 0; i < Const.ROLES.length; i++) {
            if (Const.ROLES[i].equals(role)) {
                String[] p = Const.ROLE_PERMISSIONS[i];
                for (int j = 0; j < p.length; j++) {
                    perm.put(p[j], Boolean.TRUE);
                }
            }
        }
    }

    /** Forgets the user. The HTTP session is invalidated by the caller when it should go. */
    public synchronized void end() {
        ctx = null;
        userName = "";
        role = "";
        tokens.clear();
        resetPerms();
    }

    private void resetPerms() {
        perm.clear();
        for (int i = 0; i < Const.ALL_PERMISSIONS.length; i++) {
            perm.put(Const.ALL_PERMISSIONS[i], Boolean.FALSE);
        }
    }

    public synchronized Ctx getCtx() {
        return ctx;
    }

    public synchronized boolean isLoggedIn() {
        return ctx != null;
    }

    public synchronized String getUserName() {
        return userName;
    }

    public synchronized String getRole() {
        return role;
    }

    /** Menu flags: #{sessionBean.perm['claim.read']}. Convenience only, never security. */
    public synchronized Map getPerm() {
        return Collections.unmodifiableMap(new HashMap(perm));
    }

    public synchronized boolean has(String permission) {
        return Boolean.TRUE.equals(perm.get(permission));
    }

    public synchronized void touch() {
        lastSeen = Clock.now().getTime();
    }

    public synchronized boolean isIdleExpired() {
        if (ctx == null) {
            return false;
        }
        long idleMs = (long) idleMinutes() * 60000L;
        return Clock.now().getTime() - lastSeen > idleMs;
    }

    public static int idleMinutes() {
        try {
            int m = Db.config().getInt(Const.CFG_SESSION_IDLE_MIN, 20);
            return m < 1 ? 20 : m;
        } catch (RuntimeException e) {
            return 20;
        }
    }

    public int getIdleMinutes() {
        return idleMinutes();
    }

    // ------------------------------------------------------------ one-time form tokens

    /**
     * The token rendered into every form of the current response. One token is
     * issued per request and shared by all forms on that page.
     */
    public String getFormToken() {
        Map req = requestMap();
        if (req == null) {
            return issueToken();
        }
        String t = (String) req.get(REQ_TOKEN);
        if (t == null) {
            t = issueToken();
            req.put(REQ_TOKEN, t);
        }
        return t;
    }

    /**
     * JSF setter for the hidden token input. The submitted value is read from the
     * request parameters by consumeSubmittedToken, so nothing is stored here.
     */
    public void setFormToken(String token) {
        // intentionally empty
    }

    /** A hidden input for plain HTML forms (the upload form posts to a servlet, not to JSF). */
    public String getTokenField() {
        return "<input type=\"hidden\" name=\"token\" value=\"" + getFormToken() + "\" />";
    }

    public synchronized String issueToken() {
        byte[] b = new byte[16];
        synchronized (RANDOM) {
            RANDOM.nextBytes(b);
        }
        String t = Hex.toHex(b);
        tokens.addLast(t);
        while (tokens.size() > MAX_TOKENS) {
            tokens.removeFirst();
        }
        return t;
    }

    /** True once per issued token; false for a repeat, an unknown or an empty token. */
    public synchronized boolean consumeToken(String token) {
        if (token == null || token.length() == 0) {
            return false;
        }
        return tokens.remove(token);
    }

    /**
     * Consumes the token posted with the current request (any request parameter
     * whose value is an issued token). False for a repeat submission.
     */
    public boolean consumeSubmittedToken() {
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc == null) {
            return false;
        }
        Map params = fc.getExternalContext().getRequestParameterMap();
        for (Iterator it = params.values().iterator(); it.hasNext();) {
            Object v = it.next();
            if (v instanceof String && consumeToken((String) v)) {
                return true;
            }
        }
        return false;
    }

    private static Map requestMap() {
        FacesContext fc = FacesContext.getCurrentInstance();
        return fc == null ? null : fc.getExternalContext().getRequestMap();
    }

    // ------------------------------------------------------------ flash message (after a redirect)

    /** A message for the next page view (set just before a redirect). */
    public synchronized void setFlash(String text, boolean error) {
        flash = text == null ? null : (error ? "E:" : "I:") + text;
    }

    /** Returns the raw flash ("I:..." or "E:...") once and clears it; null when none. */
    public synchronized String takeFlash() {
        String f = flash;
        flash = null;
        return f;
    }

    /** Takes the flash once per request, so the getters below agree within one response. */
    private void loadFlash() {
        Map req = requestMap();
        if (req == null || req.containsKey(REQ_FLASH)) {
            return;
        }
        String f = takeFlash();
        req.put(REQ_FLASH, f == null ? "" : f);
    }

    private String currentFlash() {
        loadFlash();
        Map req = requestMap();
        Object f = req == null ? null : req.get(REQ_FLASH);
        return f == null ? "" : (String) f;
    }

    public boolean isFlashPending() {
        return currentFlash().length() > 0;
    }

    public String getFlashText() {
        String f = currentFlash();
        return f.length() > 2 ? f.substring(2) : "";
    }

    public boolean isFlashError() {
        return currentFlash().startsWith("E:");
    }
}
