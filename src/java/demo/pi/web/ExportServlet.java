package demo.pi.web;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import demo.pi.core.Clock;
import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.service.DocumentService;
import demo.pi.service.ReportService;

/**
 * Downloads, GET only, at /export.
 * <ul>
 * <li>/export?report=policies|claims|aging plus the report's filters: CSV text.</li>
 * <li>/export?doc=ID: a stored document, always sent as an attachment.</li>
 * </ul>
 * The services check the permission; this servlet only needs a signed-in user.
 */
public class ExportServlet extends HttpServlet {
    private static final String[] REPORTS = {"policies", "claims", "aging"};
    private static final String[] TEXT_KEYS = {"status_code", "state_code", "cause_code"};
    private static final String[] DATE_KEYS = {"effective_from", "effective_to", "reported_from", "reported_to", "as_of"};
    private static final String[] DOWNLOAD_TYPES = {"application/pdf", "text/plain", "image/png", "image/jpeg"};

    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        Ctx ctx = signedInCtx(req);
        if (ctx == null) {
            resp.sendRedirect(resp.encodeRedirectURL(req.getContextPath() + "/login.faces?reason=signin"));
            return;
        }
        try {
            String doc = req.getParameter("doc");
            if (doc != null && doc.trim().length() > 0) {
                sendDocument(ctx, doc.trim(), resp);
            } else {
                sendReport(ctx, req, resp);
            }
        } catch (PiException e) {
            fail(resp, e);
        } catch (RuntimeException e) {
            Log.error("Export failed", e);
            plain(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "The export failed. It has been logged.");
        }
    }

    private void sendReport(Ctx ctx, HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = trim(req.getParameter("report"));
        if (!Validate.isOneOf(name, REPORTS)) {
            plain(resp, HttpServletResponse.SC_BAD_REQUEST, "Unknown report. Use policies, claims or aging.");
            return;
        }
        Map filter = new HashMap();
        for (int i = 0; i < TEXT_KEYS.length; i++) {
            String v = trim(req.getParameter(TEXT_KEYS[i]));
            if (v.length() > 0 && v.length() <= 20) {
                filter.put(TEXT_KEYS[i], v);
            }
        }
        for (int i = 0; i < DATE_KEYS.length; i++) {
            String v = trim(req.getParameter(DATE_KEYS[i]));
            if (v.length() > 0) {
                filter.put(DATE_KEYS[i], Clock.parseDate(v, DATE_KEYS[i]));
            }
        }
        String csv = ReportService.toCsv(ctx, name, filter);
        byte[] bytes = csv.getBytes("UTF-8");
        resp.setContentType("text/csv; charset=UTF-8");
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + name + ".csv\"");
        resp.setContentLength(bytes.length);
        OutputStream out = resp.getOutputStream();
        out.write(bytes);
        out.flush();
    }

    private void sendDocument(Ctx ctx, String idText, HttpServletResponse resp) throws IOException {
        long id = Validate.id(idText, "Document");
        Map meta = DocumentService.meta(ctx, id);
        byte[] data = DocumentService.read(ctx, id);
        String type = String.valueOf(meta.get("content_type")).toLowerCase();
        if (!Validate.isOneOf(type, DOWNLOAD_TYPES)) {
            type = "application/octet-stream";
        }
        resp.setContentType(type);
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + safeName(String.valueOf(meta.get("file_name"))) + "\"");
        resp.setContentLength(data.length);
        OutputStream out = resp.getOutputStream();
        out.write(data);
        out.flush();
    }

    /** Letters, digits, dot, dash and underscore only, so the header cannot be broken out of. */
    static String safeName(String name) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < name.length() && sb.length() < 100; i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_';
            sb.append(ok ? c : '_');
        }
        return sb.length() == 0 ? "download" : sb.toString();
    }

    private static Ctx signedInCtx(HttpServletRequest req) {
        HttpSession session = req.getSession(false);
        SessionBean sb = session == null ? null : (SessionBean) session.getAttribute(SessionBean.NAME);
        return sb == null ? null : sb.getCtx();
    }

    private static void fail(HttpServletResponse resp, PiException e) throws IOException {
        int status = HttpServletResponse.SC_BAD_REQUEST;
        if (PiException.DENIED.equals(e.getCode())) {
            status = HttpServletResponse.SC_FORBIDDEN;
        } else if (PiException.SESSION.equals(e.getCode())) {
            status = HttpServletResponse.SC_UNAUTHORIZED;
        } else if (PiException.NOT_FOUND.equals(e.getCode())) {
            status = HttpServletResponse.SC_NOT_FOUND;
        } else if (PiException.DB.equals(e.getCode())) {
            status = HttpServletResponse.SC_SERVICE_UNAVAILABLE;
        }
        plain(resp, status, Messages.text(e));
    }

    private static void plain(HttpServletResponse resp, int status, String text) throws IOException {
        resp.setStatus(status);
        resp.setContentType("text/plain; charset=UTF-8");
        byte[] b = text.getBytes("UTF-8");
        resp.setContentLength(b.length);
        resp.getOutputStream().write(b);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
