package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Validate;
import demo.pi.rating.RatingService;
import demo.pi.service.PolicyService;
import demo.pi.service.PropertyService;

/**
 * Policy search, the quote worksheet, and policy detail actions (bind,
 * endorse, cancel, reinstate, renew) plus the expiry run. Managed bean "policyBean".
 *
 * Mode: policy.faces?id=N shows a policy. policy.faces?customer=C&amp;property=P
 * opens the quote worksheet for that property (the policy id is cleared).
 */
public class PolicyBean extends BaseBean {
    private static final String[] SEARCH_KEYS = {"policy_no", "customer_no", "status_code"};
    private static final String[] ENDORSE_KEYS = {"limit_cents", "deductible_cents"};

    private Map searchForm = new HashMap();
    private List results = new ArrayList();
    private boolean searched;
    private Map expireForm = new HashMap();

    private String id = "";
    private Map detail;
    private List coverages = new ArrayList();
    private List events = new ArrayList();
    private Map endorseForm = new HashMap();
    private long editedFor;
    private Map cancelForm = new HashMap();
    private Map renewForm = new HashMap();

    private String customerId = "";
    private String propertyId = "";
    private Map property;
    private Map quoteForm = new HashMap();
    private Map rated;

    public PolicyBean() {
        String d = today();
        expireForm.put("as_of", d);
        cancelForm.put("cancel_on", d);
        renewForm.put("as_of", d);
        quoteForm.put("effective_on", d);
        quoteForm.put("term_months", "12");
    }

    // ------------------------------------------------------------ loading (once per request)

    /** Loads the policy or the property once per request. Returns "" so h:outputText prints nothing. */
    public String getReadyDetail() {
        if (!firstInRequest("detail")) {
            return "";
        }
        String p = param("id");
        String cu = param("customer");
        String pr = param("property");
        if (isGet() && p.length() == 0 && cu.length() == 0 && pr.length() == 0) {
            // A bare visit to the page: forget the last policy or worksheet.
            id = "";
            customerId = "";
            propertyId = "";
            rated = null;
        }
        if (p.length() > 0) {
            id = p;
        } else if (cu.length() > 0 || pr.length() > 0) {
            id = "";
        }
        if (cu.length() > 0) {
            customerId = cu;
        }
        if (pr.length() > 0) {
            propertyId = pr;
        }
        detail = null;
        coverages = new ArrayList();
        events = new ArrayList();
        property = null;
        if (id.length() > 0) {
            if (can(Const.P_POLICY_READ)) {
                loadDetail();
            }
        } else if (propertyId.length() > 0 && can(Const.P_CUSTOMER_READ)) {
            try {
                property = PropertyService.get(ctx(), Validate.id(propertyId, "Property"));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    private void loadDetail() {
        try {
            long pid = Validate.id(id, "Policy");
            Ctx c = ctx();
            detail = PolicyService.get(c, pid);
            coverages = PolicyService.coverages(c, pid);
            events = PolicyService.events(c, pid);
            if (editedFor != pid) {
                endorseForm = toForm(detail, ENDORSE_KEYS);
                editedFor = pid;
            }
        } catch (RuntimeException e) {
            detail = null;
            fail(e);
        }
    }

    // ------------------------------------------------------------ search and expiry run

    public String search() {
        try {
            results = PolicyService.search(ctx(), filter(searchForm, SEARCH_KEYS), limit());
            searched = true;
        } catch (RuntimeException e) {
            results = new ArrayList();
            searched = false;
            return fail(e);
        }
        return null;
    }

    public String expire() {
        if (!guard()) {
            return null;
        }
        try {
            int n = PolicyService.expireDue(ctx(), date(text(expireForm.get("as_of")), "As-of date"));
            info("Policies expired: " + n + ".");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ quote worksheet

    public String rate() {
        try {
            long pr = Validate.id(propertyId, "Property");
            long lim = money(text(quoteForm.get("limit_cents")), "Limit").longValue();
            long ded = moneyZero(text(quoteForm.get("deductible_cents")), "Deductible").longValue();
            int term = whole(text(quoteForm.get("term_months")), "Term", 6, 12).intValue();
            rated = RatingService.rate(ctx(), pr, lim, ded, term);
        } catch (RuntimeException e) {
            rated = null;
            return fail(e);
        }
        return null;
    }

    public String quote() {
        if (!guard()) {
            return null;
        }
        try {
            long cu = Validate.id(customerId, "Customer");
            long pr = Validate.id(propertyId, "Property");
            Map in = new HashMap();
            in.put("limit_cents", money(text(quoteForm.get("limit_cents")), "Limit"));
            in.put("deductible_cents", moneyZero(text(quoteForm.get("deductible_cents")), "Deductible"));
            in.put("term_months", whole(text(quoteForm.get("term_months")), "Term", 6, 12));
            in.put("effective_on", date(text(quoteForm.get("effective_on")), "Effective date"));
            long newId = PolicyService.quote(ctx(), cu, pr, in);
            id = String.valueOf(newId);
            rated = null;
            editedFor = 0;
            info("Quote saved. Read the status and any referral reasons below.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ policy actions

    public String bind() {
        if (!guard()) {
            return null;
        }
        try {
            PolicyService.bind(ctx(), Validate.id(id, "Policy"));
            editedFor = 0;
            info("Policy bound. The first invoice was created.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String endorse() {
        if (!guard()) {
            return null;
        }
        try {
            long pid = Validate.id(id, "Policy");
            Map in = new HashMap();
            in.put("limit_cents", money(text(endorseForm.get("limit_cents")), "Limit"));
            in.put("deductible_cents", moneyZero(text(endorseForm.get("deductible_cents")), "Deductible"));
            PolicyService.endorse(ctx(), pid, in);
            editedFor = 0;
            info("Endorsement recorded.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String cancel() {
        if (!guard()) {
            return null;
        }
        try {
            long pid = Validate.id(id, "Policy");
            PolicyService.cancel(ctx(), pid, date(text(cancelForm.get("cancel_on")), "Cancel date"),
                    text(cancelForm.get("reason")));
            editedFor = 0;
            info("Policy cancelled.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String reinstate() {
        if (!guard()) {
            return null;
        }
        try {
            PolicyService.reinstate(ctx(), Validate.id(id, "Policy"));
            editedFor = 0;
            info("Policy reinstated.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String renew() {
        if (!guard()) {
            return null;
        }
        try {
            long pid = Validate.id(id, "Policy");
            long newId = PolicyService.renew(ctx(), pid, date(text(renewForm.get("as_of")), "As-of date"));
            id = String.valueOf(newId);
            editedFor = 0;
            info("Renewal created. The new policy is shown.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ getters and setters

    public Map getSearchForm() {
        return searchForm;
    }

    public List getResults() {
        return results;
    }

    public boolean isSearched() {
        return searched;
    }

    public Map getExpireForm() {
        return expireForm;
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

    public List getCoverages() {
        return coverages;
    }

    public List getEvents() {
        return events;
    }

    public Map getEndorseForm() {
        return endorseForm;
    }

    public Map getCancelForm() {
        return cancelForm;
    }

    public Map getRenewForm() {
        return renewForm;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId == null ? "" : customerId.trim();
    }

    public String getPropertyId() {
        return propertyId;
    }

    public void setPropertyId(String propertyId) {
        this.propertyId = propertyId == null ? "" : propertyId.trim();
    }

    public Map getProperty() {
        return property;
    }

    public Map getQuoteForm() {
        return quoteForm;
    }

    public Map getRated() {
        return rated;
    }
}
