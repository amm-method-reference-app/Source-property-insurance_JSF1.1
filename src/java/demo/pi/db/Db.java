package demo.pi.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;

import demo.pi.core.Config;
import demo.pi.core.PiException;

/**
 * Connection source. One connection per transaction, opened from the JDBC URL
 * in configuration; there is no pool (a training-system simplification that is
 * listed in docs/STATUS.md). The password is read from configuration and is
 * never logged.
 */
public final class Db {
    /** Typed NULL parameters. A bare Java null is rejected so the column type is never guessed. */
    public static final Object NULL_VARCHAR = new NullType(java.sql.Types.VARCHAR);
    public static final Object NULL_INTEGER = new NullType(java.sql.Types.INTEGER);
    public static final Object NULL_BIGINT = new NullType(java.sql.Types.BIGINT);
    public static final Object NULL_TIMESTAMP = new NullType(java.sql.Types.TIMESTAMP);

    private static Config config;
    private static boolean driverLoaded;

    private Db() {
    }

    /** Marker for a typed NULL. */
    public static final class NullType {
        private final int sqlType;

        NullType(int sqlType) {
            this.sqlType = sqlType;
        }

        public int getSqlType() {
            return sqlType;
        }
    }

    public static synchronized void init(Config c) {
        config = c;
        driverLoaded = false;
    }

    public static synchronized Config config() {
        if (config == null) {
            config = Config.fromSystem();
        }
        return config;
    }

    private static synchronized void loadDriver(Config c) {
        if (driverLoaded) {
            return;
        }
        String cls = c.getString("db.driver", "org.postgresql.Driver");
        try {
            Class.forName(cls);
        } catch (ClassNotFoundException e) {
            throw new PiException(PiException.DB, "The JDBC driver " + cls + " is not on the class path.", e);
        }
        driverLoaded = true;
    }

    /** Opens a new connection with auto-commit off. */
    public static Connection open() {
        Config c = config();
        loadDriver(c);
        String url = c.require("db.url");
        String user = c.getString("db.user", "");
        String password = c.getString("db.password", "");
        try {
            Connection con = DriverManager.getConnection(url, user, password);
            con.setAutoCommit(false);
            return con;
        } catch (SQLException e) {
            throw new PiException(PiException.DB, "The database is not available. Check the connection settings and that the server is running.", e);
        }
    }

    /** Starts a unit of work. Always pair with try/finally { tx.close(); }. */
    public static Tx begin() {
        return new Tx(open());
    }

    /** True when the URL names this machine (localhost, 127.0.0.1, ::1). */
    public static boolean isLocalUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.toLowerCase();
        return u.startsWith("jdbc:postgresql://localhost:")
                || u.startsWith("jdbc:postgresql://localhost/")
                || u.startsWith("jdbc:postgresql://127.0.0.1:")
                || u.startsWith("jdbc:postgresql://127.0.0.1/")
                || u.startsWith("jdbc:postgresql://[::1]:")
                || u.startsWith("jdbc:postgresql://[::1]/");
    }

    /** The demo marker that every seed, reset and test helper insists on. */
    public static final String DEMO_MARKER = "PI-DEMO-PG";

    /**
     * Refuses unless the configured URL is local, the database name is pi_demo or
     * ends in _test, and app_meta holds the demo marker. Throws STATE.
     */
    public static void assertDemoDatastore(Tx tx) {
        String url = config().require("db.url");
        if (!isLocalUrl(url)) {
            throw PiException.state("Refused: the database is not on this machine.");
        }
        int slash = url.lastIndexOf('/');
        String name = slash < 0 ? "" : url.substring(slash + 1);
        int q = name.indexOf('?');
        if (q >= 0) {
            name = name.substring(0, q);
        }
        if (!(name.equals("pi_demo") || name.endsWith("_test"))) {
            throw PiException.state("Refused: the database name must be pi_demo or end in _test.");
        }
        Map row = tx.queryOne("SELECT meta_value FROM app_meta WHERE meta_key = ?", new Object[] {"demo_marker"});
        if (row == null || !DEMO_MARKER.equals(row.get("meta_value"))) {
            throw PiException.state("Refused: the demo marker is missing or wrong in app_meta.");
        }
    }
}
