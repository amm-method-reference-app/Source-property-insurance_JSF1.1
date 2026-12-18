package demo.pi.tests;

import java.util.List;

import demo.pi.core.Clock;
import demo.pi.core.Config;
import demo.pi.db.Db;

/**
 * Runs every test class in order and exits 0 only when all checks pass.
 *
 *   java -Dpi.config=config/pi.test.properties -cp ... demo.pi.tests.TestRunner [core]
 *
 * With the argument "core" only the database-free tests run. Database tests
 * refuse to start unless the configured datastore is the labelled local demo one.
 */
public final class TestRunner {
    private TestRunner() {
    }

    public static void main(String[] args) {
        boolean coreOnly = args.length > 0 && "core".equals(args[0]);
        TestBase t = new TestBase();
        int exit = 0;
        try {
            t.begin("CoreTest");
            CoreTest.run(t);
            if (!coreOnly) {
                Db.init(Config.fromSystem());
                t.begin("guard");
                t.requireDemoDb();
                t.begin("SecurityTest");
                SecurityTest.run(t);
                t.begin("CustomerPolicyTest");
                CustomerPolicyTest.run(t);
                t.begin("ClaimBillingTest");
                ClaimBillingTest.run(t);
                t.begin("JobDocumentTest");
                JobDocumentTest.run(t);
            }
        } catch (Throwable e) {
            System.out.println("ABORTED: " + e);
            e.printStackTrace(System.out);
            exit = 2;
        } finally {
            Clock.clearFixed();
        }
        List failures = t.failures();
        System.out.println();
        System.out.println("checks: " + t.checks() + ", failures: " + failures.size());
        for (int i = 0; i < failures.size(); i++) {
            System.out.println("  " + failures.get(i));
        }
        if (exit == 0 && !failures.isEmpty()) {
            exit = 1;
        }
        System.exit(exit);
    }
}
