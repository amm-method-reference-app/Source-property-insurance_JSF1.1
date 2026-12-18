package demo.pi.web;

import javax.faces.context.ExternalContext;
import javax.faces.context.FacesContext;

import demo.pi.core.Ctx;
import demo.pi.security.AuthService;

/**
 * Sign-in and sign-out. Request scope: the password exists only for the
 * request that posts it. Managed bean "loginBean".
 */
public class LoginBean extends BaseBean {
    private String username = "";
    private String password = "";

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username == null ? "" : username.trim();
    }

    /** Never echoed back to the page. */
    public String getPassword() {
        return "";
    }

    public void setPassword(String password) {
        this.password = password == null ? "" : password;
    }

    /** Text for the reason the AuthFilter gave (?reason=idle or ?reason=signin). */
    public String getReasonText() {
        String r = param("reason");
        if ("idle".equals(r)) {
            return "Your session ended after a period of inactivity. Sign in again.";
        }
        if ("signin".equals(r)) {
            return "Please sign in.";
        }
        if ("out".equals(r)) {
            return "You have signed out.";
        }
        return "";
    }

    public String login() {
        String u = username;
        String p = password;
        password = "";
        if (!guard()) {
            return null;
        }
        try {
            Ctx c = AuthService.login(u, p);
            getSessionBean().start(c);
            username = "";
            return "index";
        } catch (RuntimeException e) {
            Messages.error(e);
            return null;
        }
    }

    /** Ends the sign-in and the HTTP session. Not guarded: signing out is always allowed. */
    public String logout() {
        if (getSessionBean() != null) {
            getSessionBean().end();
        }
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc == null) {
            return "login";
        }
        // Invalidate, then redirect: rendering a page in the same request would
        // touch the dead session. A new request starts a clean one.
        ExternalContext ec = fc.getExternalContext();
        Object s = ec.getSession(false);
        if (s instanceof javax.servlet.http.HttpSession) {
            ((javax.servlet.http.HttpSession) s).invalidate();
        }
        try {
            ec.redirect(ec.getRequestContextPath() + "/login.faces?reason=out");
            fc.responseComplete();
        } catch (java.io.IOException e) {
            return "login";
        }
        return null;
    }
}
