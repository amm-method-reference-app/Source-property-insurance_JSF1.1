package demo.pi.service;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Hex;
import demo.pi.core.Log;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Documents (files kept outside the database, metadata and SHA-256 inside it) and
 * letters rendered from templates.
 *
 * File handling rules:
 *  - the client file name is never used in a path; the stored name is generated
 *    from the document id, random hex and a fixed extension chosen from the content type;
 *  - content type and extension are checked against allow-lists and must agree;
 *  - the size is capped at MAX_BYTES;
 *  - the file is written first, then the row; the file is deleted if the row or the commit fails;
 *  - read recomputes the SHA-256 and the size and throws STATE on any difference.
 */
public final class DocumentService {
    public static final int MAX_BYTES = 524288;

    private static final String[] TYPES = {"application/pdf", "text/plain", "image/png", "image/jpeg"};
    /** Allowed extensions (lower case, no dot) and the content type each one belongs to. */
    private static final String[] EXTENSIONS = {"pdf", "txt", "png", "jpg", "jpeg"};
    private static final String[] EXTENSION_TYPES = {"application/pdf", "text/plain", "image/png", "image/jpeg", "image/jpeg"};
    /** Fixed extension used in the stored name, by content type (same order as TYPES). */
    private static final String[] STORED_EXTENSIONS = {".pdf", ".txt", ".png", ".jpg"};

    private static final String[] PLACEHOLDERS = {"{customer_name}", "{customer_no}", "{policy_no}", "{today}"};

    private static final SecureRandom RANDOM = new SecureRandom();

    private DocumentService() {
    }

    // ------------------------------------------------------------------ documents

