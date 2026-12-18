package demo.pi.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import demo.pi.core.Clock;
import demo.pi.core.Money;

/**
 * Escaping and a small table builder for pages whose columns come from the
 * keys of the service rows (reports, system information). Every value is
 * escaped here before it is written with escape="false".
 */
public final class Html {
    private Html() {
    }

    public static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuffer sb = new StringBuffer(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&#39;");
                    break;
                default:
                    if (c < 32 && c != '\n' && c != '\t' && c != '\r') {
                        sb.append(' ');
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /** Column title from a key: policy_no becomes "policy no". */
    public static String label(String key) {
        String k = key.replace('_', ' ');
        if (k.endsWith(" cents")) {
            k = k.substring(0, k.length() - 6) + " (amount)";
        }
        return k;
    }

    /** Text for one cell value. */
    public static String cell(String key, Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Date) {
            return key.endsWith("_at") ? Clock.formatStamp((Date) v) : Clock.formatDate((Date) v);
        }
        if (v instanceof Number && key.endsWith("_cents")) {
            return Money.format(((Number) v).longValue());
        }
        return v.toString();
    }

    /** A table of the rows (List of Map). Returns "" for no rows. All text is escaped. */
    public static String table(List rows) {
        if (rows == null || rows.isEmpty()) {
            return "";
        }
        TreeSet all = new TreeSet();
        for (Iterator it = rows.iterator(); it.hasNext();) {
            Object r = it.next();
            if (r instanceof Map) {
                for (Iterator k = ((Map) r).keySet().iterator(); k.hasNext();) {
                    all.add(String.valueOf(k.next()));
                }
            }
        }
        List keys = new ArrayList();
        for (Iterator it = all.iterator(); it.hasNext();) {
            String k = (String) it.next();
            if (k.endsWith("_no") || k.equals("bucket") || k.equals("job_name")) {
                keys.add(k);
            }
        }
        for (Iterator it = all.iterator(); it.hasNext();) {
            String k = (String) it.next();
            if (!keys.contains(k)) {
                keys.add(k);
            }
        }
        StringBuffer sb = new StringBuffer();
        sb.append("<table class=\"grid\"><thead><tr>");
        for (int i = 0; i < keys.size(); i++) {
            sb.append("<th>").append(esc(label((String) keys.get(i)))).append("</th>");
        }
        sb.append("</tr></thead><tbody>");
        int n = 0;
        for (Iterator it = rows.iterator(); it.hasNext();) {
            Object r = it.next();
            if (!(r instanceof Map)) {
                continue;
            }
            Map m = (Map) r;
            sb.append(n % 2 == 0 ? "<tr class=\"odd\">" : "<tr class=\"even\">");
            n++;
            for (int i = 0; i < keys.size(); i++) {
                String k = (String) keys.get(i);
                Object v = m.get(k);
                boolean num = v instanceof Number;
                sb.append(num ? "<td class=\"num\">" : "<td>").append(esc(cell(k, v))).append("</td>");
            }
            sb.append("</tr>");
        }
        sb.append("</tbody></table>");
        return sb.toString();
    }

    /** Two-column table of one Map (name and value), keys sorted. */
    public static String properties(Map m) {
        if (m == null || m.isEmpty()) {
            return "";
        }
        List keys = new ArrayList(m.keySet());
        Collections.sort(keys);
        StringBuffer sb = new StringBuffer();
        sb.append("<table class=\"grid\"><tbody>");
        for (int i = 0; i < keys.size(); i++) {
            String k = String.valueOf(keys.get(i));
            sb.append("<tr><th scope=\"row\">").append(esc(label(k))).append("</th><td>")
                .append(esc(cell(k, m.get(keys.get(i))))).append("</td></tr>");
        }
        sb.append("</tbody></table>");
        return sb.toString();
    }
}
