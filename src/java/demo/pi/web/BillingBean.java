package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Validate;
import demo.pi.service.BillingService;

/**
 * Invoices and payments, refunds, payment plans and commissions.
 * Managed bean "billingBean".
 */
public class BillingBean extends BaseBean {
    private static final String[] SEARCH_KEYS = {"policy_no", "status_code"};
    private static final String[] REFUND_STATUSES = {"REQUESTED", "APPROVED", "REJECTED"};
    private static final String[] COMMISSION_STATUSES = {"ACCRUED", "PAID", "VOID"};

    private Map searchForm = new HashMap();
    private boolean overdueOnly;
    private List results = new ArrayList();
    private boolean searched;
    private Map planForm = new HashMap();

    private String id = "";
    private Map invoice;
    private List payments = new ArrayList();
    private Map payForm = new HashMap();

    private String refundStatus = "REQUESTED";
    private List refunds = new ArrayList();
    private Map refundForm = new HashMap();
    private String refundId = "";

    private String commissionStatus = "ACCRUED";
    private List commissions = new ArrayList();
    private String commissionId = "";

    public BillingBean() {
        payForm.put("method", "CHECK");
        planForm.put("installments", "4");
    }

    /** Loads the invoice once per request; returns "". */
    public String getReadyInvoice() {
        if (!firstInRequest("invoice")) {
            return "";
        }
        String p = param("id");
        if (p.length() > 0) {
            id = p;
        } else if (isGet()) {
            id = "";
        }
        invoice = null;
        payments = new ArrayList();
        if (id.length() == 0 || !can(Const.P_BILLING_READ)) {
            return "";
        }
        try {
            long iid = Validate.id(id, "Invoice");
            Ctx c = ctx();
            invoice = BillingService.getInvoice(c, iid);
            payments = nonNullList(BillingService.payments(c, iid));
        } catch (RuntimeException e) {
            invoice = null;
            fail(e);
        }
        return "";
    }

    /** Loads the refund list once per request; returns "". */
    public String getReadyRefunds() {
        if (firstInRequest("refunds") && can(Const.P_BILLING_READ)) {
            try {
                refunds = nonNullList(BillingService.listRefunds(ctx(), refundStatus));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    /** Loads the commission list once per request; returns "". */
    public String getReadyCommissions() {
        if (firstInRequest("commissions") && can(Const.P_BILLING_READ)) {
            try {
                commissions = nonNullList(BillingService.listCommissions(ctx(), commissionStatus));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    // ------------------------------------------------------------ invoices

    public String search() {
        try {
            Map f = filter(searchForm, SEARCH_KEYS);
            if (overdueOnly) {
                f.put("overdue_only", "Y");
            }
            results = BillingService.listInvoices(ctx(), f, limit());
            searched = true;
        } catch (RuntimeException e) {
            results = new ArrayList();
            searched = false;
            return fail(e);
        }
        return null;
    }

    public String recordPayment() {
        if (!guard()) {
            return null;
        }
        try {
            long cents = money(text(payForm.get("amount")), "Payment amount").longValue();
            String method = Validate.oneOf(text(payForm.get("method")), "Payment method", Const.PAY_METHODS);
            BillingService.recordPayment(ctx(), Validate.id(id, "Invoice"), cents, method,
                    text(payForm.get("reference")));
            payForm.put("amount", "");
            payForm.put("reference", "");
            info("Payment recorded.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String createPlan() {
        if (!guard()) {
            return null;
        }
        try {
            long pid = policyIdForNo(text(planForm.get("policy_no")));
            int n = whole(text(planForm.get("installments")), "Installments", 2, 12).intValue();
            int made = BillingService.createPaymentPlan(ctx(), pid, n);
            info("Payment plan created with " + made + " invoices.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ refunds

    public String showRefunds() {
        return null;
    }

    public String requestRefund() {
        if (!guard()) {
            return null;
        }
        try {
            long pid = policyIdForNo(text(refundForm.get("policy_no")));
            long cents = money(text(refundForm.get("amount")), "Refund amount").longValue();
            BillingService.requestRefund(ctx(), pid, cents, text(refundForm.get("reason")));
            refundForm = new HashMap();
            info("Refund requested.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String approveRefund() {
        return decideRefund(true);
    }

    public String rejectRefund() {
        return decideRefund(false);
    }

    private String decideRefund(boolean approve) {
        if (!guard()) {
            return null;
        }
        try {
            String clicked = param("rid");
            if (clicked.length() > 0) {
                refundId = clicked;
            }
            BillingService.decideRefund(ctx(), Validate.id(refundId, "Refund"), approve);
            info(approve ? "Refund approved." : "Refund rejected.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ commissions

    public String showCommissions() {
        return null;
    }

    public String payCommission() {
        if (!guard()) {
            return null;
        }
        try {
            String clicked = param("cid");
            if (clicked.length() > 0) {
                commissionId = clicked;
            }
            BillingService.payCommission(ctx(), Validate.id(commissionId, "Commission"));
            info("Commission marked paid.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ getters and setters

    public List getInvoiceStatusItems() {
        return itemsOf(Const.INVOICE_STATUSES, true);
    }

    public List getMethodItems() {
        return itemsOf(Const.PAY_METHODS, false);
    }

    public List getRefundStatusItems() {
        return itemsOf(REFUND_STATUSES, false);
    }

    public List getCommissionStatusItems() {
        return itemsOf(COMMISSION_STATUSES, false);
    }

    public Map getSearchForm() {
        return searchForm;
    }

    public boolean isOverdueOnly() {
        return overdueOnly;
    }

    public void setOverdueOnly(boolean overdueOnly) {
        this.overdueOnly = overdueOnly;
    }

    public List getResults() {
        return results;
    }

    public boolean isSearched() {
        return searched;
    }

    public Map getPlanForm() {
        return planForm;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id == null ? "" : id.trim();
    }

    public Map getInvoice() {
        return invoice;
    }

    public List getPayments() {
        return payments;
    }

    public Map getPayForm() {
        return payForm;
    }

    public String getRefundStatus() {
        return refundStatus;
    }

    public void setRefundStatus(String s) {
        refundStatus = s == null || s.trim().length() == 0 ? "REQUESTED" : s.trim();
    }

    public List getRefunds() {
        return refunds;
    }

    public Map getRefundForm() {
        return refundForm;
    }

    public String getRefundId() {
        return refundId;
    }

    public void setRefundId(String refundId) {
        this.refundId = refundId == null ? "" : refundId.trim();
    }

    public String getCommissionStatus() {
        return commissionStatus;
    }

    public void setCommissionStatus(String s) {
        commissionStatus = s == null || s.trim().length() == 0 ? "ACCRUED" : s.trim();
    }

    public List getCommissions() {
        return commissions;
    }

    public String getCommissionId() {
        return commissionId;
    }

    public void setCommissionId(String commissionId) {
        this.commissionId = commissionId == null ? "" : commissionId.trim();
    }
}
