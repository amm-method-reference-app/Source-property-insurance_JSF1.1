package demo.pi.web;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Validate;
import demo.pi.service.CustomerService;
import demo.pi.service.PropertyService;

/** Customer search, create, detail, edit, properties and history. Managed bean "customerBean". */
public class CustomerBean extends BaseBean {
    private static final String[] SEARCH_KEYS = {"last_name", "postal_code", "customer_no"};
    private static final String[] NEW_KEYS = {"last_name", "first_name", "email", "phone", "address1", "city", "state_code", "postal_code"};
    private static final String[] DUP_KEYS = {"last_name", "first_name", "postal_code"};
    private static final String[] EDIT_KEYS = {"last_name", "first_name", "email", "phone", "address1", "city", "state_code", "postal_code", "status_code"};

    private Map searchForm = new HashMap();
    private List results = new ArrayList();
    private boolean searched;

    private Map newForm = new HashMap();
    private boolean forceCreate;
    private List duplicates = new ArrayList();
    private boolean checked;

    /** The customer being viewed. Set from ?id= on a link, kept in a hidden field on postbacks. */
    private String id = "";
    private Map detail;
    private List policies = new ArrayList();
    private List claims = new ArrayList();
    private List documents = new ArrayList();
    private List properties = new ArrayList();
    private Map edit = new HashMap();
    private long editedFor;
    private Map propForm = new HashMap();

    // ------------------------------------------------------------ loading (readyDetail, once per request)

    /** Loads the customer once per request. Returns "" so h:outputText prints nothing. */
    public String getReadyDetail() {
        if (!firstInRequest("detail")) {
            return "";
        }
        String p = param("id");
        if (p.length() > 0) {
            id = p;
        } else if (isGet()) {
            // A bare visit (nav link): do not keep the customer viewed last time.
            id = "";
        }
        detail = null;
        policies = new ArrayList();
        claims = new ArrayList();
        documents = new ArrayList();
        properties = new ArrayList();
        if (id.length() == 0 || !can(Const.P_CUSTOMER_READ)) {
            return "";
        }
        try {
            long cid = Validate.id(id, "Customer");
            Ctx c = ctx();
            detail = CustomerService.get(c, cid);
            Map h = CustomerService.history(c, cid);
            policies = nonNullList((List) h.get("policies"));
            claims = nonNullList((List) h.get("claims"));
            documents = nonNullList((List) h.get("documents"));
            properties = PropertyService.listFor(c, cid);
            if (editedFor != cid) {
                edit = toForm(detail, EDIT_KEYS);
                editedFor = cid;
            }
        } catch (RuntimeException e) {
            detail = null;
            fail(e);
        }
        return "";
    }

    // ------------------------------------------------------------ search and create

    public String search() {
        try {
            results = CustomerService.search(ctx(), filter(searchForm, SEARCH_KEYS), limit());
            searched = true;
        } catch (RuntimeException e) {
            results = new ArrayList();
            searched = false;
            return fail(e);
        }
        return null;
    }

    public String checkDuplicates() {
        try {
            duplicates = CustomerService.findDuplicates(ctx(), pickAll(newForm, DUP_KEYS));
            checked = true;
        } catch (RuntimeException e) {
            duplicates = new ArrayList();
            checked = false;
            return fail(e);
        }
        return null;
    }

    public String create() {
        if (!guard()) {
            return null;
        }
        try {
            Map in = pickAll(newForm, NEW_KEYS);
            if (forceCreate) {
                in.put("force", "Y");
            }
            long newId = CustomerService.create(ctx(), in);
            newForm = new HashMap();
            forceCreate = false;
            duplicates = new ArrayList();
            checked = false;
            id = String.valueOf(newId);
            editedFor = 0;
            info("Customer created.");
            return "customer";
        } catch (RuntimeException e) {
            return fail(e);
        }
    }

    // ------------------------------------------------------------ edit and properties

    public String update() {
        if (!guard()) {
            return null;
        }
        try {
            long cid = Validate.id(id, "Customer");
            CustomerService.update(ctx(), cid, pickAll(edit, EDIT_KEYS));
            editedFor = 0;
            info("Customer saved.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    public String addProperty() {
        if (!guard()) {
            return null;
        }
        try {
            long cid = Validate.id(id, "Customer");
            Map in = new HashMap();
            in.put("address1", text(propForm.get("address1")));
            in.put("city", text(propForm.get("city")));
            in.put("state_code", text(propForm.get("state_code")));
            in.put("postal_code", text(propForm.get("postal_code")));
            in.put("construction_code", text(propForm.get("construction_code")));
            in.put("year_built", whole(text(propForm.get("year_built")), "Year built", 1800, 2030));
            in.put("sq_ft", whole(text(propForm.get("sq_ft")), "Square feet", 1, 10000000));
            in.put("protection_class", whole(text(propForm.get("protection_class")), "Protection class", 1, 10));
            in.put("tiv_cents", money(text(propForm.get("tiv")), "Total insured value"));
            in.put("flood_zone", text(propForm.get("flood_zone")));
            PropertyService.add(ctx(), cid, in);
            propForm = new HashMap();
            info("Property added.");
        } catch (RuntimeException e) {
            return fail(e);
        }
        return null;
    }

    // ------------------------------------------------------------ getters and setters

    public Map getSearchForm() {
        return searchForm;
    }

    public List getResults() {
        return results;
    }

    public boolean isSearched() {
        return searched;
    }

    public Map getNewForm() {
        return newForm;
    }

    public boolean isForceCreate() {
        return forceCreate;
    }

    public void setForceCreate(boolean forceCreate) {
        this.forceCreate = forceCreate;
    }

    public List getDuplicates() {
        return duplicates;
    }

    public boolean isChecked() {
        return checked;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id == null ? "" : id.trim();
    }

    public Map getDetail() {
        return detail;
    }

    public List getPolicies() {
        return policies;
    }

    public List getClaims() {
        return claims;
    }

    public List getDocuments() {
        return documents;
    }

    public List getProperties() {
        return properties;
    }

    public Map getEdit() {
        return edit;
    }

    public Map getPropForm() {
        return propForm;
    }
}
