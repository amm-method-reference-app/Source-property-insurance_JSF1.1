package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Validate;
import demo.pi.job.JobRunner;
import demo.pi.security.AuthService;
import demo.pi.service.AdminService;

/**
 * Administration: users, lookups, the audit log, job runs, the error log and
 * system information. Managed bean "adminBean".
 */
public class AdminBean extends BaseBean {
    private static final String[] LOOKUP_TYPES = {"CAUSE", "CONSTRUCTION", "FLOOD_ZONE", "PAY_METHOD", "COVERAGE", "TERM", "DEDUCTIBLE", "TASK_KIND", "STATE"};
    private static final String[] AUDIT_KEYS = {"user_name", "action_code", "entity_type", "outcome"};
    private static final String[] OUTCOMES = {Const.OK, Const.DENIED, Const.FAILED};

    // users
    private List users = new ArrayList();
    private Map userForm = new HashMap();
    private Map resetForm = new HashMap();
    private String username = "";

    // lookups
    private String lookupType = LOOKUP_TYPES[0];
    private List lookups = new ArrayList();
    private Map lookupForm = new HashMap();

    // audit
    private Map auditForm = new HashMap();
    private List auditRows = new ArrayList();
    private boolean auditSearched;

    // jobs and errors
    private List jobRuns = new ArrayList();
    private List errors = new ArrayList();
    private Map jobForm = new HashMap();
    private Map jobResult;

    // system
    private Map system;

    public AdminBean() {
        jobForm.put("job_name", Const.JOBS[0]);
        jobForm.put("as_of", today());
    }

    // ------------------------------------------------------------ loading, once per request

    public String getReadyUsers() {
        if (firstInRequest("users") && can(Const.P_ADMIN)) {
            try {
                users = nonNullList(AdminService.listUsers(ctx()));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    public String getReadyLookups() {
        if (firstInRequest("lookups")) {
            try {
                lookups = nonNullList(AdminService.listLookup(ctx(), lookupType));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    public String getReadyJobs() {
        if (firstInRequest("jobs") && can(Const.P_AUDIT_READ)) {
            try {
                jobRuns = nonNullList(AdminService.listJobRuns(ctx(), limit()));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    public String getReadyErrors() {
        if (firstInRequest("errors") && can(Const.P_AUDIT_READ)) {
            try {
                errors = nonNullList(AdminService.listErrors(ctx(), limit()));
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    public String getReadySystem() {
        if (firstInRequest("system") && can(Const.P_ADMIN)) {
            try {
                system = AdminService.systemInfo(ctx());
            } catch (RuntimeException e) {
                system = null;
                fail(e);
            }
        }
        return "";
    }

    // ------------------------------------------------------------ users

    public String createUser() {
        String pw = text(userForm.get("password"));
        userForm.put("password", "");
        if (!guard()) {
            return null;
        }
        try {
            Map in = new HashMap();
            in.put("username", text(userForm.get("username")));
            in.put("full_name", text(userForm.get("full_name")));
            in.put("role_code", text(userForm.get("role_code")));
            in.put("password", pw);
            AdminService.createUser(ctx(), in);
            userForm = new HashMap();
            info("User created.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String activate() {
        return setActive(true);
    }

    public String deactivate() {
        return setActive(false);
    }

    private String setActive(boolean active) {
        if (!guard()) {
            return null;
        }
        try {
            AdminService.setActive(ctx(), clickedUser(), active);
            info(active ? "User activated." : "User deactivated.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String unlock() {
        if (!guard()) {
            return null;
        }
        try {
            AdminService.unlock(ctx(), clickedUser());
            info("User unlocked.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String resetPassword() {
        String pw = text(resetForm.get("password"));
        String user = text(resetForm.get("username"));
        resetForm.put("password", "");
        if (!guard()) {
            return null;
        }
        try {
            AuthService.resetPassword(ctx(), Validate.username(user), pw);
            resetForm = new HashMap();
            info("Password reset for " + user + ".");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    private String clickedUser() {
        String clicked = param("user");
        if (clicked.length() > 0) {
            username = clicked;
        }
        return Validate.username(username);
    }

    // ------------------------------------------------------------ lookups

    public String showLookups() {
        return null;
    }

    public String saveLookup() {
        if (!guard()) {
            return null;
        }
        try {
            int sort = whole(text(lookupForm.get("sort_order")).length() == 0 ? "0" : text(lookupForm.get("sort_order")),
                    "Sort order", 0, 9999).intValue();
            AdminService.upsertLookup(ctx(), lookupType, text(lookupForm.get("code")),
                    text(lookupForm.get("label")), sort);
            lookupForm = new HashMap();
            info("Lookup value saved.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ audit

    public String searchAudit() {
        try {
            Map f = filter(auditForm, AUDIT_KEYS);
            String from = text(auditForm.get("from"));
            String to = text(auditForm.get("to"));
            if (from.length() > 0) {
                f.put("from", date(from, "From date"));
            }
            if (to.length() > 0) {
                f.put("to", date(to, "To date"));
            }
            auditRows = nonNullList(AdminService.listAudit(ctx(), f, limit()));
            auditSearched = true;
        } catch (RuntimeException e) {
            auditRows = new ArrayList();
            auditSearched = false;
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ jobs

    public String runJob() {
        if (!guard()) {
            return null;
        }
        try {
            String name = Validate.oneOf(text(jobForm.get("job_name")), "Job", Const.JOBS);
            jobResult = JobRunner.run(ctx(), name, date(text(jobForm.get("as_of")), "As-of date"));
            String status = text(jobResult.get("status"));
            if ("OK".equals(status)) {
                info("Job " + name + " finished: " + text(jobResult.get("rows_changed")) + " rows changed.");
            } else {
                Messages.errorText("Job " + name + " ended with status " + status + ". See the job run list.");
            }
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ getters and setters

    public List getLookupTypeItems() {
        return itemsOf(LOOKUP_TYPES, false);
    }

    public List getRoleItems() {
        return itemsOf(Const.ROLES, false);
    }

    public List getJobItems() {
        return itemsOf(Const.JOBS, false);
    }

    public List getOutcomeItems() {
        return itemsOf(OUTCOMES, true);
    }

    public List getUsers() {
        return users;
    }

    public Map getUserForm() {
        return userForm;
    }

    public Map getResetForm() {
        return resetForm;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username == null ? "" : username.trim();
    }

    public String getLookupType() {
        return lookupType;
    }

    public void setLookupType(String t) {
        lookupType = Validate.isOneOf(t, LOOKUP_TYPES) ? t : LOOKUP_TYPES[0];
    }

    public List getLookups() {
        return lookups;
    }

    public Map getLookupForm() {
        return lookupForm;
    }

    public Map getAuditForm() {
        return auditForm;
    }

    public List getAuditRows() {
        return auditRows;
    }

    public boolean isAuditSearched() {
        return auditSearched;
    }

    public List getJobRuns() {
        return jobRuns;
    }

    public List getErrors() {
        return errors;
    }

    public Map getJobForm() {
        return jobForm;
    }

    public Map getJobResult() {
        return jobResult;
    }

    /** Escaped property table for the system page. */
    public String getSystemHtml() {
        return system == null ? "" : Html.properties(system);
    }
}
