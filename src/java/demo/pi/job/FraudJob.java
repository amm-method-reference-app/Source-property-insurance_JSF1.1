package demo.pi.job;

import java.util.Date;

import demo.pi.core.Ctx;
import demo.pi.db.Tx;
import demo.pi.service.FraudService;

/**
 * Re-evaluates open claims for fraud indicators through FraudService.reviewAllInTx.
 * The asOf date is not used (the rules look at the stored claim and policy dates).
 */
public final class FraudJob {
    private FraudJob() {
    }

    /** Returns the number of claims whose fraud result was written or changed (as counted by FraudService). */
    public static int run(Tx tx, Ctx ctx, Date asOf) {
        return FraudService.reviewAllInTx(tx, ctx);
    }
}
