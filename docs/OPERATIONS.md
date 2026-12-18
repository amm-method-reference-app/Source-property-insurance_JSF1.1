# Operations, troubleshooting, backup and restore

**Status: source-complete, not run.** Every procedure here is written from the source and the scripts; none has been executed.
All data is synthetic. Keep every service on loopback.

## Routine operation

| Task | How | Notes |
| --- | --- | --- |
| Start the database | start the PostgreSQL 8.0 service (Windows service or `pg_ctl`) | listens on 127.0.0.1:5432 only if `listen_addresses = 'localhost'` in `postgresql.conf` |
| Start the web app | start Tomcat 5.5 with `-Dpi.config=<full path to config\pi.properties>` | open `http://127.0.0.1:8080/pi/` |
| Run a batch job once | `java -Dpi.config=config\pi.properties -cp <classes and jars> demo.pi.job.JobMain job <NAME> [yyyy-mm-dd]` | `NAME` is `RENEWAL`, `EXPIRATION`, `FRAUD`, `PAYMENT` or `RESERVE`; exit 0 on OK, 1 on FAILED |
| Run the jobs on a timer | `... demo.pi.job.JobMain schedule` | runs every `scheduler.intervalMinutes` until Ctrl+C; nothing starts it automatically (use Windows Task Scheduler if you want it at boot) |
| Read job history | Administration > Job runs (needs `audit.read`) | also visible in the `job_run` table |
| Read errors | Administration > Errors (needs `audit.read`) | from `error_log`; no secrets are written there |
| Unlock an account | Administration > Users > Unlock (needs `admin.manage`) | |
| Reset a password | Administration > Users > Reset (needs `admin.manage`) | sets a new salt and hash |

## Demo users and roles

The seed creates ten users. Each one's password is the `seed.demoPassword` you set. Roles: `admin1` Admin; `uw1`, `uw2` Underwriter;
`adj1`, `adj2` Adjuster; `bill1` Billing; `csr1` CSR; `mgr1` Manager; `ro1` ReadOnly; `batch` Manager (the job account).
These are fictional names with one shared demo password. Change every one of them with Administration > Users after loading if the database
is ever used for anything beyond the demo.

## Configuration keys

See `config\pi.properties.example`. Keys that matter in operation:

- `session.idleMinutes`: an idle session is signed out after this many minutes.
- `lockout.failures` and `lockout.minutes`: after this many wrong passwords the account is locked for the given minutes.
- `password.iterations`: PBKDF2 iterations for new hashes (the example value is low so tests are quick; raise it for anything real).
- `refund.approvalThresholdCents`: refunds above this need a Manager or Admin to approve.
- `storage.docDir`: must be an existing folder on local disk.

## Troubleshooting

| Symptom | Likely cause | What to check |
| --- | --- | --- |
| `ant compile` cannot find `javax.faces` | jars not in `lib\` | `lib/README.txt` lists them |
| `javac` rejects `-source 1.4` | a modern JDK | see "Modern host" in `BRING-UP.md` |
| The seed refuses: "not a demo datastore" | URL is not loopback, or the database name is not `pi_demo` or `*_test` | the URL in `db.url` |
| The seed refuses: "already holds customers" | the database was loaded before | run the reset (typed phrase) or use a new database |
| "SESSION" message on login for a correct password | wrong user name, inactive user, or the user was seeded with a different demo password | the reset tool, or the `seed.demoPassword` value |
| "LOCKED" on login | too many wrong attempts | wait `lockout.minutes`, or have an Admin unlock |
| Job prints FAILED | the job's own error; the message is in `job_run` and `error_log` | the logged error text |
| Uploads fail with a file error | `storage.docDir` missing or not writable | create the folder; use local disk |
| Pages say "already submitted" | the one-time form token was used by an earlier click | this is intended; reload the page |

## Backup and restore

Backup uses `pg_dump` in custom format. Restore goes into a **new, empty** database, not over a populated one.

```powershell
powershell -File scripts\backup-demo-db.ps1 -Action backup -Database pi_demo
```

Writes `backups\pi_demo-<timestamp>.dump` (the `backups\` folder is git-ignored).

To restore into an empty database:

```powershell
powershell -File scripts\create-demo-db.ps1 -Database pi_demo_restore
powershell -File scripts\backup-demo-db.ps1 -Action restore -Database pi_demo_restore -File backups\<name>.dump
```

The restore script asks you to type `RESTORE DEMO DATA` and refuses anything else. It accepts only `pi_demo` or a name ending in `_test`.

Limits: the dump does not include uploaded files in `storage.docDir`. Copy that folder separately. The dump includes the password hashes; keep backup files on local disk and treat them as sensitive even though the data is synthetic.

## Reset

```powershell
powershell -File scripts\seed.ps1 -Action reset
```

Type `DELETE DEMO DATA` when asked. It deletes operational data and the seeded users, keeps the schema and the `demo_marker`, and does not re-seed.
Reseeding after a reset needs a new empty database, because the seed refuses to run into a database that still holds customers.

## Tests

Core tests need no database:

```powershell
powershell -File scripts\run-tests.ps1 -CoreOnly
```

Database tests need `config\pi.test.properties` for a database whose name ends in `_test`, seeded, with the marker present:

```powershell
powershell -File scripts\run-tests.ps1
```

Exit code 0 means every check passed. Exit code 1 means a check failed. Exit code 2 means a test aborted. The output names each failing check.

## Logs

Application logs go to `java.util.logging` through `demo.pi.core.Log` (the web container's log for the web app, the console for batch and tests).
Logs contain lifecycle events, job status and failures, with no passwords or secrets.
