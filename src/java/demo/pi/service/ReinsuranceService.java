package demo.pi.service;

import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Reinsurance treaties and cessions.
 *
 * Cession rule (from the contract): for each BOUND policy that has no cession under the treaty yet,
 * if the policy limit_cents is at most the treaty retention_cents the ceded amount is 0 (the
 * insurer keeps the whole risk); otherwise ceded = Money.mulBp(premium_cents, share_bp).
 * Example (hand-worked): premium 120000 cents, share 4000 bp (40%) gives 48000 cents ceded.
 * The treaty limit_cents is stored for reference and is not used in this simplified calculation.
 *
 * cedeBoundPolicies locks the treaty row (SELECT ... FOR UPDATE) so two concurrent runs are
 * serialised, and selects only policies with no cession for the treaty (NOT EXISTS), so a second
 * run in the same or a later transaction cedes nothing new. The UNIQUE (treaty_id, policy_id)
 * constraint is the last line of defence. The audit row is in the same transaction.
 */
public final class ReinsuranceService {
    private ReinsuranceService() {
    }

    public static long createTreaty(Ctx ctx, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REINSURANCE);
            String code = Validate.required(Validate.get(in, "treaty_code"), "Treaty code", 12).toUpperCase();
            String name = Validate.required(Validate.get(in, "name"), "Name", 80);
            long retention = number(in, "retention_cents", "Retention");
            long limit = number(in, "limit_cents", "Limit");
            long shareBp = number(in, "share_bp", "Share");
            Object eff = in == null ? null : in.get("effective_on");
            if (!(eff instanceof Date)) {
                throw PiException.validation("Effective date is required.");
            }
            if (retention < 0 || retention > Money.MAX_CENTS) {
                throw PiException.validation("Retention must be zero or more.");
            }
            if (limit <= 0 || limit > Money.MAX_CENTS) {
                throw PiException.validation("Limit must be greater than zero.");
            }
            if (shareBp < 1 || shareBp > 10000) {
                throw PiException.validation("Share must be between 1 and 10000 basis points.");
            }
            if (tx.queryLong("SELECT COUNT(*) FROM treaty WHERE treaty_code = ?", new Object[] {code}) > 0) {
                throw PiException.conflict("A treaty with code " + code + " already exists.");
            }
            int id = tx.nextId("seq_treaty");
            tx.update("INSERT INTO treaty (treaty_id, treaty_code, name, retention_cents, limit_cents, share_bp, effective_on) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), code, name, new Long(retention), new Long(limit),
                        new Integer((int) shareBp), (Date) eff});
            Audit.ok(tx, ctx.getUser(), "TREATY_CREATE", "treaty", Integer.toString(id),
                    code + " retention " + Money.format(retention) + " limit " + Money.format(limit) + " share " + shareBp + " bp");
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List listTreaties(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REINSURANCE);
            List rows = tx.query("SELECT treaty_id, treaty_code, name, retention_cents, limit_cents, share_bp, effective_on "
                    + "FROM treaty ORDER BY treaty_id", new Object[0]);
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static int cedeBoundPolicies(Ctx ctx, long treatyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REINSURANCE);
            Object tid = ref(treatyId, "Treaty");
            List found = tx.query("SELECT treaty_id, treaty_code, retention_cents, share_bp FROM treaty "
                    + "WHERE treaty_id = ? FOR UPDATE", new Object[] {tid});
            if (found.isEmpty()) {
                throw PiException.notFound("Treaty");
            }
            Map t = (Map) found.get(0);
            long retention = Row.lng(t, "retention_cents");
            long shareBp = Row.lng(t, "share_bp");

            List policies = tx.query("SELECT p.policy_id, p.limit_cents, p.premium_cents FROM policy p "
                    + "WHERE p.status_code = 'BOUND' AND NOT EXISTS "
                    + "(SELECT 1 FROM cession c WHERE c.treaty_id = ? AND c.policy_id = p.policy_id) "
                    + "ORDER BY p.policy_id", new Object[] {tid});
            int count = 0;
            long total = 0L;
            Date now = Clock.now();
            Iterator it = policies.iterator();
            while (it.hasNext()) {
                Map p = (Map) it.next();
                long ceded = 0L;
                if (Row.lng(p, "limit_cents") > retention) {
                    ceded = Money.mulBp(Row.lng(p, "premium_cents"), shareBp);
                }
                tx.update("INSERT INTO cession (cession_id, treaty_id, policy_id, ceded_cents, created_at) VALUES (?, ?, ?, ?, ?)",
                        new Object[] {new Integer(tx.nextId("seq_cession")), tid, new Integer(Row.integer(p, "policy_id")),
                            new Long(ceded), now});
                total = Money.add(total, ceded);
                count++;
            }
            Audit.ok(tx, ctx.getUser(), "TREATY_CEDE", "treaty", Long.toString(treatyId),
                    Row.str(t, "treaty_code") + ": " + count + " policies ceded, total " + Money.format(total));
            tx.commit();
            return count;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List listCessions(Ctx ctx, long treatyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REINSURANCE);
            List rows = tx.query("SELECT c.cession_id, c.treaty_id, c.policy_id, p.policy_no, p.premium_cents, "
                    + "p.limit_cents AS policy_limit_cents, c.ceded_cents, c.created_at "
                    + "FROM cession c, policy p WHERE c.treaty_id = ? AND p.policy_id = c.policy_id ORDER BY c.cession_id",
                    new Object[] {ref(treatyId, "Treaty")});
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    private static long number(Map in, String key, String label) {
        Object v = in == null ? null : in.get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        throw PiException.validation(label + " is required.");
    }

    private static Object ref(long id, String what) {
        if (id < 1 || id > Integer.MAX_VALUE) {
            throw PiException.notFound(what);
        }
        return new Integer((int) id);
    }
}
