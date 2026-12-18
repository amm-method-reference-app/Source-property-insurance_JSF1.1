package demo.pi.core;

/**
 * Names shared by every layer: permissions, roles, statuses and the role to
 * permission table that the seed writes into role_permission.
 */
public final class Const {
    private Const() {
    }

    // permissions
    public static final String P_CUSTOMER_READ = "customer.read";
    public static final String P_CUSTOMER_WRITE = "customer.write";
    public static final String P_POLICY_READ = "policy.read";
    public static final String P_POLICY_WRITE = "policy.write";
    public static final String P_UW_DECIDE = "underwriting.decide";
    public static final String P_CLAIM_READ = "claim.read";
    public static final String P_CLAIM_WRITE = "claim.write";
    public static final String P_CLAIM_RESERVE = "claim.reserve";
    public static final String P_CLAIM_PAY = "claim.pay";
    public static final String P_BILLING_READ = "billing.read";
    public static final String P_BILLING_WRITE = "billing.write";
    public static final String P_REFUND_APPROVE = "refund.approve";
    public static final String P_REINSURANCE = "reinsurance.manage";
    public static final String P_DOCUMENT_WRITE = "document.write";
    public static final String P_TASK_WRITE = "task.write";
    public static final String P_REPORT_READ = "report.read";
    public static final String P_ADMIN = "admin.manage";
    public static final String P_AUDIT_READ = "audit.read";
    public static final String P_JOB_RUN = "job.run";

    public static final String[] ALL_PERMISSIONS = {
        P_CUSTOMER_READ, P_CUSTOMER_WRITE, P_POLICY_READ, P_POLICY_WRITE, P_UW_DECIDE,
        P_CLAIM_READ, P_CLAIM_WRITE, P_CLAIM_RESERVE, P_CLAIM_PAY,
        P_BILLING_READ, P_BILLING_WRITE, P_REFUND_APPROVE, P_REINSURANCE,
        P_DOCUMENT_WRITE, P_TASK_WRITE, P_REPORT_READ, P_ADMIN, P_AUDIT_READ, P_JOB_RUN
    };

    // roles
    public static final String[] ROLES = {"Admin", "Underwriter", "Adjuster", "Billing", "CSR", "Manager", "ReadOnly"};

    /** Row per role in ROLES order: the permissions that role holds. Admin holds all. */
    public static final String[][] ROLE_PERMISSIONS = {
        ALL_PERMISSIONS,
        {P_CUSTOMER_READ, P_CUSTOMER_WRITE, P_POLICY_READ, P_POLICY_WRITE, P_UW_DECIDE, P_REPORT_READ, P_TASK_WRITE},
        {P_CUSTOMER_READ, P_POLICY_READ, P_CLAIM_READ, P_CLAIM_WRITE, P_CLAIM_RESERVE, P_CLAIM_PAY,
         P_DOCUMENT_WRITE, P_TASK_WRITE, P_REPORT_READ},
        {P_CUSTOMER_READ, P_POLICY_READ, P_BILLING_READ, P_BILLING_WRITE, P_REFUND_APPROVE, P_REPORT_READ, P_TASK_WRITE},
        {P_CUSTOMER_READ, P_CUSTOMER_WRITE, P_POLICY_READ, P_POLICY_WRITE, P_CLAIM_READ, P_DOCUMENT_WRITE, P_TASK_WRITE},
        {P_CUSTOMER_READ, P_POLICY_READ, P_CLAIM_READ, P_BILLING_READ, P_REINSURANCE, P_REPORT_READ,
         P_REFUND_APPROVE, P_AUDIT_READ, P_JOB_RUN},
        {P_CUSTOMER_READ, P_POLICY_READ, P_CLAIM_READ, P_BILLING_READ, P_REPORT_READ}
    };

    // statuses
    public static final String[] POLICY_STATUSES = {"QUOTED", "REFERRED", "DECLINED", "BOUND", "CANCELLED", "EXPIRED", "RENEWED"};
    public static final String[] CLAIM_STATUSES = {"OPEN", "INVESTIGATING", "APPROVED", "DENIED", "CLOSED"};
    public static final String[] INVOICE_STATUSES = {"OPEN", "PAID", "OVERDUE", "VOID"};
    public static final String[] CAUSES = {"FIRE", "WATER", "WIND", "THEFT", "LIABILITY", "OTHER"};
    public static final String[] CONSTRUCTIONS = {"FRAME", "MASONRY", "STEEL", "MIXED"};
    public static final String[] FLOOD_ZONES = {"A", "B", "C", "X"};
    public static final String[] COVERAGES = {"DWELLING", "CONTENTS", "LIABILITY", "LOSS_OF_USE"};
    public static final String[] PAY_METHODS = {"CHECK", "CARD", "CASH", "EFT"};

    // outcomes
    public static final String OK = "OK";
    public static final String DENIED = "DENIED";
    public static final String FAILED = "FAILED";

    // job names
    public static final String JOB_RENEWAL = "RENEWAL";
    public static final String JOB_EXPIRATION = "EXPIRATION";
    public static final String JOB_FRAUD = "FRAUD";
    public static final String JOB_PAYMENT = "PAYMENT";
    public static final String JOB_RESERVE = "RESERVE";
    public static final String[] JOBS = {JOB_RENEWAL, JOB_EXPIRATION, JOB_FRAUD, JOB_PAYMENT, JOB_RESERVE};

    /** The six configuration keys that every layer reads through Config. */
    public static final String CFG_SESSION_IDLE_MIN = "session.idleMinutes";
    public static final String CFG_LOCK_THRESHOLD = "lockout.failures";
    public static final String CFG_LOCK_MINUTES = "lockout.minutes";
    public static final String CFG_PW_ITERATIONS = "password.iterations";
    public static final String CFG_SEARCH_LIMIT = "search.limit";
    public static final String CFG_REFUND_APPROVAL_CENTS = "refund.approvalThresholdCents";
}
