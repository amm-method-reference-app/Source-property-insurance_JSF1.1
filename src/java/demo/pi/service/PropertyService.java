package demo.pi.service;

import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Insured properties. A property belongs to one customer and carries the rating
 * inputs (construction, year built, protection class, total insured value, flood zone).
 * Also hosts two small package-visible readers for typed input maps that
 * PolicyService reuses.
 */
public final class PropertyService {
    private PropertyService() {
    }

    /**
     * Keys: address1, city, state_code, postal_code, construction_code (FRAME, MASONRY, STEEL, MIXED),
     * year_built (Integer, 1800 to 2030), sq_ft (Integer, over 0), protection_class (Integer, 1 to 10),
     * tiv_cents (Long, over 0), flood_zone (A, B, C or X; X when absent).
     */
    public static long add(Ctx ctx, long customerId, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_WRITE);
            Map customer = CustomerService.getInTx(tx, customerId);
            String address = Validate.required(Validate.get(in, "address1"), "Address", 100);
            String city = Validate.required(Validate.get(in, "city"), "City", 60);
            String state = Validate.state(Validate.get(in, "state_code"));
            String postal = Validate.postal(Validate.get(in, "postal_code"));
            String construction = Validate.oneOf(Validate.get(in, "construction_code"), "Construction", Const.CONSTRUCTIONS);
            int yearBuilt = intValue(in, "year_built", "Year built", 1800, 2030);
            int sqFt = intValue(in, "sq_ft", "Square feet", 1, 10000000);
            int protection = intValue(in, "protection_class", "Protection class", 1, 10);
            long tiv = longValue(in, "tiv_cents", "Total insured value");
            if (tiv <= 0 || tiv > Money.MAX_CENTS) {
                throw PiException.validation("Total insured value must be greater than zero and not too large.");
            }
            String flood = Validate.get(in, "flood_zone");
            if (flood.length() == 0) {
                flood = "X";
            }
            flood = Validate.oneOf(flood, "Flood zone", Const.FLOOD_ZONES);

            int id = tx.nextId("seq_property");
            tx.update("INSERT INTO property (property_id, customer_id, address1, city, state_code, postal_code, "
                    + "construction_code, year_built, sq_ft, protection_class, tiv_cents, flood_zone, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {
                        new Integer(id), new Long(customerId), address, city, state, postal, construction,
                        new Integer(yearBuilt), new Integer(sqFt), new Integer(protection), new Long(tiv),
                        flood, Clock.now()});
            Audit.ok(tx, ctx.getUser(), "PROPERTY_ADD", "property", Integer.toString(id),
                    "customer_no=" + customer.get("customer_no") + " tiv_cents=" + tiv);
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List listFor(Ctx ctx, long customerId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            List rows = tx.query("SELECT * FROM property WHERE customer_id = ? ORDER BY property_id",
                    new Object[] {new Long(customerId)});
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static Map get(Ctx ctx, long propertyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CUSTOMER_READ);
            Map row = getInTx(tx, propertyId);
            tx.commit();
            return row;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** No permission check; NOT_FOUND when absent. For other services inside their own transaction. */
    public static Map getInTx(Tx tx, long propertyId) {
        Map row = tx.queryOne("SELECT * FROM property WHERE property_id = ?", new Object[] {new Long(propertyId)});
        if (row == null) {
            throw PiException.notFound("Property");
        }
        return row;
    }

    // ------------------------------------------------------------ typed readers (package visible)

    /** A required whole number from a Number or digit string. VALIDATION when absent or not numeric. */
    static long longValue(Map in, String key, String label) {
        Object v = in == null ? null : in.get(key);
        if (v == null || v.toString().trim().length() == 0) {
            throw PiException.validation(label + " is required.");
        }
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        try {
            return Long.parseLong(v.toString().trim());
        } catch (NumberFormatException e) {
            throw PiException.validation(label + " must be a whole number.");
        }
    }

    /** A required int in min..max. */
    static int intValue(Map in, String key, String label, int min, int max) {
        long n = longValue(in, key, label);
        if (n < min || n > max) {
            throw PiException.validation(label + " must be between " + min + " and " + max + ".");
        }
        return (int) n;
    }
}
