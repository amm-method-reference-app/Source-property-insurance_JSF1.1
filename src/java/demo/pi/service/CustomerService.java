package demo.pi.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Customers: search, read, create (with a duplicate check), update, history.
 * Duplicate means the same last name, first name (case-insensitive) and postal code.
 * Every method opens its own transaction and checks the permission first.
 */
public final class CustomerService {
    private static final String[] STATUSES = {"ACTIVE", "INACTIVE"};

    private CustomerService() {
    }

    /** Filter keys: last_name (prefix), postal_code (exact), customer_no (exact). At least one is required. */
    public static List search(Ctx ctx, Map filter, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            String lastName = Validate.get(filter, "last_name");
            String postal = Validate.get(filter, "postal_code");
            String customerNo = Validate.get(filter, "customer_no");
            if (lastName.length() == 0 && postal.length() == 0 && customerNo.length() == 0) {
                throw PiException.validation("Enter a last name, postal code or customer number to search.");
            }
            StringBuffer sql = new StringBuffer(
                    "SELECT customer_id, customer_no, last_name, first_name, email, phone, address1, city, "
                    + "state_code, postal_code, status_code, created_at FROM customer WHERE 1 = 1");
            List params = new ArrayList();
            if (lastName.length() > 0) {
                if (lastName.length() > 60) {
                    throw PiException.validation("Last name must be at most 60 characters.");
                }
                sql.append(" AND UPPER(last_name) LIKE ?");
                params.add(likeEscape(lastName.toUpperCase()) + "%");
            }
            if (postal.length() > 0) {
                if (postal.length() > 10) {
                    throw PiException.validation("Postal code must be at most 10 characters.");
                }
                sql.append(" AND postal_code = ?");
                params.add(postal);
            }
            if (customerNo.length() > 0) {
                if (customerNo.length() > 12) {
                    throw PiException.validation("Customer number must be at most 12 characters.");
                }
                sql.append(" AND customer_no = ?");
                params.add(customerNo.toUpperCase());
            }
            sql.append(" ORDER BY last_name, first_name, customer_id");
            List rows = tx.query(sql.toString(), params.toArray(), cap(limit));
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static Map get(Ctx ctx, long customerId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            Map row = getInTx(tx, customerId);
            tx.commit();
            return row;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** No permission check; NOT_FOUND when absent. For other services inside their own transaction. */
    public static Map getInTx(Tx tx, long customerId) {
        Map row = tx.queryOne("SELECT * FROM customer WHERE customer_id = ?", new Object[] {new Long(customerId)});
        if (row == null) {
            throw PiException.notFound("Customer");
        }
        return row;
    }

    /**
     * Keys: last_name, first_name, email, phone, address1, city, state_code, postal_code, force.
     * CONFLICT when a customer with the same last name, first name and postal code exists, unless force is "Y".
     */
    public static long create(Ctx ctx, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_WRITE);
            Map c = clean(in);
            boolean force = "Y".equals(Validate.get(in, "force"));
            if (!force) {
                List dups = duplicatesInTx(tx, (String) c.get("last_name"), (String) c.get("first_name"),
                        (String) c.get("postal_code"));
                if (!dups.isEmpty()) {
                    Map first = (Map) dups.get(0);
                    throw PiException.conflict("A customer with the same name and postal code already exists ("
                            + Row.str(first, "customer_no") + ").");
                }
            }
            int id = tx.nextId("seq_customer");
            String no = tx.nextRef("seq_customer_no", "C", 7);
            tx.update("INSERT INTO customer (customer_id, customer_no, last_name, first_name, email, phone, address1, "
                    + "city, state_code, postal_code, status_code, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)",
                    new Object[] {
                        new Integer(id), no, c.get("last_name"), c.get("first_name"),
                        nv(c.get("email")), nv(c.get("phone")), c.get("address1"), c.get("city"),
                        c.get("state_code"), c.get("postal_code"), Clock.now(), ctx.getUser()});
            Audit.ok(tx, ctx.getUser(), "CUSTOMER_CREATE", "customer", Integer.toString(id),
                    "customer_no=" + no + (force ? " (duplicate check skipped)" : ""));
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Same keys as create (force ignored) plus status_code (ACTIVE or INACTIVE; the current value is kept when absent). */
    public static void update(Ctx ctx, long customerId, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_WRITE);
            Map current = getInTx(tx, customerId);
            Map c = clean(in);
            String status = Validate.get(in, "status_code");
            if (status.length() == 0) {
                status = Row.str(current, "status_code");
            } else {
                status = Validate.oneOf(status, "Status", STATUSES);
            }
            int n = tx.update("UPDATE customer SET last_name = ?, first_name = ?, email = ?, phone = ?, address1 = ?, "
                    + "city = ?, state_code = ?, postal_code = ?, status_code = ? WHERE customer_id = ?",
                    new Object[] {
                        c.get("last_name"), c.get("first_name"), nv(c.get("email")), nv(c.get("phone")),
                        c.get("address1"), c.get("city"), c.get("state_code"), c.get("postal_code"),
                        status, new Long(customerId)});
            if (n != 1) {
                throw PiException.notFound("Customer");
            }
            Audit.ok(tx, ctx.getUser(), "CUSTOMER_UPDATE", "customer", Long.toString(customerId),
                    "customer_no=" + Row.str(current, "customer_no") + " status=" + status);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Keys used: last_name, first_name, postal_code (all required). */
    public static List findDuplicates(Ctx ctx, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            String last = Validate.required(Validate.get(in, "last_name"), "Last name", 60);
            String first = Validate.required(Validate.get(in, "first_name"), "First name", 60);
            String postal = Validate.postal(Validate.get(in, "postal_code"));
            List rows = duplicatesInTx(tx, last, first, postal);
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Map with keys policies, claims, documents (each a List of Maps). */
    public static Map history(Ctx ctx, long customerId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            getInTx(tx, customerId);
            Object[] p = new Object[] {new Long(customerId)};
            int max = cap(0);
            Map out = new HashMap();
            out.put("policies", tx.query(
                    "SELECT policy_id, policy_no, status_code, effective_on, expires_on, premium_cents "
                    + "FROM policy WHERE customer_id = ? ORDER BY policy_id DESC", p, max));
            out.put("claims", tx.query(
                    "SELECT c.claim_id, c.claim_no, p.policy_no, c.loss_on, c.cause_code, c.status_code "
                    + "FROM claim c, policy p WHERE p.policy_id = c.policy_id AND p.customer_id = ? "
                    + "ORDER BY c.claim_id DESC", p, max));
            out.put("documents", tx.query(
                    "SELECT document_id, claim_id, file_name, content_type, size_bytes, uploaded_at "
                    + "FROM document WHERE customer_id = ? ORDER BY document_id DESC", p, max));
            tx.commit();
            return out;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ private helpers

    private static List duplicatesInTx(Tx tx, String last, String first, String postal) {
        return tx.query("SELECT customer_id, customer_no, last_name, first_name, postal_code, status_code "
                + "FROM customer WHERE UPPER(last_name) = ? AND UPPER(first_name) = ? AND postal_code = ? "
                + "ORDER BY customer_id",
                new Object[] {last.toUpperCase(), first.toUpperCase(), postal});
    }

    /** Validates and trims the editable fields. Optional values may be null in the result. */
    private static Map clean(Map in) {
        Map m = new HashMap();
        m.put("last_name", Validate.required(Validate.get(in, "last_name"), "Last name", 60));
        m.put("first_name", Validate.required(Validate.get(in, "first_name"), "First name", 60));
        m.put("email", Validate.email(Validate.get(in, "email"), false));
        m.put("phone", Validate.phone(Validate.get(in, "phone"), false));
        m.put("address1", Validate.required(Validate.get(in, "address1"), "Address", 100));
        m.put("city", Validate.required(Validate.get(in, "city"), "City", 60));
        m.put("state_code", Validate.state(Validate.get(in, "state_code")));
        m.put("postal_code", Validate.postal(Validate.get(in, "postal_code")));
        return m;
    }

    /** A bind value for an optional string. */
    private static Object nv(Object s) {
        return s == null ? (Object) Db.NULL_VARCHAR : s;
    }

    private static int cap(int requested) {
        int max = Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
        if (requested <= 0 || requested > max) {
            return max;
        }
        return requested;
    }

    /** Escapes LIKE wildcards with the default escape character. */
    private static String likeEscape(String s) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' || ch == '%' || ch == '_') {
                sb.append('\\');
            }
            sb.append(ch);
        }
        return sb.toString();
    }
}
