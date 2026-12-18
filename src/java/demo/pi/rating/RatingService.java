package demo.pi.rating;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;
import demo.pi.service.UnderwritingService;

/**
 * Property rating. Deterministic: the same property, limit, deductible, term,
 * date and rate_table rows always give the same result. calculate reads only
 * rate_table (and the moratorium table through UnderwritingService.isMoratorium
 * for the referral check); it writes nothing.
 *
 * <h3>Premium (all money in long cents, all factors in basis points, 10000 = 1.0)</h3>
 * <pre>
 *   base    = mulBp(tiv_cents, BASE)                 BASE is 35 bp of TIV per year
 *   p1      = mulBp(base, CONSTRUCTION_&lt;code&gt;)      FRAME 11500, MASONRY 10000, STEEL 9500, MIXED 10500
 *   p2      = mulBp(p1, PROTECTION_&lt;band&gt;)          class 1-4: PROTECTION_1_4 9000, 5-7: PROTECTION_5_7 10000,
 *                                                     8-10: PROTECTION_8_10 12500
 *   p3      = mulBp(p2, FLOOD_&lt;zone&gt;)               A 15000, B 12500, C 11000, X 10000
 *   p4      = mulBp(p3, DED_&lt;tier&gt;)                 deductible below 100000 cents: DED_500 10000;
 *                                                     100000 to 249999: DED_1000 9700;
 *                                                     250000 to 499999: DED_2500 9300;
 *                                                     500000 and above: DED_5000 8800
 *   premium = mulBp(p4, TERM_&lt;months&gt;)             TERM_6 5500, TERM_12 10000
 *   premium = max(premium, 100)                       minimum premium 100 cents
 * </pre>
 * mulBp rounds half up at every step. The premium is driven by TIV, not by the
 * chosen limit (the limit only has to be at most TIV). The factor values are
 * read from rate_table by rate_code at call time; the numbers above are the seeded
 * values. rate_code is the primary key, so there is one row per code and its
 * effective_on column is informational (it is not used to pick a row).
 *
 * <h3>risk_score (integer 0..100, the sum of five parts, clamped to 0..100)</h3>
 * <pre>
 *   construction:     FRAME 25, MIXED 15, MASONRY 10, STEEL 5
 *   protection class: (protection_class - 1) * 3            (0 for class 1 .. 27 for class 10)
 *   flood zone:       A 25, B 15, C 8, X 0
 *   age = year(on) - year_built (0 when negative):
 *                     under 25 years 0, 25-49 years 5, 50-74 years 10, 75 or more 15
 *   tiv_cents:        up to 100,000,000 (1,000,000.00) 0; up to 2,000,000,000 (20,000,000.00) 4; above 8
 * </pre>
 * The largest possible sum is 25 + 27 + 25 + 15 + 8 = 100.
 *
 * <h3>Referral reasons ("; " separated, "" when none)</h3>
 * risk_score at or above underwriting.referScore (config, default 40);
 * tiv_cents above 2,000,000,000; a moratorium on the property postal code on the date "on".
 *
 * VALIDATION when the limit is not positive, the limit is above TIV, the deductible is
 * negative or not below the limit, or the term is not 6 or 12 months.
 */
public final class RatingService {
    /** TIV above this (cents) is always referred. */
    public static final long TIV_REFER_CENTS = 2000000000L;

    private RatingService() {
    }

