package demo.pi.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Log;
import demo.pi.core.PiException;

/**
 * One database transaction. All SQL goes through here with bind parameters.
 *
 * Parameter types accepted: String, Integer, Long, Date (written as UTC
 * timestamp), Boolean no, and the typed NULLs on Db. Result rows are Maps with
 * lower-case column names; values are String, Integer, Long, or Date (UTC).
 *
 * Pattern:
 *   Tx tx = Db.begin();
 *   try { ...; tx.commit(); } catch (RuntimeException e) { tx.rollback(); throw e; } finally { tx.close(); }
 */
public final class Tx {
    private final Connection con;
    private boolean done;

    Tx(Connection con) {
        this.con = con;
    }

    public Connection connection() {
        return con;
    }

    public List query(String sql, Object[] params) {
        return query(sql, params, 0);
    }

    /** At most maxRows rows (0 means no limit). */
    public List query(String sql, Object[] params, int maxRows) {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = con.prepareStatement(sql);
            if (maxRows > 0) {
                ps.setMaxRows(maxRows);
            }
            bind(ps, params);
            rs = ps.executeQuery();
            ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            String[] names = new String[n];
            int[] types = new int[n];
            for (int i = 0; i < n; i++) {
                names[i] = md.getColumnName(i + 1).toLowerCase();
                types[i] = md.getColumnType(i + 1);
            }
            List out = new ArrayList();
            Calendar utc = new GregorianCalendar(Clock.utc());
            while (rs.next()) {
                Map row = new HashMap();
                for (int i = 0; i < n; i++) {
                    row.put(names[i], read(rs, i + 1, types[i], utc));
                }
                out.add(row);
            }
            return out;
        } catch (SQLException e) {
            throw translate(e);
        } finally {
            closeQuietly(rs, ps);
        }
    }

    /** The first row, or null. */
    public Map queryOne(String sql, Object[] params) {
        List rows = query(sql, params, 1);
        return rows.isEmpty() ? null : (Map) rows.get(0);
    }

    /** The first column of the first row as long; 0 when no row or NULL. */
    public long queryLong(String sql, Object[] params) {
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            ps = con.prepareStatement(sql);
            bind(ps, params);
            rs = ps.executeQuery();
            if (rs.next()) {
                return rs.getLong(1);
            }
            return 0L;
        } catch (SQLException e) {
            throw translate(e);
        } finally {
            closeQuietly(rs, ps);
        }
    }

    /** Executes INSERT, UPDATE or DELETE; returns the row count. */
    public int update(String sql, Object[] params) {
        PreparedStatement ps = null;
        try {
            ps = con.prepareStatement(sql);
            bind(ps, params);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw translate(e);
        } finally {
            closeQuietly(null, ps);
        }
    }

    /** Takes the next value of a sequence, for example "seq_customer". */
    public int nextId(String sequence) {
        if (!sequence.startsWith("seq_") || sequence.length() > 40 || !sequence.matches("[a-z_]+")) {
            throw new IllegalArgumentException("sequence");
        }
        return (int) queryLong("SELECT nextval('" + sequence + "')", new Object[0]);
    }

    /** A business number: prefix plus the sequence value left-padded with zeros to digits. */
    public String nextRef(String sequence, String prefix, int digits) {
        String n = Long.toString(nextId(sequence));
        StringBuffer sb = new StringBuffer(prefix);
        for (int i = n.length(); i < digits; i++) {
            sb.append('0');
        }
        sb.append(n);
        return sb.toString();
    }

    public void commit() {
        try {
            con.commit();
            done = true;
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    public void rollback() {
        try {
            if (!done) {
                con.rollback();
                done = true;
            }
        } catch (SQLException e) {
            Log.error("rollback failed", e);
        }
    }

    /** Rolls back anything not committed and releases the connection. */
    public void close() {
        try {
            if (!done) {
                con.rollback();
            }
        } catch (SQLException e) {
            Log.error("rollback on close failed", e);
        }
        try {
            con.close();
        } catch (SQLException e) {
            Log.error("close failed", e);
        }
    }

    // ------------------------------------------------------------ helpers

    private static void bind(PreparedStatement ps, Object[] params) throws SQLException {
        if (params == null) {
            return;
        }
        Calendar utc = new GregorianCalendar(Clock.utc());
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            int idx = i + 1;
            if (p == null) {
                throw new IllegalArgumentException("Parameter " + idx + " is a bare null; use a Db.NULL_* constant.");
            } else if (p instanceof Db.NullType) {
                ps.setNull(idx, ((Db.NullType) p).getSqlType());
            } else if (p instanceof String) {
                ps.setString(idx, (String) p);
            } else if (p instanceof Integer) {
                ps.setInt(idx, ((Integer) p).intValue());
            } else if (p instanceof Long) {
                ps.setLong(idx, ((Long) p).longValue());
            } else if (p instanceof Date) {
                ps.setTimestamp(idx, new Timestamp(((Date) p).getTime()), utc);
            } else {
                throw new IllegalArgumentException("Unsupported parameter type " + p.getClass().getName());
            }
        }
    }

    private static Object read(ResultSet rs, int col, int type, Calendar utc) throws SQLException {
        switch (type) {
            case Types.TIMESTAMP:
            case Types.DATE: {
                Timestamp t = rs.getTimestamp(col, utc);
                return t == null ? null : new Date(t.getTime());
            }
            case Types.BIGINT: {
                long v = rs.getLong(col);
                return rs.wasNull() ? null : new Long(v);
            }
            case Types.INTEGER:
            case Types.SMALLINT:
            case Types.TINYINT: {
                int v = rs.getInt(col);
                return rs.wasNull() ? null : new Integer(v);
            }
            default:
                return rs.getString(col);
        }
    }

    private static void closeQuietly(ResultSet rs, PreparedStatement ps) {
        try {
            if (rs != null) {
                rs.close();
            }
        } catch (SQLException e) {
            Log.warn("result set close failed");
        }
        try {
            if (ps != null) {
                ps.close();
            }
        } catch (SQLException e) {
            Log.warn("statement close failed");
        }
    }

    /** Maps a driver error to a PiException with a message that is safe to show. */
    static PiException translate(SQLException e) {
        String state = e.getSQLState() == null ? "" : e.getSQLState();
        if (state.equals("23505")) {
            return new PiException(PiException.CONFLICT, "That value already exists.", e);
        }
        if (state.equals("23503")) {
            return new PiException(PiException.CONFLICT, "The record is referenced by, or refers to, a record that does not exist.", e);
        }
        if (state.equals("23514") || state.equals("23502") || state.equals("22001")) {
            return new PiException(PiException.VALIDATION, "A value is missing or outside the allowed range.", e);
        }
        Log.error("database error state=" + state, e);
        return new PiException(PiException.DB, "A database error occurred.", e);
    }
}
