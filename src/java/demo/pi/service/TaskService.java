package demo.pi.service;

import java.util.Date;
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

/** Work items: create, complete, list the open ones, list the overdue ones. */
public final class TaskService {
    private static final String COLUMNS = "task_id, title, task_kind, status_code, due_on, assigned_to, "
            + "related_type, related_id, created_at, completed_at";

    private TaskService() {
    }

    /** Keys: title, task_kind, due_on (Date), assigned_to, related_type, related_id (Long). Returns the task id. */
    public static long create(Ctx ctx, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_TASK_WRITE);

            String title = Validate.required(Validate.get(in, "title"), "Title", 120);
            String kind = Validate.required(Validate.get(in, "task_kind"), "Task kind", 20);
            Object dueObj = in == null ? null : in.get("due_on");
            if (!(dueObj instanceof Date)) {
                throw PiException.validation("Due date is required.");
            }
            Date due = (Date) dueObj;
            String assigned = Validate.optional(Validate.get(in, "assigned_to"), "Assigned to", 40);
            String relType = Validate.optional(Validate.get(in, "related_type"), "Related type", 20);
            Object relIdObj = in == null ? null : in.get("related_id");
            Object relId = Db.NULL_INTEGER;
            if (relIdObj != null) {
                long n = relIdObj instanceof Number ? ((Number) relIdObj).longValue() : Validate.id(relIdObj.toString(), "Related id");
                if (n < 1 || n > Integer.MAX_VALUE) {
                    throw PiException.validation("Related id is not valid.");
                }
                relId = new Integer((int) n);
            }
            if (relId != Db.NULL_INTEGER && relType == null) {
                throw PiException.validation("Related type is required when a related id is given.");
            }

            int id = tx.nextId("seq_task");
            tx.update("INSERT INTO task (task_id, title, task_kind, status_code, due_on, assigned_to, related_type, "
                    + "related_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), title, kind, "OPEN", due,
                        assigned == null ? (Object) Db.NULL_VARCHAR : (Object) assigned,
                        relType == null ? (Object) Db.NULL_VARCHAR : (Object) relType,
                        relId, Clock.now()});
            Audit.ok(tx, ctx.getUser(), "TASK_CREATE", "task", Integer.toString(id), title);
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** OPEN tasks only; STATE otherwise. */
    public static void complete(Ctx ctx, long taskId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_TASK_WRITE);
            if (taskId < 1 || taskId > Integer.MAX_VALUE) {
                throw PiException.validation("Task is not valid.");
            }
            Integer id = new Integer((int) taskId);
            Map t = tx.queryOne("SELECT task_id, status_code FROM task WHERE task_id = ?", new Object[] {id});
            if (t == null) {
                throw PiException.notFound("Task");
            }
            if (!"OPEN".equals(Row.str(t, "status_code"))) {
                throw PiException.state("Only an open task can be completed.");
            }
            int n = tx.update("UPDATE task SET status_code = ?, completed_at = ? WHERE task_id = ? AND status_code = ?",
                    new Object[] {"DONE", Clock.now(), id, "OPEN"});
            if (n != 1) {
                throw PiException.state("Only an open task can be completed.");
            }
            Audit.ok(tx, ctx.getUser(), "TASK_COMPLETE", "task", id.toString(), null);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Open tasks by due date; a null or empty assignedTo lists every open task. */
    public static List listOpen(Ctx ctx, String assignedTo) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_TASK_WRITE);
            String who = assignedTo == null ? "" : assignedTo.trim();
            if (who.length() > 40) {
                throw PiException.validation("Assigned to must be at most 40 characters.");
            }
            int limit = searchLimit();
            if (who.length() == 0) {
                return tx.query("SELECT " + COLUMNS + " FROM task WHERE status_code = ? ORDER BY due_on, task_id",
                        new Object[] {"OPEN"}, limit);
            }
            return tx.query("SELECT " + COLUMNS + " FROM task WHERE status_code = ? AND assigned_to = ? "
                    + "ORDER BY due_on, task_id", new Object[] {"OPEN", who}, limit);
        } finally {
            tx.close();
        }
    }

    /** Open tasks whose due date is before the start of the day of asOf. */
    public static List overdue(Ctx ctx, Date asOf) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_TASK_WRITE);
            if (asOf == null) {
                throw PiException.validation("As-of date is required.");
            }
            return tx.query("SELECT " + COLUMNS + " FROM task WHERE status_code = ? AND due_on < ? ORDER BY due_on, task_id",
                    new Object[] {"OPEN", Clock.startOfDay(asOf)}, searchLimit());
        } finally {
            tx.close();
        }
    }

    private static int searchLimit() {
        int n = Db.config().getInt("search.limit", 200);
        if (n < 1) {
            n = 200;
        }
        if (n > 5000) {
            n = 5000;
        }
        return n;
    }
}