    /** claimId 0 means the document is not tied to a claim. Returns the document id. */
    public static long upload(Ctx ctx, long customerId, long claimId, String fileName, String contentType, byte[] data) {
        Tx tx = Db.begin();
        File written = null;
        try {
            Authz.require(tx, ctx, Const.P_DOCUMENT_WRITE);

            int custId = toInt(customerId, "Customer");
            if (claimId < 0) {
                throw PiException.validation("Claim is not valid.");
            }
            String name = cleanFileName(fileName);
            String type = cleanContentType(contentType);
            checkExtensionMatchesType(name, type);
            if (data == null || data.length == 0) {
                throw PiException.validation("The file is empty.");
            }
            if (data.length > MAX_BYTES) {
                throw PiException.limit("The file is larger than " + MAX_BYTES + " bytes.");
            }
            File dir = docDir();

            if (tx.queryOne("SELECT customer_id FROM customer WHERE customer_id = ?",
                    new Object[] {new Integer(custId)}) == null) {
                throw PiException.notFound("Customer");
            }
            Object claimParam = Db.NULL_INTEGER;
            if (claimId > 0) {
                int clId = toInt(claimId, "Claim");
                if (tx.queryOne("SELECT c.claim_id FROM claim c, policy p WHERE c.claim_id = ? "
                        + "AND c.policy_id = p.policy_id AND p.customer_id = ?",
                        new Object[] {new Integer(clId), new Integer(custId)}) == null) {
                    throw PiException.validation("That claim does not belong to the customer.");
                }
                claimParam = new Integer(clId);
            }

            String hash = sha256(data);
            int id = tx.nextId("seq_document");
            String stored = storedName(id, type);

            written = writeNew(dir, stored, data);

            tx.update("INSERT INTO document (document_id, customer_id, claim_id, file_name, content_type, size_bytes, "
                    + "sha256_hex, stored_name, uploaded_by, uploaded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), new Integer(custId), claimParam, name, type,
                        new Integer(data.length), hash, stored, ctx.getUser(), Clock.now()});
            Audit.ok(tx, ctx.getUser(), "DOCUMENT_UPLOAD", "document", Integer.toString(id),
                    "customer " + custId + ", " + data.length + " bytes, " + name);
            tx.commit();
            written = null; // committed: the file stays
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            if (written != null && !written.delete()) {
                Log.warn("an orphan document file could not be removed");
            }
            tx.close();
        }
    }

    public static List listFor(Ctx ctx, long customerId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            int custId = toInt(customerId, "Customer");
            return tx.query("SELECT document_id, customer_id, claim_id, file_name, content_type, size_bytes, sha256_hex, "
                    + "uploaded_by, uploaded_at FROM document WHERE customer_id = ? ORDER BY document_id DESC",
                    new Object[] {new Integer(custId)}, searchLimit());
        } finally {
            tx.close();
        }
    }

    /** The file bytes, after the hash and size have been checked against the stored values. */
    public static byte[] read(Ctx ctx, long documentId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            Map doc = tx.queryOne("SELECT document_id, size_bytes, sha256_hex, stored_name FROM document WHERE document_id = ?",
                    new Object[] {new Integer(toInt(documentId, "Document"))});
            if (doc == null) {
                throw PiException.notFound("Document");
            }
            String stored = Row.str(doc, "stored_name");
            if (!isGeneratedName(stored)) {
                throw PiException.state("The stored document record is not valid.");
            }
            File f = new File(docDir(), stored);
            byte[] data = readFile(f);
            if (data.length != Row.integer(doc, "size_bytes")
                    || !Row.str(doc, "sha256_hex").equals(sha256(data))) {
                Log.warn("document " + documentId + " failed its integrity check");
                throw PiException.state("The stored document has changed since it was uploaded and cannot be opened.");
            }
            return data;
        } finally {
            tx.close();
        }
    }

    /** Keys: document_id, customer_id, claim_id, file_name, content_type, size_bytes, sha256_hex, uploaded_by, uploaded_at. */
    public static Map meta(Ctx ctx, long documentId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            Map doc = tx.queryOne("SELECT document_id, customer_id, claim_id, file_name, content_type, size_bytes, "
                    + "sha256_hex, uploaded_by, uploaded_at FROM document WHERE document_id = ?",
                    new Object[] {new Integer(toInt(documentId, "Document"))});
            if (doc == null) {
                throw PiException.notFound("Document");
            }
            return doc;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ letters

    public static List listTemplates(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            return tx.query("SELECT template_code, title, body FROM letter_template ORDER BY template_code",
                    new Object[0], searchLimit());
        } finally {
            tx.close();
        }
    }

    /** Renders the template for the customer, stores the text and returns the correspondence id. */
    public static long renderLetter(Ctx ctx, long customerId, String templateCode) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_DOCUMENT_WRITE);
            int custId = toInt(customerId, "Customer");
            String code = Validate.required(templateCode, "Template", 30);

            Map tpl = tx.queryOne("SELECT template_code, body FROM letter_template WHERE template_code = ?",
                    new Object[] {code});
            if (tpl == null) {
                throw PiException.notFound("Letter template");
            }
            Map cust = tx.queryOne("SELECT customer_no, first_name, last_name FROM customer WHERE customer_id = ?",
                    new Object[] {new Integer(custId)});
            if (cust == null) {
                throw PiException.notFound("Customer");
            }
            Map pol = tx.queryOne("SELECT policy_no FROM policy WHERE customer_id = ? AND status_code = ? "
                    + "ORDER BY policy_id DESC", new Object[] {new Integer(custId), "BOUND"});
            String policyNo = pol == null ? "none" : Row.str(pol, "policy_no");

            String[] values = {
                Row.str(cust, "first_name") + " " + Row.str(cust, "last_name"),
                Row.str(cust, "customer_no"),
                policyNo,
                Clock.formatDate(Clock.now())
            };
            String text = render(Row.str(tpl, "body"), PLACEHOLDERS, values);
            if (text.length() > 2000) {
                throw PiException.limit("The rendered letter is longer than 2000 characters.");
            }

            int id = tx.nextId("seq_correspondence");
            tx.update("INSERT INTO correspondence (corr_id, customer_id, template_code, rendered_text, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), new Integer(custId), code, text, Clock.now(), ctx.getUser()});
            Audit.ok(tx, ctx.getUser(), "LETTER_RENDER", "correspondence", Integer.toString(id),
                    "customer " + custId + ", template " + code);
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List listCorrespondence(Ctx ctx, long customerId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            int custId = toInt(customerId, "Customer");
            return tx.query("SELECT corr_id, customer_id, template_code, rendered_text, created_at, created_by "
                    + "FROM correspondence WHERE customer_id = ? ORDER BY corr_id DESC",
                    new Object[] {new Integer(custId)}, searchLimit());
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ helpers (private)

    /**
     * Single-pass placeholder substitution: text that came from a value (for example a
     * customer name that contains "{today}") is never expanded a second time.
     */
    private static String render(String body, String[] names, String[] values) {
        StringBuffer sb = new StringBuffer(body.length() + 64);
        int i = 0;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (c == '{') {
                boolean hit = false;
                for (int k = 0; k < names.length; k++) {
                    if (body.startsWith(names[k], i)) {
                        sb.append(values[k]);
                        i += names[k].length();
                        hit = true;
                        break;
                    }
                }
                if (hit) {
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static int toInt(long id, String label) {
        if (id < 1 || id > Integer.MAX_VALUE) {
            throw PiException.validation(label + " is not valid.");
        }
        return (int) id;
    }

    private static int searchLimit() {
        int n = Db.config().getInt("search.limit", 200);
        if (n < 1) {
            n = 200;
        }
        if (n > 5000) {
            n = 5000;
        }
        return n;
    }

    /** Validates the display name. It is only ever stored as text, never used to build a path. */
    private static String cleanFileName(String raw) {
        String n = Validate.required(raw, "File name", 120);
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c < 32 || c == 127 || c == '/' || c == '\\' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                throw PiException.validation("The file name contains characters that are not allowed.");
            }
        }
        if (n.indexOf("..") >= 0) {
            throw PiException.validation("The file name must not contain '..'.");
        }
        int dot = n.lastIndexOf('.');
        if (dot < 1 || dot == n.length() - 1) {
            throw PiException.validation("The file name needs a name and an extension.");
        }
        return n;
    }

    private static String cleanContentType(String raw) {
        String t = raw == null ? "" : raw.trim().toLowerCase(Locale.ENGLISH);
        if (!Validate.isOneOf(t, TYPES)) {
            throw PiException.validation("That content type is not allowed. Use PDF, plain text, PNG or JPEG.");
        }
        return t;
    }

    private static void checkExtensionMatchesType(String fileName, String contentType) {
        String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ENGLISH);
        for (int i = 0; i < EXTENSIONS.length; i++) {
            if (EXTENSIONS[i].equals(ext)) {
                if (EXTENSION_TYPES[i].equals(contentType)) {
                    return;
                }
                throw PiException.validation("The file extension does not match the content type.");
            }
        }
        throw PiException.validation("That file extension is not allowed. Use .pdf, .txt, .png, .jpg or .jpeg.");
    }

    /** d + id + "-" + 16 random hex characters + a fixed extension: at most 40 characters. */
    private static String storedName(int id, String contentType) {
        String ext = ".bin";
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i].equals(contentType)) {
                ext = STORED_EXTENSIONS[i];
            }
        }
        byte[] rnd = new byte[8];
        RANDOM.nextBytes(rnd);
        return "d" + id + "-" + Hex.toHex(rnd) + ext;
    }

    /** True for names this class generates; guards against a tampered stored_name column. */
    private static boolean isGeneratedName(String s) {
        if (s == null || s.length() < 3 || s.length() > 80) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean okChar = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.';
            if (!okChar) {
                return false;
            }
        }
        return s.indexOf("..") < 0 && s.charAt(0) == 'd';
    }

    private static File docDir() {
        String d = Db.config().getString("storage.docDir", "");
        if (d.length() == 0) {
            throw PiException.state("Document storage is not configured (storage.docDir).");
        }
        File f = new File(d);
        if (!f.isDirectory()) {
            throw PiException.state("The document storage folder does not exist.");
        }
        return f;
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return Hex.toHex(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new PiException(PiException.DB, "SHA-256 is not available in this Java runtime.", e);
        }
    }

    /** Creates a new file (never overwrites). Removes a partial file when writing fails. */
    private static File writeNew(File dir, String storedName, byte[] data) {
        File f = new File(dir, storedName);
        if (f.exists()) {
            throw PiException.conflict("A stored file with that name already exists.");
        }
        FileOutputStream out = null;
        boolean done = false;
        try {
            out = new FileOutputStream(f);
            out.write(data);
            out.flush();
            out.close();
            out = null;
            done = true;
            return f;
        } catch (IOException e) {
            throw new PiException(PiException.DB, "The document could not be stored.", e);
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException e) {
                    Log.warn("a document file could not be closed");
                }
            }
            if (!done) {
                f.delete();
            }
        }
    }

    private static byte[] readFile(File f) {
        if (!f.isFile()) {
            throw PiException.state("The stored document file is missing.");
        }
        long len = f.length();
        if (len > MAX_BYTES) {
            throw PiException.state("The stored document file is larger than allowed.");
        }
        byte[] buf = new byte[(int) len];
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) {
                    break;
                }
                off += n;
            }
            if (off != buf.length) {
                throw PiException.state("The stored document file could not be read completely.");
            }
            return buf;
        } catch (IOException e) {
            throw new PiException(PiException.DB, "The document could not be read.", e);
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException e) {
                    Log.warn("a document file could not be closed");
                }
            }
        }
    }
}
