package demo.pi.service;

import demo.pi.core.Clock;
import demo.pi.db.Db;
import demo.pi.db.Tx;

/**
 * Audit trail. Services call Audit.write inside the same transaction as the
 * change, so the row commits or rolls back with it. Details must never hold
 * passwords or tokens.
 */
public final class Audit {
    private Audit() {
    }

    public static void write(Tx tx, String user, String action, String entityType, String entityId,
            String outcome, String detail) {
        String d = detail;
        if (d != null && d.length() > 400) {
            d = d.substring(0, 400);
        }
        tx.update("INSERT INTO audit_log (audit_id, user_name, action_code, entity_type, entity_id, outcome, detail, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                new Object[] {
                    new Integer(tx.nextId("seq_audit_log")),
                    user == null ? (Object) Db.NULL_VARCHAR : (Object) user,
                    action, entityType,
                    entityId == null ? (Object) Db.NULL_VARCHAR : (Object) entityId,
                    outcome,
                    d == null ? (Object) Db.NULL_VARCHAR : (Object) d,
                    Clock.now()});
    }

    /** Shortcut for an OK outcome. */
    public static void ok(Tx tx, String user, String action, String entityType, String entityId, String detail) {
        write(tx, user, action, entityType, entityId, "OK", detail);
    }
}
