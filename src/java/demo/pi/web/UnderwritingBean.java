package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Validate;
import demo.pi.service.UnderwritingService;

/** Referral queue (decide) and postal-code moratoria. Managed bean "underwritingBean". */
public class UnderwritingBean extends BaseBean {
    private static final String[] REFERRAL_STATUSES = {"OPEN", "APPROVED", "DECLINED"};

    private String statusFilter = "OPEN";
    private List referrals = new ArrayList();
    private List moratoria = new ArrayList();
    private Map note = new HashMap();
    private Map moratoriumForm = new HashMap();

    /** The row the user clicked (set by f:param on the decision buttons). */
    private String referralId = "";

    /** Loads the queue and the moratoria once per request; returns "". */
    public String getReadyQueue() {
        if (!firstInRequest("queue")) {
            return "";
        }
        try {
            if (can(Const.P_UW_DECIDE)) {
                referrals = nonNullList(UnderwritingService.listReferrals(ctx(), statusFilter));
            }
            if (can(Const.P_POLICY_READ)) {
                moratoria = nonNullList(UnderwritingService.listMoratoria(ctx()));
            }
        } catch (RuntimeException e) {
            fail(e);
        }
        return "";
    }

    public String refresh() {
        return null;
    }

    public String approve() {
        return decide(true);
    }

    public String decline() {
        return decide(false);
    }

    private String decide(boolean approve) {
        if (!guard()) {
            return null;
        }
        try {
            String clicked = param("rid");
            if (clicked.length() > 0) {
                referralId = clicked;
            }
            long rid = Validate.id(referralId, "Referral");
            String n = text(note.get("text"));
            UnderwritingService.decideReferral(ctx(), rid, approve, n);
            note.remove("text");
            info(approve ? "Referral approved. The policy is back to QUOTED." : "Referral declined. The policy is DECLINED.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String addMoratorium() {
        if (!guard()) {
            return null;
        }
        try {
            String postal = Validate.postal(text(moratoriumForm.get("postal_code")));
            String reason = Validate.required(text(moratoriumForm.get("reason")), "Reason", 200);
            UnderwritingService.addMoratorium(ctx(), postal, reason,
                    date(text(moratoriumForm.get("start_on")), "Start date"),
                    date(text(moratoriumForm.get("end_on")), "End date"));
            moratoriumForm = new HashMap();
            info("Moratorium added.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public List getStatusItems() {
        return itemsOf(REFERRAL_STATUSES, false);
    }

    public String getStatusFilter() {
        return statusFilter;
    }

    public void setStatusFilter(String statusFilter) {
        this.statusFilter = statusFilter == null || statusFilter.trim().length() == 0 ? "OPEN" : statusFilter.trim();
    }

    public List getReferrals() {
        return referrals;
    }

    public List getMoratoria() {
        return moratoria;
    }

    public Map getNote() {
        return note;
    }

    public Map getMoratoriumForm() {
        return moratoriumForm;
    }

    public String getReferralId() {
        return referralId;
    }

    public void setReferralId(String referralId) {
        this.referralId = referralId == null ? "" : referralId.trim();
    }
}
