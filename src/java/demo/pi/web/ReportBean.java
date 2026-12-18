package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.service.ReportService;

/**
 * Policy, claims, aging and operations reports. The result tables have dynamic
 * columns, so the page prints Html.table(...) (every value escaped there).
 * Managed bean "reportBean".
 */
public class ReportBean extends BaseBean {
    private Map policyForm = new HashMap();
    private Map claimForm = new HashMap();
    private Map agingForm = new HashMap();

    private List policyRows;
    private List claimRows;
    private List agingRows;
    private List opsRows;

    public ReportBean() {
        agingForm.put("as_of", today());
    }

    public String runPolicies() {
        try {
            policyRows = ReportService.policyReport(ctx(), policyFilter());
        } catch (RuntimeException e) {
            policyRows = null;
            return fail(e);
        }
        return null;
    }

    public String runClaims() {
        try {
            claimRows = ReportService.claimsReport(ctx(), claimFilter());
        } catch (RuntimeException e) {
            claimRows = null;
            return fail(e);
        }
        return null;
    }

    public String runAging() {
        try {
            agingRows = ReportService.billingAging(ctx(), date(text(agingForm.get("as_of")), "As-of date"));
        } catch (RuntimeException e) {
            agingRows = null;
            return fail(e);
        }
        return null;
    }

    public String runOperations() {
        try {
            opsRows = ReportService.operationsSummary(ctx());
        } catch (RuntimeException e) {
            opsRows = null;
            return fail(e);
        }
        return null;
    }

    private Map policyFilter() {
        Map f = filter(policyForm, new String[] {"status_code", "state_code"});
        String from = text(policyForm.get("effective_from"));
        String to = text(policyForm.get("effective_to"));
        if (from.length() > 0) {
            f.put("effective_from", date(from, "Effective from"));
        }
        if (to.length() > 0) {
            f.put("effective_to", date(to, "Effective to"));
        }
        return f;
    }

    private Map claimFilter() {
        Map f = filter(claimForm, new String[] {"status_code", "cause_code"});
        String from = text(claimForm.get("reported_from"));
        String to = text(claimForm.get("reported_to"));
        if (from.length() > 0) {
            f.put("reported_from", date(from, "Reported from"));
        }
        if (to.length() > 0) {
            f.put("reported_to", date(to, "Reported to"));
        }
        return f;
    }

    /** HTML for the result tables (escaped in Html). "" before the report has run. */
    public String getPolicyHtml() {
        return policyRows == null ? "" : Html.table(policyRows);
    }

    public String getClaimHtml() {
        return claimRows == null ? "" : Html.table(claimRows);
    }

    public String getAgingHtml() {
        return agingRows == null ? "" : Html.table(agingRows);
    }

    public String getOpsHtml() {
        return opsRows == null ? "" : Html.table(opsRows);
    }

    public boolean isPolicyRan() {
        return policyRows != null;
    }

    public boolean isClaimRan() {
        return claimRows != null;
    }

    public boolean isAgingRan() {
        return agingRows != null;
    }

    public boolean isOpsRan() {
        return opsRows != null;
    }

    public boolean isPolicyEmpty() {
        return policyRows != null && policyRows.isEmpty();
    }

    public boolean isClaimEmpty() {
        return claimRows != null && claimRows.isEmpty();
    }

    public boolean isAgingEmpty() {
        return agingRows != null && agingRows.isEmpty();
    }

    public boolean isOpsEmpty() {
        return opsRows != null && opsRows.isEmpty();
    }

    public boolean isCanExport() {
        return can(Const.P_REPORT_READ);
    }

    /** Query strings for the CSV links (values URL-encoded). */
    public String getPolicyExportQuery() {
        return query("policies", new String[] {"status_code", "state_code", "effective_from", "effective_to"}, policyForm);
    }

    public String getClaimExportQuery() {
        return query("claims", new String[] {"status_code", "cause_code", "reported_from", "reported_to"}, claimForm);
    }

    public String getAgingExportQuery() {
        return query("aging", new String[] {"as_of"}, agingForm);
    }

    private static String query(String report, String[] keys, Map form) {
        StringBuffer sb = new StringBuffer("report=").append(report);
        for (int i = 0; i < keys.length; i++) {
            String v = text(form.get(keys[i]));
            if (v.length() > 0) {
                sb.append('&').append(keys[i]).append('=').append(urlEncode(v));
            }
        }
        return sb.toString();
    }

    private static String urlEncode(String v) {
        try {
            return java.net.URLEncoder.encode(v, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    public List getPolicyStatusItems() {
        return itemsOf(Const.POLICY_STATUSES, true);
    }

    public List getClaimStatusItems() {
        return itemsOf(Const.CLAIM_STATUSES, true);
    }

    public List getCauseItems() {
        return itemsOf(Const.CAUSES, true);
    }

    public Map getPolicyForm() {
        return policyForm;
    }

    public Map getClaimForm() {
        return claimForm;
    }

    public Map getAgingForm() {
        return agingForm;
    }

    public List getEmptyList() {
        return new ArrayList();
    }
}
