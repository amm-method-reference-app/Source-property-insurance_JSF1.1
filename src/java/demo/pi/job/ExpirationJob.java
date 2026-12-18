package demo.pi.job;

import java.util.Date;

import demo.pi.core.Ctx;
import demo.pi.db.Tx;
import demo.pi.service.PolicyService;

/**
 * BOUND policies whose expires_on is before asOf become EXPIRED (the work is done by
 * PolicyService.expireDueInTx so the rule lives in one place). Repeatable: expired policies
 * are no longer BOUND, so a second run on the same date changes nothing.
 */
public final class ExpirationJob {
    private ExpirationJob() {
    }

    /** Returns the number of policies expired. */
    public static int run(Tx tx, Ctx ctx, Date asOf) {
        return PolicyService.expireDueInTx(tx, ctx, asOf);
    }
}
