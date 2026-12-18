package demo.pi.core;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * CSV writing. A cell is quoted when it holds a comma, quote, CR or LF, with
 * quotes doubled. A cell that would be read as a formula by a spreadsheet
 * (leading = + @ or a minus sign not followed by a digit) gets a leading
 * apostrophe, so exported text cannot run as a formula.
 */
public final class Csv {
    private Csv() {
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (v.length() > 0) {
            char first = v.charAt(0);
            boolean risky = first == '=' || first == '+' || first == '@' || first == '\t' || first == '\r';
            if (first == '-' && (v.length() == 1 || !(Character.isDigit(v.charAt(1)) || v.charAt(1) == '.'))) {
                risky = true;
            }
            if (risky) {
                v = "'" + v;
            }
        }
        boolean quote = false;
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == ',' || ch == '"' || ch == '\r' || ch == '\n') {
                quote = true;
                break;
            }
        }
        if (!quote) {
            return v;
        }
        StringBuffer sb = new StringBuffer(v.length() + 2);
        sb.append('"');
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == '"') {
                sb.append('"');
            }
            sb.append(ch);
        }
        sb.append('"');
        return sb.toString();
    }

    /** One line, CRLF terminated. */
    public static String row(String[] cells) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escape(cells[i]));
        }
        sb.append("\r\n");
        return sb.toString();
    }

    /**
     * Headers, then one line per Map in rows, taking cells by keys. Money keys
     * listed in moneyKeys are formatted as dollars.xx; date values as yyyy-mm-dd.
     */
    public static String table(String[] headers, String[] keys, String[] moneyKeys, List rows) {
        StringBuffer sb = new StringBuffer();
        sb.append(row(headers));
        for (Iterator it = rows.iterator(); it.hasNext();) {
            Map m = (Map) it.next();
            String[] cells = new String[keys.length];
            for (int i = 0; i < keys.length; i++) {
                Object v = m.get(keys[i]);
                if (v == null) {
                    cells[i] = "";
                } else if (contains(moneyKeys, keys[i]) && v instanceof Number) {
                    cells[i] = Money.format(((Number) v).longValue());
                } else if (v instanceof java.util.Date) {
                    cells[i] = Clock.formatDate((java.util.Date) v);
                } else {
                    cells[i] = v.toString();
                }
            }
            sb.append(row(cells));
        }
        return sb.toString();
    }

    private static boolean contains(String[] list, String key) {
        if (list == null) {
            return false;
        }
        for (int i = 0; i < list.length; i++) {
            if (list[i].equals(key)) {
                return true;
            }
        }
        return false;
    }
}
