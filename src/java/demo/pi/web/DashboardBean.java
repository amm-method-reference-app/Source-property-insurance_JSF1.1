package demo.pi.web;

import java.util.HashMap;
import java.util.Map;

import demo.pi.core.PiException;
import demo.pi.security.AuthService;
import demo.pi.service.AdminService;

/** Dashboard counts and the signed-in user's own password change. Managed bean "dashboardBean". */
public class DashboardBean extends BaseBean {
    private Map stats = new HashMap();
    private String oldPassword = "";
    private String newPassword = "";
    private String confirmPassword = "";

    /** Loads the counts once per request. Returns "" so h:outputText prints nothing. */
    public String getReadyDashboard() {
        if (firstInRequest("dashboard")) {
            try {
                stats = AdminService.dashboard(ctx());
            } catch (RuntimeException e) {
                fail(e);
            }
        }
        return "";
    }

    public Map getStats() {
        return stats;
    }

    public String getOldPassword() {
        return oldPassword;
    }

    public void setOldPassword(String v) {
        oldPassword = v == null ? "" : v;
    }

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(String v) {
        newPassword = v == null ? "" : v;
    }

    public String getConfirmPassword() {
        return confirmPassword;
    }

    public void setConfirmPassword(String v) {
        confirmPassword = v == null ? "" : v;
    }

    public String changePassword() {
        String oldP = oldPassword;
        String newP = newPassword;
        String confirm = confirmPassword;
        oldPassword = "";
        newPassword = "";
        confirmPassword = "";
        if (!guard()) {
            return null;
        }
        try {
            if (!newP.equals(confirm)) {
                throw PiException.validation("The new passwords do not match.");
            }
            AuthService.changePassword(ctx(), oldP, newP);
            info("Your password was changed.");
        } catch (PiException e) {
            // A wrong old password is reported as SESSION; keep the user signed in and show the text.
            if ("SESSION".equals(e.getCode())) {
                Messages.errorText("The current password is not correct.");
                return null;
            }
            return fail(e);
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }
}
