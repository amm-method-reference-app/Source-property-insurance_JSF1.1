package demo.pi.job;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Tx;
import demo.pi.security.Authz;
import demo.pi.service.Audit;

/**
 * Runs one named job with a job_run record around it.
 *
 * Steps (three separate transactions, so a failing job still leaves a FAILED record):
 *  1. permission check, then job_run row with status RUNNING, committed;
 *  2. the job itself, in one transaction (all or nothing);
 *  3. job_run set to OK (rows_changed, message) and an audit row, committed.
 * When step 2 fails, its changes are rolled back, job_run is set to FAILED, a row is
 * written to error_log, and the method returns status FAILED (it does not rethrow).
 * A missing permission or an unknown job name is thrown to the caller (DENIED, VALIDATION).
 */
public final class JobRunner {
    private JobRunner() {
    }

    /** The body of a job: runs inside the job transaction and returns the number of rows changed. */
    public interface Work {
        int run(Tx tx, Ctx ctx, Date asOf);
    }

    /** Returns job_run_id (Long), status (String), rows_changed (Integer), message (String). */
    public static Map run(Ctx ctx, String jobName, Date asOf) {
        return runWith(ctx, jobName, asOf, null);
    }

    /**
     * Same as run, but with the given body instead of the built-in job of that name (the name is still
     * checked against the job list and the permission job.run is still required). Used by tests to
     * exercise the FAILED path; a null body runs the built-in job.
     */
    public static Map runWith(Ctx ctx, String jobName, Date asOf, Work work) {
        String name = jobName == null ? "" : jobName.trim().toUpperCase();
        if (!Validate.isOneOf(name, Const.JOBS)) {
            // Permission is still checked first so a caller without job.run learns nothing about job names.
            Tx probe = Db.begin();
            try {
                Authz.require(probe, ctx, Const.P_JOB_RUN);
            } finally {
                probe.close();
            }
            throw PiException.validation("Unknown job. Use RENEWAL, EXPIRATION, FRAUD, PAYMENT or RESERVE.");
        }
        Date when = asOf == null ? Clock.now() : asOf;

        // Step 1: permission and RUNNING record.
        int runId;
        Tx t1 = Db.begin();
        try {
            Authz.require(t1, ctx, Const.P_JOB_RUN);
            runId = t1.nextId("seq_job_run");
            t1.update("INSERT INTO job_run (job_run_id, job_name, started_at, status, rows_changed, started_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(runId), name, Clock.now(), "RUNNING", new Integer(0), ctx.getUser()});
            t1.commit();
        } catch (RuntimeException e) {
            t1.rollback();
            throw e;
        } finally {
            t1.close();
        }

        // Step 2: the job, in its own transaction.
        int rows = 0;
        String failure = null;
        Tx t2 = Db.begin();
        try {
            rows = work == null ? dispatch(name, t2, ctx, when) : work.run(t2, ctx, when);
            t2.commit();
        } catch (RuntimeException e) {
            t2.rollback();
            failure = describe(e);
            rows = 0;
            Log.error("job " + name + " failed", e);
        } finally {
            t2.close();
        }

        // Step 3: the outcome.
        String status = failure == null ? Const.OK : Const.FAILED;
        String message = failure == null
                ? limit("Job " + name + " for " + Clock.formatDate(when) + ": " + rows + " row(s) changed.", 400)
                : limit(failure, 400);
        try {
            finish(ctx, runId, name, status, rows, message);
        } catch (RuntimeException e) {
            // The job's own work is already committed or rolled back; report that the record could not be closed.
            Log.error("job " + name + " could not record its outcome", e);
            status = Const.FAILED;
            message = limit("The outcome of job " + name + " could not be recorded.", 400);
        }

        Map out = new HashMap();
        out.put("job_run_id", new Long(runId));
        out.put("status", status);
        out.put("rows_changed", new Integer(rows));
        out.put("message", message);
        return out;
    }

    private static int dispatch(String name, Tx tx, Ctx ctx, Date asOf) {
        if (Const.JOB_RENEWAL.equals(name)) {
            return RenewalJob.run(tx, ctx, asOf);
        }
        if (Const.JOB_EXPIRATION.equals(name)) {
            return ExpirationJob.run(tx, ctx, asOf);
        }
        if (Const.JOB_FRAUD.equals(name)) {
            return FraudJob.run(tx, ctx, asOf);
        }
        if (Const.JOB_PAYMENT.equals(name)) {
            return PaymentJob.run(tx, ctx, asOf);
        }
        if (Const.JOB_RESERVE.equals(name)) {
            return ReserveJob.run(tx, ctx, asOf);
        }
        throw PiException.validation("Unknown job.");
    }

    /** Step 3 (and the failure path): update job_run, write error_log on failure, audit, in one transaction. */
    private static void finish(Ctx ctx, int runId, String name, String status, int rows, String message) {
        Tx tx = Db.begin();
        try {
            tx.update("UPDATE job_run SET status = ?, finished_at = ?, rows_changed = ?, message = ? WHERE job_run_id = ?",
                    new Object[] {status, Clock.now(), new Integer(rows), message, new Integer(runId)});
            if (Const.FAILED.equals(status)) {
                logError(tx, "job." + name, message);
                Audit.write(tx, ctx.getUser(), "JOB_RUN", "job_run", Integer.toString(runId), Const.FAILED, message);
            } else {
                Audit.ok(tx, ctx.getUser(), "JOB_RUN", "job_run", Integer.toString(runId), message);
            }
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /**
     * Writes a row to error_log inside the given transaction. Jobs call
     * {@link #logErrorSeparately(String, String)} instead when the job transaction must stay usable.
     */
    static void logError(Tx tx, String source, String message) {
        tx.update("INSERT INTO error_log (error_id, source, message, created_at) VALUES (?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_error_log")), limit(source, 80), limit(message, 400), Clock.now()});
    }

    /**
     * Writes a row to error_log in its own transaction, so it survives a rollback of the caller's
     * transaction. A failure to write it is logged and swallowed (the job must go on).
     */
    static void logErrorSeparately(String source, String message) {
        Tx tx = null;
        try {
            tx = Db.begin();
            logError(tx, source, message);
            tx.commit();
        } catch (RuntimeException e) {
            Log.warn("could not write to error_log");
        } finally {
            if (tx != null) {
                tx.close();
            }
        }
    }

    /** A short, safe description of a failure: the business message for a PiException, the class name otherwise. */
    static String describe(RuntimeException e) {
        if (e instanceof PiException) {
            return ((PiException) e).getCode() + ": " + e.getMessage();
        }
        return "Unexpected " + e.getClass().getName();
    }

    static String limit(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
