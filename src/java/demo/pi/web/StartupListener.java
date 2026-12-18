package demo.pi.web;

import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;

import demo.pi.core.Config;
import demo.pi.core.Log;
import demo.pi.db.Db;

/**
 * Loads the configuration file named by -Dpi.config when the web application
 * starts. A failure is logged with a clear text (the messages never carry
 * passwords) and the application still starts, so the pages can show
 * "the database is not available" instead of the container refusing to deploy.
 */
public class StartupListener implements ServletContextListener {

    public void contextInitialized(ServletContextEvent event) {
        try {
            Db.init(Config.fromSystem());
            Log.info("Property insurance demo: configuration loaded. Synthetic data only, not for production.");
        } catch (RuntimeException e) {
            Log.error("Property insurance demo: configuration was not loaded. "
                    + "Start Tomcat with -Dpi.config=<path to pi.properties> (copy config/pi.properties.example). "
                    + "Reason: " + safeMessage(e), e);
        }
    }

    public void contextDestroyed(ServletContextEvent event) {
        Log.info("Property insurance demo: stopped.");
    }

    private static String safeMessage(RuntimeException e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getName() : m;
    }
}