    /**
     * property keys used: tiv_cents, construction_code, protection_class, flood_zone, year_built, postal_code.
     * Values may be Number or String (a stored property row or an unsaved input map).
     */
    public static Map calculate(Tx tx, Map property, long limitCents, long deductibleCents, int termMonths, Date on) {
        if (property == null) {
            throw PiException.validation("A property is required for rating.");
        }
        if (on == null) {
            throw PiException.validation("A rating date is required.");
        }
        long tiv = num(property, "tiv_cents", "Total insured value");
        if (tiv <= 0) {
            throw PiException.validation("Total insured value must be greater than zero.");
        }
        if (limitCents <= 0) {
            throw PiException.validation("The limit must be greater than zero.");
        }
        if (limitCents > tiv) {
            throw PiException.validation("The limit cannot be more than the total insured value.");
        }
        if (deductibleCents < 0) {
            throw PiException.validation("The deductible cannot be negative.");
        }
        if (deductibleCents >= limitCents) {
            throw PiException.validation("The deductible must be less than the limit.");
        }
        if (termMonths != 6 && termMonths != 12) {
            throw PiException.validation("The term must be 6 or 12 months.");
        }
        String construction = Validate.oneOf(Row.str(property, "construction_code").trim(), "Construction",
                Const.CONSTRUCTIONS);
        String flood = Row.str(property, "flood_zone").trim();
        if (flood.length() == 0) {
            flood = "X";
        }
        flood = Validate.oneOf(flood, "Flood zone", Const.FLOOD_ZONES);
        long protection = num(property, "protection_class", "Protection class");
        if (protection < 1 || protection > 10) {
            throw PiException.validation("Protection class must be between 1 and 10.");
        }
        long yearBuilt = num(property, "year_built", "Year built");
        String postal = Row.str(property, "postal_code").trim();

        String constructionCode = "CONSTRUCTION_" + construction;
        String protectionCode = protection <= 4 ? "PROTECTION_1_4" : (protection <= 7 ? "PROTECTION_5_7" : "PROTECTION_8_10");
        String floodCode = "FLOOD_" + flood;
        String dedCode;
        if (deductibleCents >= 500000L) {
            dedCode = "DED_5000";
        } else if (deductibleCents >= 250000L) {
            dedCode = "DED_2500";
        } else if (deductibleCents >= 100000L) {
            dedCode = "DED_1000";
        } else {
            dedCode = "DED_500";
        }
        String termCode = "TERM_" + termMonths;

        Map rates = loadRates(tx, new String[] {"BASE", constructionCode, protectionCode, floodCode, dedCode, termCode});
        int baseBp = rate(rates, "BASE");
        int consBp = rate(rates, constructionCode);
        int protBp = rate(rates, protectionCode);
        int floodBp = rate(rates, floodCode);
        int dedBp = rate(rates, dedCode);
        int termBp = rate(rates, termCode);

        long base = Money.mulBp(tiv, baseBp);
        long p = Money.mulBp(base, consBp);
        p = Money.mulBp(p, protBp);
        p = Money.mulBp(p, floodBp);
        p = Money.mulBp(p, dedBp);
        p = Money.mulBp(p, termBp);
        if (p < 100L) {
            p = 100L;
        }

        int score = riskScore(construction, (int) protection, flood, yearBuilt, tiv, on);

        StringBuffer reasons = new StringBuffer();
        int referScore = Db.config().getInt("underwriting.referScore", 40);
        if (score >= referScore) {
            append(reasons, "Risk score " + score + " is at or above " + referScore);
        }
        if (tiv > TIV_REFER_CENTS) {
            append(reasons, "Total insured value is above " + Money.format(TIV_REFER_CENTS));
        }
        if (postal.length() > 0 && UnderwritingService.isMoratorium(tx, postal, on)) {
            append(reasons, "Moratorium on postal code " + postal);
        }

        Map out = new HashMap();
        out.put("premium_cents", new Long(p));
        out.put("risk_score", new Integer(score));
        out.put("referral_reasons", reasons.toString());
        out.put("base_cents", new Long(base));
        out.put("base_bp", new Integer(baseBp));
        out.put("construction_factor_bp", new Integer(consBp));
        out.put("protection_factor_bp", new Integer(protBp));
        out.put("flood_factor_bp", new Integer(floodBp));
        out.put("deductible_factor_bp", new Integer(dedBp));
        out.put("term_factor_bp", new Integer(termBp));
        return out;
    }

    /** policy.read. Loads the property and rates it as of now. */
    public static Map rate(Ctx ctx, long propertyId, long limitCents, long deductibleCents, int termMonths) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_READ);
            Map property = tx.queryOne("SELECT * FROM property WHERE property_id = ?",
                    new Object[] {new Long(propertyId)});
            if (property == null) {
                throw PiException.notFound("Property");
            }
            Map out = calculate(tx, property, limitCents, deductibleCents, termMonths, Clock.now());
            tx.commit();
            return out;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** The documented 0..100 score (see the class comment). */
    public static int riskScore(String construction, int protectionClass, String flood, long yearBuilt, long tiv, Date on) {
        int s = 0;
        if ("FRAME".equals(construction)) {
            s += 25;
        } else if ("MIXED".equals(construction)) {
            s += 15;
        } else if ("MASONRY".equals(construction)) {
            s += 10;
        } else if ("STEEL".equals(construction)) {
            s += 5;
        }
        s += (protectionClass - 1) * 3;
        if ("A".equals(flood)) {
            s += 25;
        } else if ("B".equals(flood)) {
            s += 15;
        } else if ("C".equals(flood)) {
            s += 8;
        }
        long age = Clock.yearOf(on) - yearBuilt;
        if (age < 0) {
            age = 0;
        }
        if (age >= 75) {
            s += 15;
        } else if (age >= 50) {
            s += 10;
        } else if (age >= 25) {
            s += 5;
        }
        if (tiv > TIV_REFER_CENTS) {
            s += 8;
        } else if (tiv > 100000000L) {
            s += 4;
        }
        if (s < 0) {
            s = 0;
        }
        if (s > 100) {
            s = 100;
        }
        return s;
    }

    // ------------------------------------------------------------ helpers

    private static Map loadRates(Tx tx, String[] codes) {
        StringBuffer sql = new StringBuffer("SELECT rate_code, rate_bp FROM rate_table WHERE rate_code IN (");
        Object[] params = new Object[codes.length];
        for (int i = 0; i < codes.length; i++) {
            sql.append(i == 0 ? "?" : ", ?");
            params[i] = codes[i];
        }
        sql.append(")");
        List rows = tx.query(sql.toString(), params);
        Map out = new HashMap();
        for (int i = 0; i < rows.size(); i++) {
            Map r = (Map) rows.get(i);
            out.put(Row.str(r, "rate_code"), new Integer(Row.integer(r, "rate_bp")));
        }
        return out;
    }

    private static int rate(Map rates, String code) {
        Integer v = (Integer) rates.get(code);
        if (v == null) {
            throw PiException.state("The rate table has no value for " + code + ".");
        }
        return v.intValue();
    }

    private static long num(Map m, String key, String label) {
        Object v = m.get(key);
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

    private static void append(StringBuffer sb, String reason) {
        if (sb.length() > 0) {
            sb.append("; ");
        }
        sb.append(reason);
    }
}
