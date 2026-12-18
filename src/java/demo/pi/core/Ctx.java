package demo.pi.core;

/**
 * Who is acting. Built once per request from the web session, or by a test or
 * a job. Services never trust a role passed in by a page: they look up the
 * permissions of ctx.getRole() in role_permission.
 */
public final class Ctx {
    private final String user;
    private final String role;

    public Ctx(String user, String role) {
        if (user == null || user.length() == 0) {
            throw new IllegalArgumentException("user");
        }
        if (role == null || role.length() == 0) {
            throw new IllegalArgumentException("role");
        }
        this.user = user;
        this.role = role;
    }

    public String getUser() {
        return user;
    }

    public String getRole() {
        return role;
    }

    public String toString() {
        return user + "/" + role;
    }
}
