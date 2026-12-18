package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Validate;
import demo.pi.service.DocumentService;

/**
 * Documents and letters for one customer. Upload itself is the plain
 * UploadServlet (JSF 1.1 has no file-upload component); downloads go through
 * ExportServlet at /export?doc=ID, where DocumentService checks the permission.
 * Managed bean "documentBean".
 */
public class DocumentBean extends BaseBean {
    private Map lookupForm = new HashMap();
    private String customerId = "";
    private Map customer;
    private List documents = new ArrayList();
    private List correspondence = new ArrayList();
    private List templates = new ArrayList();
    private Map letterForm = new HashMap();
    private String letterText = "";

    /** Loads the customer's documents once per request; returns "". */
    public String getReadyDocuments() {
        if (!firstInRequest("documents")) {
            return "";
        }
        String p = param("customer");
        if (p.length() > 0) {
            customerId = p;
        } else if (isGet()) {
            customerId = "";
            letterText = "";
        }
        documents = new ArrayList();
        correspondence = new ArrayList();
        templates = new ArrayList();
        if (customerId.length() == 0 || !can(Const.P_CUSTOMER_READ)) {
            return "";
        }
        try {
            long cid = Validate.id(customerId, "Customer");
            Ctx c = ctx();
            documents = nonNullList(DocumentService.listFor(c, cid));
            correspondence = nonNullList(DocumentService.listCorrespondence(c, cid));
            templates = nonNullList(DocumentService.listTemplates(c));
        } catch (RuntimeException e) {
            fail(e);
        }
        return "";
    }

    public String find() {
        try {
            customerId = String.valueOf(customerIdForNo(text(lookupForm.get("customer_no"))));
            letterText = "";
        } catch (RuntimeException e) {
            customerId = "";
            return fail(e);
        }
        return null;
    }

    public String renderLetter() {
        if (!guard()) {
            return null;
        }
        try {
            long cid = Validate.id(customerId, "Customer");
            String code = Validate.required(text(letterForm.get("template_code")), "Template", 30);
            long corrId = DocumentService.renderLetter(ctx(), cid, code);
            letterText = "";
            info("Letter created (correspondence " + corrId + "). It is listed below.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    /**
     * The upload form as HTML. JSF 1.1 has no file-upload component, so this is a
     * plain multipart form that posts to UploadServlet. Only digits (the customer
     * id) and the hex one-time token are written into it. "" when not allowed.
     */
    public String getUploadHtml() {
        if (!can(Const.P_DOCUMENT_WRITE) || customerId.length() == 0 || !isDigits(customerId)) {
            return "";
        }
        StringBuffer sb = new StringBuffer();
        sb.append("<form method=\"post\" action=\"upload\" enctype=\"multipart/form-data\" class=\"inline-form\">");
        sb.append("<input type=\"hidden\" name=\"customer_id\" value=\"").append(customerId).append("\" />");
        sb.append(getSessionBean().getTokenField());
        sb.append("<label for=\"upfile\">File (pdf, txt, png, jpg; up to 512 KB)</label> ");
        sb.append("<input type=\"file\" id=\"upfile\" name=\"file\" /> ");
        sb.append("<label for=\"upclaim\">Claim id (optional)</label> ");
        sb.append("<input type=\"text\" id=\"upclaim\" name=\"claim_id\" size=\"8\" maxlength=\"10\" /> ");
        sb.append("<input type=\"submit\" value=\"Upload\" class=\"btn\" />");
        sb.append("</form>");
        return sb.toString();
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

    public List getTemplateItems() {
        return itemsFrom(templates, "template_code", "title", true);
    }

    public Map getLookupForm() {
        return lookupForm;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId == null ? "" : customerId.trim();
    }

    public List getDocuments() {
        return documents;
    }

    public List getCorrespondence() {
        return correspondence;
    }

    public Map getLetterForm() {
        return letterForm;
    }

    public String getLetterText() {
        return letterText;
    }

    public Map getCustomer() {
        return customer;
    }
}
