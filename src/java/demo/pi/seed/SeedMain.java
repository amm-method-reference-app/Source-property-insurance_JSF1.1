package demo.pi.seed;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Iterator;
import java.util.Map;

import demo.pi.core.Config;
import demo.pi.core.PiException;
import demo.pi.db.Db;

/**
 * Command line entry point: java demo.pi.seed.SeedMain load | reset
 * (the configuration file is named by -Dpi.config=...). The operator must type the confirmation
 * phrase; SeedService checks it again and refuses a datastore that is not the local demo one.
 * Exit code 0 on success, 1 when the request was refused or failed, 2 on a usage error.
 */
public final class SeedMain {

    private SeedMain() {
    }

    public static void main(String[] args) {
        if (args == null || args.length != 1 || !("load".equals(args[0]) || "reset".equals(args[0]))) {
            System.err.println("Usage: java -Dpi.config=<file> demo.pi.seed.SeedMain load|reset");
            System.exit(2);
            return;
        }
        boolean load = "load".equals(args[0]);
        String phrase = load ? SeedService.LOAD_PHRASE : SeedService.DELETE_PHRASE;
        int code = 0;
        try {
            Db.init(Config.fromSystem());
            if (load) {
                System.out.println("This writes synthetic demo data into the configured local demo database.");
            } else {
                System.out.println("This deletes all demo data and the seeded users from the configured local demo database.");
            }
            System.out.print("Type " + phrase + " to continue: ");
            System.out.flush();
            String typed = readLine();
            Map counts = load ? SeedService.load(typed) : SeedService.reset(typed);
            System.out.println(load ? "Rows inserted per table:" : "Rows deleted per table:");
            Iterator it = counts.keySet().iterator();
            while (it.hasNext()) {
                Object key = it.next();
                System.out.println("  " + key + " = " + counts.get(key));
            }
        } catch (PiException e) {
            System.err.println(e.getMessage());
            code = 1;
        } catch (RuntimeException e) {
            System.err.println("Seed run failed: " + e);
            code = 1;
        }
        if (code != 0) {
            System.exit(code);
        }
    }

    private static String readLine() {
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
            String line = in.readLine();
            return line == null ? "" : line.trim();
        } catch (IOException e) {
            return "";
        }
    }
}
