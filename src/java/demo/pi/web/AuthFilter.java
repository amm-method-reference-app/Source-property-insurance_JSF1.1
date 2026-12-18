package demo.pi.web;

import java.io.IOException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/**
 * Guards every page and servlet. Mapped to *.faces, *.jsp, /export and /upload
 * (see web.xml), so static files such as the stylesheet are not filtered.
 * <ul>
 * <li>No signed-in user, or an idle session: redirect to login.faces.</li>
 * <li>A direct request for NAME.jsp is redirected to NAME.faces, because a JSF page
 *     rendered outside the FacesServlet would not work and must not be reachable.</li>
 * <li>Adds no-store and framing headers.</li>
 * </ul>
 * This is a convenience layer: every service call checks the permission itself.
 */
public class AuthFilter implements Filter {

    public void init(FilterConfig config) {
    }

    public void destroy() {
    }

    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest) || !(response instanceof HttpServletResponse)) {
            chain.doFilter(request, response);
            return;
        }
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;

        resp.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
        resp.setHeader("Pragma", "no-cache");
        resp.setDateHeader("Expires", 0L);
        resp.setHeader("X-Frame-Options", "DENY");
        resp.setHeader("X-Content-Type-Options", "nosniff");

        String path = req.getRequestURI().substring(req.getContextPath().length());
        int semi = path.indexOf(';');
        if (semi >= 0) {
            path = path.substring(0, semi);
        }

        if (path.endsWith(".jsp")) {
            String q = req.getQueryString();
            String target = req.getContextPath() + path.substring(0, path.length() - 4) + ".faces"
                    + (q == null ? "" : "?" + q);
            resp.sendRedirect(resp.encodeRedirectURL(target));
            return;
        }

        if ("/login.faces".equals(path)) {
            chain.doFilter(request, response);
            return;
        }

        HttpSession session = req.getSession(false);
        SessionBean sb = session == null ? null : (SessionBean) session.getAttribute(SessionBean.NAME);
        if (sb == null || !sb.isLoggedIn()) {
            redirectToLogin(req, resp, "signin");
            return;
        }
        if (sb.isIdleExpired()) {
            sb.end();
            session.invalidate();
            redirectToLogin(req, resp, "idle");
            return;
        }
        sb.touch();
        chain.doFilter(request, response);
    }

    private static void redirectToLogin(HttpServletRequest req, HttpServletResponse resp, String reason)
            throws IOException {
        resp.sendRedirect(resp.encodeRedirectURL(req.getContextPath() + "/login.faces?reason=" + reason));
    }
}
