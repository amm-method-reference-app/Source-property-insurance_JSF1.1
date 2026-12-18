package demo.pi.job;

import java.util.Date;

import demo.pi.core.Ctx;
import demo.pi.db.Tx;
import demo.pi.service.BillingService;

/**
 * OPEN invoices past their due date with a balance become OVERDUE, and a collection task is
 * created for each (both done by BillingService.markOverdueInTx). Repeatable: an OVERDUE invoice
 * is not selected again.
 */
public final class PaymentJob {
    private PaymentJob() {
    }

    /** Returns the number of invoices marked overdue. */
    public static int run(Tx tx, Ctx ctx, Date asOf) {
        return BillingService.markOverdueInTx(tx, asOf);
    }
}
