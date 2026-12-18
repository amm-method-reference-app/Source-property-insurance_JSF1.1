package demo.pi.job;

import java.util.Date;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;

import demo.pi.core.Clock;
import demo.pi.core.Config;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;

/**
 * Command line entry point for the batch jobs. The configuration file comes from -Dpi.config=...
 *
 *   job NAME [yyyy-mm-dd]   run one job (RENEWAL, EXPIRATION, FRAUD, PAYMENT, RESERVE) once; exit 0 on OK, 1 on FAILED
 *   schedule                run all five jobs every scheduler.intervalMinutes (default 60) until Ctrl+C
 *
 * The job user is job.user (default "batch"). It must exist in app_user and be active; its role
 * is the role stored there. There are no credentials here: the job runs as a named user, and the
 * database connection settings come from the configuration file.
 */
public final class JobMain {
    private JobMain() {
    }

    public static void main(String[] args) {
        int code = 1;
        try {
            code = execute(args);
        } catch (PiException e) {
            System.err.println("Error: " + e.getMessage());
        } catch (RuntimeException e) {
            Log.error("job main failed", e);
            System.err.println("Error: the job program failed unexpectedly. See the log.");
        }
        System.exit(code);
    }

    private static int execute(String[] args) {
        if (args == null || args.length == 0) {
            usage();
            return 1;
        }
        String cmd = args[0];
        if ("job".equals(cmd)) {
            if (args.length < 2 || args.length > 3) {
                usage();
                return 1;
            }
            String name = args[1].trim().toUpperCase();
            if (!Validate.isOneOf(name, Const.JOBS)) {
                System.err.println("Unknown job " + args[1] + ". Use RENEWAL, EXPIRATION, FRAUD, PAYMENT or RESERVE.");
                return 1;
            }
            Date asOf = args.length == 3 ? Clock.parseDate(args[2], "Date") : Clock.now();
            Ctx ctx = jobUser();
            Map r = JobRunner.run(ctx, name, asOf);
            System.out.println(name + ": " + r.get("status") + ", " + r.get("rows_changed") + " row(s), " + r.get("message"));
            return Const.OK.equals(r.get("status")) ? 0 : 1;
        }
        if ("schedule".equals(cmd)) {
            if (args.length != 1) {
                usage();
                return 1;
            }
            return schedule();
        }
        usage();
        return 1;
    }

    private static void usage() {
        System.err.println("Usage: JobMain job <RENEWAL|EXPIRATION|FRAUD|PAYMENT|RESERVE> [yyyy-mm-dd]");
        System.err.println("       JobMain schedule");
        System.err.println("Start the JVM with -Dpi.config=<path to pi.properties>.");
    }

    /** Looks up job.user in app_user; refuses a missing or inactive user. */
    private static Ctx jobUser() {
        Config cfg = Db.config();
        String user = cfg.getString("job.user", "batch");
        if (user.length() == 0) {
            user = "batch";
        }
        Tx tx = Db.begin();
        try {
            Map row = tx.queryOne("SELECT username, role_code, active_flag FROM app_user WHERE username = ?",
                    new Object[] {user});
            if (row == null) {
                throw PiException.state("The job user does not exist in app_user (job.user). The job will not start.");
            }
            if (!"Y".equals(Row.str(row, "active_flag"))) {
                throw PiException.state("The job user is not active. The job will not start.");
            }
            return new Ctx(Row.str(row, "username"), Row.str(row, "role_code"));
        } finally {
            tx.close();
        }
    }

    private static int schedule() {
        final Ctx ctx = jobUser();
        int minutes = Db.config().getInt("scheduler.intervalMinutes", 60);
        if (minutes < 1) {
            minutes = 60;
        }
        final Timer timer = new Timer(false);
        TimerTask task = new TimerTask() {
            public void run() {
                runAll(ctx);
            }
        };
        long period = (long) minutes * 60000L;
        timer.schedule(task, 0L, period);
        Runtime.getRuntime().addShutdownHook(new Thread() {
            public void run() {
                timer.cancel();
                System.out.println("Scheduler stopped.");
            }
        });
        System.out.println("Scheduler started; every " + minutes + " minute(s). Press Ctrl+C to stop.");
        // The non-daemon timer thread keeps the JVM alive; main waits so that System.exit is not reached.
        synchronized (JobMain.class) {
            try {
                while (true) {
                    JobMain.class.wait();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return 0;
    }

    private static void runAll(Ctx ctx) {
        Date asOf = Clock.now();
        for (int i = 0; i < Const.JOBS.length; i++) {
            try {
                Map r = JobRunner.run(ctx, Const.JOBS[i], asOf);
                System.out.println(Clock.formatStamp(Clock.now()) + " " + Const.JOBS[i] + ": " + r.get("status") + ", "
                        + r.get("rows_changed") + " row(s)");
            } catch (RuntimeException e) {
                // One job failing to start (for example a database outage) must not stop the schedule.
                Log.error("scheduled job " + Const.JOBS[i] + " could not run", e);
            }
        }
    }
}
