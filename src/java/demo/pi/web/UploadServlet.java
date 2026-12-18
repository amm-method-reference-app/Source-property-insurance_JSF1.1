package demo.pi.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.HashMap;
import java.util.Map;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.service.DocumentService;

/**
 * Document upload at /upload (POST, multipart/form-data). JSF 1.1 has no file
 * upload component, so this is a plain servlet with a small, bounded parser.
 *
 * Safety rules:
 * - the whole request body is capped (MAX_BODY) before and while it is read;
 * - the file bytes are capped (MAX_FILE, the same 512 KB as the service);
 * - the one-time form token must be valid;
 * - the client's file name is never used as a path: only the part after the
 *   last slash or backslash is passed on, and DocumentService generates its own
 *   stored name and checks the extension and content type;
 * - the permission (document.write) is enforced by DocumentService.
 */
public class UploadServlet extends HttpServlet {
    static final int MAX_FILE = 524288;
    static final int MAX_BODY = MAX_FILE + 16384;

    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        HttpSession session = req.getSession(false);
        SessionBean sb = session == null ? null : (SessionBean) session.getAttribute(SessionBean.NAME);
        Ctx ctx = sb == null ? null : sb.getCtx();
        if (ctx == null) {
            resp.sendRedirect(resp.encodeRedirectURL(req.getContextPath() + "/login.faces?reason=signin"));
            return;
        }
        String customerId = "";
        try {
            String type = req.getContentType();
            if (type == null || !type.toLowerCase().startsWith("multipart/form-data")) {
                throw PiException.validation("The upload form was not sent correctly.");
            }
            String boundary = boundaryOf(type);
            if (boundary.length() == 0 || boundary.length() > 200) {
                throw PiException.validation("The upload form was not sent correctly.");
            }
            if (req.getContentLength() > MAX_BODY) {
                throw PiException.limit("The file is too large. The limit is 512 KB.");
            }
            byte[] body = readBounded(req.getInputStream(), MAX_BODY);

            Map fields = new HashMap();
            Part file = parse(body, boundary, fields);

            customerId = text(fields.get("customer_id"));
            if (!sb.consumeToken(text(fields.get("token")))) {
                throw PiException.state("That form was already submitted.");
            }
            long cid = Validate.id(customerId, "Customer");
            String claimText = text(fields.get("claim_id"));
            long claimId = claimText.length() == 0 ? 0L : Validate.id(claimText, "Claim");
            if (file == null || file.data.length == 0) {
                throw PiException.validation("Choose a file to upload.");
            }
            long docId = DocumentService.upload(ctx, cid, claimId, baseName(file.fileName), file.contentType, file.data);
            sb.setFlash("Document uploaded (id " + docId + ").", false);
        } catch (PiException e) {
            if (PiException.SESSION.equals(e.getCode())) {
                resp.sendRedirect(resp.encodeRedirectURL(req.getContextPath() + "/login.faces?reason=signin"));
                return;
            }
            sb.setFlash(Messages.text(e), true);
        } catch (RuntimeException e) {
            Log.error("Upload failed", e);
            sb.setFlash("The upload failed. It has been logged.", true);
        }
        String back = req.getContextPath() + "/documents.faces";
        if (customerId.length() > 0 && isDigits(customerId)) {
            back += "?customer=" + customerId;
        }
        resp.sendRedirect(resp.encodeRedirectURL(back));
    }

    // ------------------------------------------------------------ parsing

    /** One uploaded file part. */
    static final class Part {
        String fileName = "";
        String contentType = "";
        byte[] data = new byte[0];
    }

    private static String boundaryOf(String contentType) {
        String lower = contentType.toLowerCase();
        int i = lower.indexOf("boundary=");
        if (i < 0) {
            return "";
        }
        String b = contentType.substring(i + 9).trim();
        int semi = b.indexOf(';');
        if (semi >= 0) {
            b = b.substring(0, semi).trim();
        }
        if (b.length() >= 2 && b.charAt(0) == '"' && b.charAt(b.length() - 1) == '"') {
            b = b.substring(1, b.length() - 1);
        }
        return b;
    }

    /** Reads at most max bytes; one more byte than max means too large. */
    static byte[] readBounded(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > max) {
                throw PiException.limit("The file is too large. The limit is 512 KB.");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /**
     * Splits a multipart body. Text fields go into the map (decoded as UTF-8,
     * each capped at 200 characters); the first part with a filename is
     * returned. Anything malformed throws VALIDATION.
     */
    static Part parse(byte[] body, String boundary, Map fields) {
        byte[] delim = latin1("--" + boundary);
        byte[] crlf2 = latin1("\r\n\r\n");
        byte[] nextDelim = latin1("\r\n--" + boundary);
        Part file = null;

        int pos = indexOf(body, delim, 0);
        if (pos < 0) {
            throw PiException.validation("The upload form was not sent correctly.");
        }
        int parts = 0;
        while (pos >= 0) {
            int after = pos + delim.length;
            if (after + 1 < body.length && body[after] == '-' && body[after + 1] == '-') {
                break;
            }
            if (after + 1 >= body.length || body[after] != '\r' || body[after + 1] != '\n') {
                throw PiException.validation("The upload form was not sent correctly.");
            }
            int headStart = after + 2;
            int headEnd = indexOf(body, crlf2, headStart - 2);
            if (headEnd < 0) {
                throw PiException.validation("The upload form was not sent correctly.");
            }
            String headers = latin1Text(body, headStart, Math.max(0, headEnd - headStart));
            int dataStart = headEnd + 4;
            int dataEnd = indexOf(body, nextDelim, dataStart);
            if (dataEnd < 0) {
                throw PiException.validation("The upload form was not sent correctly.");
            }
            if (++parts > 20) {
                throw PiException.validation("The upload form was not sent correctly.");
            }
            String name = headerParam(headers, "name");
            String fileName = headerParam(headers, "filename");
            int length = dataEnd - dataStart;
            if (headers.toLowerCase().indexOf("filename=") >= 0) {
                if (file == null && "file".equals(name)) {
                    Part p = new Part();
                    p.fileName = fileName;
                    p.contentType = headerValue(headers, "content-type").toLowerCase();
                    p.data = new byte[length];
                    System.arraycopy(body, dataStart, p.data, 0, length);
                    if (length > MAX_FILE) {
                        throw PiException.limit("The file is too large. The limit is 512 KB.");
                    }
                    file = p;
                }
            } else if (name.length() > 0 && length <= 1000) {
                try {
                    String v = new String(body, dataStart, length, "UTF-8");
                    fields.put(name, v.length() > 200 ? v.substring(0, 200) : v);
                } catch (UnsupportedEncodingException e) {
                    throw new IllegalStateException("UTF-8 is not available");
                }
            }
            pos = dataEnd + 2;
        }
        return file;
    }

    /** Value of name="..." inside the Content-Disposition header, "" when absent. */
    private static String headerParam(String headers, String key) {
        String lower = headers.toLowerCase();
        int from = 0;
        while (true) {
            int i = lower.indexOf(key + "=\"", from);
            if (i < 0) {
                return "";
            }
            // "name=" must not match inside "filename="
            boolean standalone = i == 0 || lower.charAt(i - 1) == ' ' || lower.charAt(i - 1) == ';';
            if (standalone) {
                int start = i + key.length() + 2;
                int end = headers.indexOf('"', start);
                return end < 0 ? "" : headers.substring(start, end);
            }
            from = i + 1;
        }
    }

    private static String headerValue(String headers, String header) {
        String lower = headers.toLowerCase();
        int i = lower.indexOf(header + ":");
        if (i < 0) {
            return "";
        }
        int end = headers.indexOf('\r', i);
        String v = end < 0 ? headers.substring(i + header.length() + 1) : headers.substring(i + header.length() + 1, end);
        int semi = v.indexOf(';');
        return (semi >= 0 ? v.substring(0, semi) : v).trim();
    }

    /** The part after the last slash or backslash. Never a path. */
    static String baseName(String fileName) {
        String f = fileName == null ? "" : fileName;
        int a = Math.max(f.lastIndexOf('/'), f.lastIndexOf('\\'));
        return (a >= 0 ? f.substring(a + 1) : f).trim();
    }

    static int indexOf(byte[] hay, byte[] needle, int from) {
        int max = hay.length - needle.length;
        for (int i = Math.max(0, from); i <= max; i++) {
            int j = 0;
            while (j < needle.length && hay[i + j] == needle[j]) {
                j++;
            }
            if (j == needle.length) {
                return i;
            }
        }
        return -1;
    }

    private static String latin1Text(byte[] b, int off, int len) {
        try {
            return new String(b, off, len, "ISO-8859-1");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("ISO-8859-1 is not available");
        }
    }

    private static byte[] latin1(String s) {
        try {
            return s.getBytes("ISO-8859-1");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("ISO-8859-1 is not available");
        }
    }

    private static String text(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    private static boolean isDigits(String s) {
        if (s.length() == 0 || s.length() > 12) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }
}
