package demo.pi.web;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import javax.faces.context.FacesContext;
import javax.faces.model.SelectItem;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.service.CustomerService;
import demo.pi.service.PolicyService;

/**
 * Shared helpers for the feature beans. A bean holds presentation state only:
 * form text, the list last shown and the id being viewed. It converts form text
 * into the typed Maps the services expect, calls the service with the session
 * Ctx, and turns a failure into a message. The services enforce permissions;
 * can(...) only decides whether a read is worth calling.
 *
 * Detail and queue pages load their data from a readyXxx getter placed in an
 * f:subview before the page's messages. It runs once per request, so messages
 * it adds show on the same page.
 */
public abstract class BaseBean implements Serializable {
    private SessionBean sessionBean;

    public SessionBean getSessionBean() {
        return sessionBean;
    }

    public void setSessionBean(SessionBean sessionBean) {
        this.sessionBean = sessionBean;
    }

    // ------------------------------------------------------------ session, tokens, messages

    /** The acting user. SESSION when nobody is signed in. */
    protected Ctx ctx() {
        Ctx c = sessionBean == null ? null : sessionBean.getCtx();
        if (c == null) {
            throw PiException.session("Your session has ended. Sign in again.");
        }
        return c;
    }

    /** Menu flag check. Convenience only: the services enforce the permission. */
    protected boolean can(String permission) {
        return sessionBean != null && sessionBean.has(permission);
    }

    /**
     * Consumes the one-time token posted with this form. A repeat (double click,
     * back button, stale tab) adds a message and returns false; the action then
     * does nothing.
     */
    protected boolean guard() {
        if (sessionBean != null && sessionBean.consumeSubmittedToken()) {
            return true;
        }
        Messages.errorText("That form was already submitted.");
        return false;
    }

    /**
     * Shows the failure and returns the navigation outcome. A SESSION failure
     * ends the sign-in and returns "login"; anything else returns null (same page).
     */
    protected String fail(Throwable t) {
        String outcome = Messages.error(t);
        if (outcome != null && sessionBean != null) {
            sessionBean.end();
        }
        return outcome;
    }

    protected static void info(String text) {
        Messages.info(text);
    }

