package demo.pi.core;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Settings read from a properties file. The path comes from the system
 * property pi.config (JDK 1.4 has no usable System.getenv). There are no
 * credentials in the source or in config/pi.properties.example.
 */
public final class Config {
    private final Properties props;

    private Config(Properties props) {
        this.props = props;
    }

    public static Config fromProperties(Properties p) {
        Properties copy = new Properties();
        copy.putAll(p);
        return new Config(copy);
    }

    public static Config load(String path) throws IOException {
        Properties p = new Properties();
        InputStream in = new FileInputStream(path);
        try {
            p.load(in);
        } finally {
            in.close();
        }
        return new Config(p);
    }

    /** Loads the file named by -Dpi.config=... or throws DB with a clear message. */
    public static Config fromSystem() {
        String path = System.getProperty("pi.config");
        if (path == null || path.length() == 0) {
            throw new PiException(PiException.DB, "No configuration file: start the JVM with -Dpi.config=<path to pi.properties>.");
        }
        try {
            return load(path);
        } catch (IOException e) {
            throw new PiException(PiException.DB, "The configuration file could not be read.", e);
        }
    }

    public String getString(String key, String def) {
        String v = props.getProperty(key);
        if (v == null) {
            return def;
        }
        return v.trim();
    }

    public String require(String key) {
        String v = getString(key, null);
        if (v == null || v.length() == 0) {
            throw new PiException(PiException.DB, "Configuration value " + key + " is missing.");
        }
        return v;
    }

    public int getInt(String key, int def) {
        String v = getString(key, null);
        if (v == null || v.length() == 0) {
            return def;
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new PiException(PiException.DB, "Configuration value " + key + " must be a number.");
        }
    }

    public long getLong(String key, long def) {
        String v = getString(key, null);
        if (v == null || v.length() == 0) {
            return def;
        }
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            throw new PiException(PiException.DB, "Configuration value " + key + " must be a number.");
        }
    }

    public boolean getBool(String key, boolean def) {
        String v = getString(key, null);
        if (v == null || v.length() == 0) {
            return def;
        }
        return "true".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v) || "1".equals(v);
    }
}
