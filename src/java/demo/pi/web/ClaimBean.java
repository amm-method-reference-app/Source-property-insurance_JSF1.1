package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Validate;
import demo.pi.service.ClaimService;

/**
 * Claim search, first notice of loss, and the claim detail page: assignment,
 * activity notes, reserves, status, payments, recoveries and fraud review.
 * Managed bean "claimBean".
 */
public class ClaimBean extends BaseBean {
    private static final String[] SEARCH_KEYS = {"claim_no", "policy_no", "status_code", "cause_code"};
    private static final String[] RESERVE_TYPES = {"INDEMNITY", "EXPENSE"};

    private Map searchForm = new HashMap();
    private List results = new ArrayList();
    private boolean searched;
    private Map fnolForm = new HashMap();

    private String id = "";
    private Map detail;
    private List reserves = new ArrayList();
    private List payments = new ArrayList();
    private List activities = new ArrayList();
    private List recoveries = new ArrayList();
    private List flags = new ArrayList();

    private Map assignForm = new HashMap();
    private Map noteForm = new HashMap();
    private Map reserveForm = new HashMap();
    private Map statusForm = new HashMap();
    private Map payForm = new HashMap();
    private Map recoverForm = new HashMap();
    private Map fraudForm = new HashMap();

    public ClaimBean() {
        fnolForm.put("loss_on", today());
        reserveForm.put("reserve_type", "INDEMNITY");
        statusForm.put("new_status", "INVESTIGATING");
        fraudForm.put("outcome", "CLEARED");
    }

    /** Loads the claim once per request; returns "". */
    public String getReadyDetail() {
        if (!firstInRequest("detail")) {
            return "";
        }
        String p = param("id");
        if (p.length() > 0) {
            id = p;
        } else if (isGet()) {
            id = "";
        }
        detail = null;
        reserves = new ArrayList();
        payments = new ArrayList();
        activities = new ArrayList();
        recoveries = new ArrayList();
        flags = new ArrayList();
        if (id.length() == 0 || !can(Const.P_CLAIM_READ)) {
            return "";
        }
        try {
            long cid = Validate.id(id, "Claim");
            Ctx c = ctx();
            detail = ClaimService.get(c, cid);
            reserves = nonNullList(ClaimService.reserves(c, cid));
            payments = nonNullList(ClaimService.payments(c, cid));
            activities = nonNullList(ClaimService.activities(c, cid));
            recoveries = nonNullList(ClaimService.recoveries(c, cid));
            flags = nonNullList(ClaimService.fraudFlags(c, cid));
        } catch (RuntimeException e) {
            detail = null;
            fail(e);
        }
        return "";
    }

    public String search() {
        try {
            results = ClaimService.search(ctx(), filter(searchForm, SEARCH_KEYS), limit());
            searched = true;
        } catch (RuntimeException e) {
            results = new ArrayList();
            searched = false;
            return fail(e);
        }
        return null;
    }

    public String fnol() {
        if (!guard()) {
            return null;
        }
        try {
            Map in = new HashMap();
            in.put("policy_id", new Long(policyIdForNo(text(fnolForm.get("policy_no")))));
            in.put("loss_on", date(text(fnolForm.get("loss_on")), "Loss date"));
            in.put("cause_code", text(fnolForm.get("cause_code")));
            in.put("description", text(fnolForm.get("description")));
            long newId = ClaimService.fnol(ctx(), in);
            id = String.valueOf(newId);
            fnolForm = new HashMap();
            fnolForm.put("loss_on", today());
            info("Claim recorded.");
            return "claim";
        } catch (RuntimeException e) {
            return fail(e);
        }
    }

    public String assign() {
        if (!guard()) {
            return null;
        }
        try {
            ClaimService.assign(ctx(), Validate.id(id, "Claim"), text(assignForm.get("assignee")));
            info("Claim assigned.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String addNote() {
        if (!guard()) {
            return null;
        }
        try {
            ClaimService.addActivity(ctx(), Validate.id(id, "Claim"), text(noteForm.get("note")));
            noteForm = new HashMap();
            info("Note added.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String setReserve() {
        if (!guard()) {
            return null;
        }
        try {
            String type = Validate.oneOf(text(reserveForm.get("reserve_type")), "Reserve type", RESERVE_TYPES);
            long cents = moneyZero(text(reserveForm.get("amount")), "Reserve amount").longValue();
            ClaimService.setReserve(ctx(), Validate.id(id, "Claim"), type, cents);
            reserveForm.put("amount", "");
            info("Reserve recorded.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String changeStatus() {
        if (!guard()) {
            return null;
        }
        try {
            String s = Validate.oneOf(text(statusForm.get("new_status")), "Status", Const.CLAIM_STATUSES);
            ClaimService.changeStatus(ctx(), Validate.id(id, "Claim"), s, text(statusForm.get("note")));
            statusForm.put("note", "");
            info("Status changed to " + s + ".");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String pay() {
        if (!guard()) {
            return null;
        }
        try {
            long cents = money(text(payForm.get("amount")), "Payment amount").longValue();
            ClaimService.pay(ctx(), Validate.id(id, "Claim"), cents, text(payForm.get("payee")),
                    text(payForm.get("check_ref")));
            payForm = new HashMap();
            info("Payment recorded.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String recover() {
        if (!guard()) {
            return null;
        }
        try {
            long cents = money(text(recoverForm.get("amount")), "Recovery amount").longValue();
            ClaimService.recover(ctx(), Validate.id(id, "Claim"), text(recoverForm.get("source")), cents);
            recoverForm = new HashMap();
            info("Recovery recorded.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String reviewFraud() {
        if (!guard()) {
            return null;
        }
        try {
            boolean cleared = "CLEARED".equals(text(fraudForm.get("outcome")));
            ClaimService.reviewFraud(ctx(), Validate.id(id, "Claim"), cleared, text(fraudForm.get("note")));
            fraudForm.put("note", "");
            info(cleared ? "Fraud flag cleared." : "Fraud confirmed.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    /** True when the fraud review form applies (claim.fraud_status is FLAGGED). */
    public boolean isFraudFlagged() {
        return detail != null && "FLAGGED".equals(text(detail.get("fraud_status")));
    }

    public List getStatusItems() {
        return itemsOf(Const.CLAIM_STATUSES, false);
    }

    public List getStatusFilterItems() {
        return itemsOf(Const.CLAIM_STATUSES, true);
    }

    public List getCauseItems() {
        return itemsOf(Const.CAUSES, false);
    }

    public List getCauseFilterItems() {
        return itemsOf(Const.CAUSES, true);
    }

    public List getReserveTypeItems() {
        return itemsOf(RESERVE_TYPES, false);
    }

    public Map getSearchForm() {
        return searchForm;
    }

    public List getResults() {
        return results;
    }

    public boolean isSearched() {
        return searched;
    }

    public Map getFnolForm() {
        return fnolForm;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id == null ? "" : id.trim();
    }

    public Map getDetail() {
        return detail;
    }

    public List getReserves() {
        return reserves;
    }

    public List getPayments() {
        return payments;
    }

    public List getActivities() {
        return activities;
    }

    public List getRecoveries() {
        return recoveries;
    }

    public List getFlags() {
        return flags;
    }

    public Map getAssignForm() {
        return assignForm;
    }

    public Map getNoteForm() {
        return noteForm;
    }

    public Map getReserveForm() {
        return reserveForm;
    }

    public Map getStatusForm() {
        return statusForm;
    }

    public Map getPayForm() {
        return payForm;
    }

    public Map getRecoverForm() {
        return recoverForm;
    }

    public Map getFraudForm() {
        return fraudForm;
    }
}
