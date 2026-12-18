package demo.pi.tests;

import java.util.ArrayList;
import java.util.List;

import demo.pi.core.PiException;
import demo.pi.db.Db;
import demo.pi.db.Tx;

/**
 * Minimal test harness (no JUnit, so it compiles under Java 1.4 with nothing else).
 * Test classes expose: public static void run(TestBase t) throws Exception.
 */
public class TestBase {

    /** A block of code that is expected to throw. */
    public interface Action {
        void run() throws Exception;
    }

    private final List failures = new ArrayList();
    private int checks;
    private String current = "";

    public void begin(String name) {
        current = name;
        System.out.println("== " + name);
    }

    public void ok(boolean condition, String label) {
        checks++;
        if (!condition) {
            failures.add(current + ": " + label);
            System.out.println("  FAIL " + label);
        }
    }

    public void fail(String label) {
        ok(false, label);
    }

    public void same(Object expected, Object actual, String label) {
        boolean eq = expected == null ? actual == null : expected.equals(actual);
        ok(eq, label + " (expected " + expected + ", got " + actual + ")");
    }

    public void sameNum(long expected, long actual, String label) {
        ok(expected == actual, label + " (expected " + expected + ", got " + actual + ")");
    }

    /** Passes when the action throws a PiException with the given code. */
    public void expectCode(String code, Action action, String label) {
        checks++;
        try {
            action.run();
            failures.add(current + ": " + label + " (no exception, wanted " + code + ")");
            System.out.println("  FAIL " + label + " (no exception)");
        } catch (PiException e) {
            if (!code.equals(e.getCode())) {
                failures.add(current + ": " + label + " (wanted " + code + ", got " + e.getCode() + ")");
                System.out.println("  FAIL " + label + " (got " + e.getCode() + ")");
            }
        } catch (Exception e) {
            failures.add(current + ": " + label + " (unexpected " + e + ")");
            System.out.println("  FAIL " + label + " (unexpected " + e + ")");
        }
    }

    /** Database tests call this first; it throws unless the datastore is the labelled local demo one. */
    public void requireDemoDb() {
        Tx tx = Db.begin();
        try {
            Db.assertDemoDatastore(tx);
        } finally {
            tx.close();
        }
    }

    public int checks() {
        return checks;
    }

    public List failures() {
        return failures;
    }
}