    /** True the first time this key is asked for in the current request. */
    protected boolean firstInRequest(String key) {
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc == null) {
            return true;
        }
        Map req = fc.getExternalContext().getRequestMap();
        String k = "demo.pi.web.once." + getClass().getName() + "." + key;
        if (req.containsKey(k)) {
            return false;
        }
        req.put(k, Boolean.TRUE);
        return true;
    }

    /** True when the current request is a plain GET (a link or address-bar visit, not a form post). */
    protected static boolean isGet() {
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc == null) {
            return false;
        }
        Object r = fc.getExternalContext().getRequest();
        return r instanceof javax.servlet.http.HttpServletRequest
                && "GET".equals(((javax.servlet.http.HttpServletRequest) r).getMethod());
    }

    /** A request parameter (trimmed), or "". Used for links (f:param) and ?id= page links. */
    protected static String param(String name) {
        FacesContext fc = FacesContext.getCurrentInstance();
        if (fc == null) {
            return "";
        }
        Object v = fc.getExternalContext().getRequestParameterMap().get(name);
        return v == null ? "" : v.toString().trim();
    }

    // ------------------------------------------------------------ form text to typed values

    protected static String text(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    /** Copies the listed keys into a new Map, dropping blank values (for search filters). */
    protected static Map filter(Map form, String[] keys) {
        Map out = new HashMap();
        for (int i = 0; i < keys.length; i++) {
            String v = text(form.get(keys[i]));
            if (v.length() > 0) {
                out.put(keys[i], v);
            }
        }
        return out;
    }

    /** Copies the listed keys keeping blanks as "" so the service reports what is missing. */
    protected static Map pickAll(Map form, String[] keys) {
        Map out = new HashMap();
        for (int i = 0; i < keys.length; i++) {
            out.put(keys[i], text(form.get(keys[i])));
        }
        return out;
    }

    /** Null for blank text, else the trimmed text. */
    protected static String optional(Object v) {
        String s = text(v);
        return s.length() == 0 ? null : s;
    }

    protected static Long money(String text, String label) {
        return new Long(Money.parsePositive(text, label));
    }

    protected static Long moneyZero(String text, String label) {
        return new Long(Money.parseNonNegative(text, label));
    }

    protected static Date date(String text, String label) {
        return Clock.parseDate(text, label);
    }

    /** Null for a blank date, else the parsed date. */
    protected static Date optDate(String text, String label) {
        return text(text).length() == 0 ? null : Clock.parseDate(text, label);
    }

    protected static Integer whole(String text, String label, int min, int max) {
        return new Integer(Validate.intRange(text, label, min, max));
    }

    /**
     * Text for form fields from a service row. Keys ending in _cents show as
     * dollars.cents, Dates as yyyy-mm-dd, other values as their text.
     */
    protected static Map toForm(Map row, String[] keys) {
        Map out = new HashMap();
        for (int i = 0; i < keys.length; i++) {
            Object v = row == null ? null : row.get(keys[i]);
            String s;
            if (v == null) {
                s = "";
            } else if (v instanceof Date) {
                s = Clock.formatDate((Date) v);
            } else if (v instanceof Number && keys[i].endsWith("_cents")) {
                s = Money.format(((Number) v).longValue());
            } else {
                s = v.toString();
            }
            out.put(keys[i], s);
        }
        return out;
    }

    protected int limit() {
        try {
            return Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
        } catch (RuntimeException e) {
            return 200;
        }
    }

    protected static String today() {
        return Clock.formatDate(Clock.now());
    }

    protected static long lng(Map row, String key) {
        return row == null ? 0L : Row.lng(row, key);
    }

    protected static List nonNullList(List l) {
        return l == null ? new ArrayList() : l;
    }

    /** The policy id for a policy number (first match), NOT_FOUND when absent. */
    protected long policyIdForNo(String policyNo) {
        String no = text(policyNo);
        if (no.length() == 0) {
            throw PiException.validation("Policy number is required.");
        }
        Map f = new HashMap();
        f.put("policy_no", no);
        List rows = PolicyService.search(ctx(), f, 1);
        if (rows == null || rows.isEmpty()) {
            throw PiException.notFound("Policy " + no);
        }
        return lng((Map) rows.get(0), "policy_id");
    }

    /** The customer id for a customer number, NOT_FOUND when absent. */
    protected long customerIdForNo(String customerNo) {
        String no = text(customerNo);
        if (no.length() == 0) {
            throw PiException.validation("Customer number is required.");
        }
        Map f = new HashMap();
        f.put("customer_no", no);
        List rows = CustomerService.search(ctx(), f, 1);
        if (rows == null || rows.isEmpty()) {
            throw PiException.notFound("Customer " + no);
        }
        return lng((Map) rows.get(0), "customer_id");
    }

    // ------------------------------------------------------------ select items

    protected static List itemsOf(String[] values, boolean withBlank) {
        List out = new ArrayList();
        if (withBlank) {
            out.add(new SelectItem("", "(any)"));
        }
        for (int i = 0; i < values.length; i++) {
            out.add(new SelectItem(values[i], values[i]));
        }
        return out;
    }

    /** Items from service rows: value from one key, label from another. */
    protected static List itemsFrom(List rows, String valueKey, String labelKey, boolean withBlank) {
        List out = new ArrayList();
        if (withBlank) {
            out.add(new SelectItem("", "(choose)"));
        }
        for (Iterator it = nonNullList(rows).iterator(); it.hasNext();) {
            Map r = (Map) it.next();
            String v = text(r.get(valueKey));
            String l = text(r.get(labelKey));
            out.add(new SelectItem(v, l.length() == 0 ? v : v + " - " + l));
        }
        return out;
    }
}
