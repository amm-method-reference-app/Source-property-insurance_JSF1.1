package demo.pi.service;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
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
import demo.pi.security.PasswordHasher;

/**
 * Administration: users, roles, lookups, audit and job views, the dashboard counts and
 * system information. Every method opens its own transaction. Passwords are only passed
 * to PasswordHasher and never reach the audit trail or the log.
 */
public final class AdminService {
    private AdminService() {
    }

    // ------------------------------------------------------------------ users and roles

    /** Keys: user_id, username, full_name, role_code, active_flag, failed_count, locked_until. */
    public static List listUsers(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            List rows = tx.query(
                    "SELECT user_id, username, full_name, role_code, active_flag, failed_count, locked_until "
                    + "FROM app_user ORDER BY username", new Object[0]);
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Keys in: username, full_name, role_code, password. Returns the new user_id. */
    public static long createUser(Ctx ctx, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            String username = Validate.username(Validate.get(in, "username"));
            String fullName = Validate.required(Validate.get(in, "full_name"), "Full name", 80);
            String role = Validate.oneOf(Validate.get(in, "role_code"), "Role", Const.ROLES);
            // the password is deliberately not trimmed
            Object pwObj = in == null ? null : in.get("password");
            String password = pwObj == null ? "" : pwObj.toString();
            PasswordHasher.checkStrength(password, username);

            Map existing = tx.queryOne("SELECT user_id FROM app_user WHERE username = ?", new Object[] {username});
            if (existing != null) {
                throw PiException.conflict("A user with that name already exists.");
            }
            int iterations = iterations();
            String salt = PasswordHasher.newSalt();
            String hash = PasswordHasher.hash(password, salt, iterations);
            int id = tx.nextId("seq_app_user");
            tx.update("INSERT INTO app_user (user_id, username, full_name, role_code, salt_hex, pw_hash_hex, "
                    + "pw_iterations, active_flag, failed_count, must_change, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), username, fullName, role, salt, hash,
                        new Integer(iterations), "Y", new Integer(0), "N", Clock.now()});
            Audit.ok(tx, ctx.getUser(), "USER_CREATE", "user", username, "role " + role);
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Activates or deactivates a user. The last active Admin cannot be deactivated (STATE). */
    public static void setActive(Ctx ctx, String username, boolean active) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            String uname = Validate.username(username);
            Map u = tx.queryOne("SELECT user_id, role_code, active_flag FROM app_user WHERE username = ? FOR UPDATE",
                    new Object[] {uname});
            if (u == null) {
                throw PiException.notFound("User");
            }
            boolean currentlyActive = "Y".equals(Row.str(u, "active_flag"));
            if (!active && currentlyActive && "Admin".equals(Row.str(u, "role_code"))) {
                // lock every active Admin row so two parallel requests cannot both pass the check
                List admins = tx.query(
                        "SELECT username FROM app_user WHERE role_code = ? AND active_flag = ? FOR UPDATE",
                        new Object[] {"Admin", "Y"});
                int others = 0;
                for (int i = 0; i < admins.size(); i++) {
                    if (!uname.equals(Row.str((Map) admins.get(i), "username"))) {
                        others++;
                    }
                }
                if (others == 0) {
                    throw PiException.state("The last active administrator cannot be deactivated.");
                }
            }
            tx.update("UPDATE app_user SET active_flag = ? WHERE user_id = ?",
                    new Object[] {active ? "Y" : "N", new Integer(Row.integer(u, "user_id"))});
            Audit.ok(tx, ctx.getUser(), active ? "USER_ACTIVATE" : "USER_DEACTIVATE", "user", uname, null);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Clears failed_count and locked_until. */
    public static void unlock(Ctx ctx, String username) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            String uname = Validate.username(username);
            int n = tx.update("UPDATE app_user SET failed_count = 0, locked_until = NULL WHERE username = ?",
                    new Object[] {uname});
            if (n == 0) {
                throw PiException.notFound("User");
            }
            Audit.ok(tx, ctx.getUser(), "USER_UNLOCK", "user", uname, null);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Keys: role_code, permission_code. */
    public static List listRoles(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            List rows = tx.query(
                    "SELECT role_code, permission_code FROM role_permission ORDER BY role_code, permission_code",
                    new Object[0]);
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ lookups

    /** Any signed-in user. Keys: lookup_type, lookup_code, label, sort_order. */
    public static List listLookup(Ctx ctx, String lookupType) {
        Tx tx = Db.begin();
        try {
            requireSession(tx, ctx);
            String type = Validate.required(lookupType, "Lookup type", 30);
            List rows = tx.query(
                    "SELECT lookup_type, lookup_code, label, sort_order FROM lookup_value "
                    + "WHERE lookup_type = ? ORDER BY sort_order, lookup_code",
                    new Object[] {type});
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static void upsertLookup(Ctx ctx, String lookupType, String code, String label, int sortOrder) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            String type = Validate.required(lookupType, "Lookup type", 30);
            String c = Validate.required(code, "Code", 20);
            String l = Validate.required(label, "Label", 80);
            if (sortOrder < 0 || sortOrder > 9999) {
                throw PiException.validation("Sort order must be between 0 and 9999.");
            }
            int n = tx.update("UPDATE lookup_value SET label = ?, sort_order = ? WHERE lookup_type = ? AND lookup_code = ?",
                    new Object[] {l, new Integer(sortOrder), type, c});
            if (n == 0) {
                tx.update("INSERT INTO lookup_value (lookup_type, lookup_code, label, sort_order) VALUES (?, ?, ?, ?)",
                        new Object[] {type, c, l, new Integer(sortOrder)});
            }
            Audit.ok(tx, ctx.getUser(), "LOOKUP_UPSERT", "lookup", type + "/" + c, n == 0 ? "added" : "changed");
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ audit, jobs, errors

    /**
     * Newest first. Filter keys (all optional): user_name, action_code, entity_type, outcome (text, matched
     * case-insensitively and exactly), from and to (Date; the "to" day is included).
     */
    public static List listAudit(Ctx ctx, Map filter, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_AUDIT_READ);
            StringBuffer sql = new StringBuffer(
                    "SELECT audit_id, user_name, action_code, entity_type, entity_id, outcome, detail, created_at "
                    + "FROM audit_log WHERE audit_id > 0");
            List params = new ArrayList();
            addExact(sql, params, "user_name", Validate.get(filter, "user_name"));
            addExact(sql, params, "action_code", Validate.get(filter, "action_code"));
            addExact(sql, params, "entity_type", Validate.get(filter, "entity_type"));
            addExact(sql, params, "outcome", Validate.get(filter, "outcome"));
            Date from = dateOf(filter == null ? null : filter.get("from"), "From date");
            Date to = dateOf(filter == null ? null : filter.get("to"), "To date");
            if (from != null) {
                sql.append(" AND created_at >= ?");
                params.add(Clock.startOfDay(from));
            }
            if (to != null) {
                sql.append(" AND created_at < ?");
                params.add(Clock.addDays(Clock.startOfDay(to), 1));
            }
            sql.append(" ORDER BY audit_id DESC");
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

    public static List listJobRuns(Ctx ctx, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_AUDIT_READ);
            List rows = tx.query(
                    "SELECT job_run_id, job_name, started_at, finished_at, status, rows_changed, message, started_by "
                    + "FROM job_run ORDER BY job_run_id DESC", new Object[0], cap(limit));
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List listErrors(Ctx ctx, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_AUDIT_READ);
            List rows = tx.query(
                    "SELECT error_id, source, message, created_at FROM error_log ORDER BY error_id DESC",
                    new Object[0], cap(limit));
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ dashboard and system information

    /** Any signed-in user. Keys (Integer counts): customers, policies_bound, open_claims, open_invoices, overdue_invoices, open_tasks, open_referrals. */
    public static Map dashboard(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            requireSession(tx, ctx);
            Map m = new HashMap();
            m.put("customers", count(tx, "SELECT COUNT(*) FROM customer", new Object[0]));
            m.put("policies_bound", count(tx, "SELECT COUNT(*) FROM policy WHERE status_code = ?", new Object[] {"BOUND"}));
            m.put("open_claims", count(tx, "SELECT COUNT(*) FROM claim WHERE status_code IN (?, ?)",
                    new Object[] {"OPEN", "INVESTIGATING"}));
            m.put("open_invoices", count(tx, "SELECT COUNT(*) FROM invoice WHERE status_code = ?", new Object[] {"OPEN"}));
            m.put("overdue_invoices", count(tx, "SELECT COUNT(*) FROM invoice WHERE status_code = ?", new Object[] {"OVERDUE"}));
            m.put("open_tasks", count(tx, "SELECT COUNT(*) FROM task WHERE status_code = ?", new Object[] {"OPEN"}));
            m.put("open_referrals", count(tx, "SELECT COUNT(*) FROM underwriting_referral WHERE status_code = ?",
                    new Object[] {"OPEN"}));
            tx.commit();
            return m;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Keys: db_product, db_version, java_version, max_memory_mb (Long), demo_marker. */
    public static Map systemInfo(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            String product = "unavailable";
            String version = "";
            try {
                DatabaseMetaData md = tx.connection().getMetaData();
                product = md.getDatabaseProductName();
                version = md.getDatabaseProductVersion();
            } catch (SQLException e) {
                product = "unavailable";
            }
            Map marker = tx.queryOne("SELECT meta_value FROM app_meta WHERE meta_key = ?", new Object[] {"demo_marker"});
            Map m = new HashMap();
            m.put("db_product", product == null ? "" : product);
            m.put("db_version", version == null ? "" : version);
            m.put("java_version", System.getProperty("java.version", ""));
            m.put("max_memory_mb", new Long(Runtime.getRuntime().maxMemory() / (1024L * 1024L)));
            m.put("demo_marker", marker == null ? "" : Row.str(marker, "meta_value"));
            tx.commit();
            return m;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ helpers

    /** A valid Ctx names an active user whose role matches. SESSION otherwise. */
    private static void requireSession(Tx tx, Ctx ctx) {
        if (ctx == null) {
            throw PiException.session("Your session is no longer valid. Please sign in again.");
        }
        long n = tx.queryLong(
                "SELECT COUNT(*) FROM app_user WHERE username = ? AND role_code = ? AND active_flag = ?",
                new Object[] {ctx.getUser(), ctx.getRole(), "Y"});
        if (n == 0) {
            throw PiException.session("Your session is no longer valid. Please sign in again.");
        }
    }

    private static Integer count(Tx tx, String sql, Object[] params) {
        return new Integer((int) tx.queryLong(sql, params));
    }

    private static void addExact(StringBuffer sql, List params, String column, String value) {
        if (value.length() == 0) {
            return;
        }
        // column is always one of the four literal names above, never user input
        sql.append(" AND UPPER(").append(column).append(") = ?");
        params.add(value.toUpperCase());
    }

    private static Date dateOf(Object v, String label) {
        if (v == null) {
            return null;
        }
        if (v instanceof Date) {
            return (Date) v;
        }
        String s = v.toString().trim();
        if (s.length() == 0) {
            return null;
        }
        return Clock.parseDate(s, label);
    }

    /** limit below 1 or above search.limit becomes search.limit. */
    private static int cap(int limit) {
        int max = Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
        if (max < 1) {
            max = 200;
        }
        if (limit < 1 || limit > max) {
            return max;
        }
        return limit;
    }

    /** The configured iteration count, never below the schema minimum of 1000. */
    private static int iterations() {
        int n = Db.config().getInt(Const.CFG_PW_ITERATIONS, 1000);
        return n < 1000 ? 1000 : n;
    }
}
