package demo.pi.db;

import java.util.Date;
import java.util.Map;

/** Typed readers for the Map rows returned by Tx.query. Nulls become defaults. */
public final class Row {
    private Row() {
    }

    public static String str(Map row, String key) {
        Object v = row.get(key);
        return v == null ? "" : v.toString();
    }

    /** Null when the column is NULL. */
    public static String strOrNull(Map row, String key) {
        Object v = row.get(key);
        return v == null ? null : v.toString();
    }

    public static long lng(Map row, String key) {
        Object v = row.get(key);
        return v == null ? 0L : ((Number) v).longValue();
    }

    public static int integer(Map row, String key) {
        Object v = row.get(key);
        return v == null ? 0 : ((Number) v).intValue();
    }

    public static Date date(Map row, String key) {
        return (Date) row.get(key);
    }
}
