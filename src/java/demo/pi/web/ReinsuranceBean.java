package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Validate;
import demo.pi.service.ReinsuranceService;

/** Treaties, ceding bound policies, and cession lists. Managed bean "reinsuranceBean". */
public class ReinsuranceBean extends BaseBean {
    private Map treatyForm = new HashMap();
    private List treaties = new ArrayList();
    private List cessions = new ArrayList();
    private String treatyId = "";

    public ReinsuranceBean() {
        treatyForm.put("effective_on", today());
    }

    /** Loads treaties (and the chosen treaty's cessions) once per request; returns "". */
    public String getReadyTreaties() {
        if (!firstInRequest("treaties")) {
            return "";
        }
        String p = param("tid");
        if (p.length() > 0) {
            treatyId = p;
        } else if (isGet()) {
            treatyId = "";
        }
        cessions = new ArrayList();
        if (!can(Const.P_REINSURANCE)) {
            return "";
        }
        try {
            treaties = nonNullList(ReinsuranceService.listTreaties(ctx()));
            if (treatyId.length() > 0) {
                cessions = nonNullList(ReinsuranceService.listCessions(ctx(), Validate.id(treatyId, "Treaty")));
            }
        } catch (RuntimeException e) {
            fail(e);
        }
        return "";
    }

    public String createTreaty() {
        if (!guard()) {
            return null;
        }
        try {
            Map in = new HashMap();
            in.put("treaty_code", text(treatyForm.get("treaty_code")));
            in.put("name", text(treatyForm.get("name")));
            in.put("retention_cents", moneyZero(text(treatyForm.get("retention")), "Retention"));
            in.put("limit_cents", money(text(treatyForm.get("limit")), "Treaty limit"));
            in.put("share_bp", whole(text(treatyForm.get("share_bp")), "Share (basis points)", 1, 10000));
            in.put("effective_on", date(text(treatyForm.get("effective_on")), "Effective date"));
            ReinsuranceService.createTreaty(ctx(), in);
            treatyForm = new HashMap();
            treatyForm.put("effective_on", today());
            info("Treaty created.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String cede() {
        if (!guard()) {
            return null;
        }
        try {
            String clicked = param("tid");
            if (clicked.length() > 0) {
                treatyId = clicked;
            }
            int n = ReinsuranceService.cedeBoundPolicies(ctx(), Validate.id(treatyId, "Treaty"));
            info("Policies ceded: " + n + ".");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public Map getTreatyForm() {
        return treatyForm;
    }

    public List getTreaties() {
        return treaties;
    }

    public List getCessions() {
        return cessions;
    }

    public String getTreatyId() {
        return treatyId;
    }

    public void setTreatyId(String treatyId) {
        this.treatyId = treatyId == null ? "" : treatyId.trim();
    }
}
