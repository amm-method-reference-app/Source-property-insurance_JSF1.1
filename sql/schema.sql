-- ============================================================================
-- Property insurance demo - PostgreSQL 8.0 (SQL-92 style, no 8.1+ features)
-- Synthetic data only. Non-production. NOT RUN (see docs/STATUS.md).
--
-- Conventions
--   * Money: BIGINT cents. Never FLOAT or NUMERIC for money.
--   * Rates: basis points (1/10000).
--   * Timestamps: TIMESTAMP WITHOUT TIME ZONE holding UTC. The application
--     (demo.pi.db.Db) reads and writes them through a UTC Calendar.
--   * Ids: explicit sequences named seq_<table>; the application calls
--     nextval and passes the id in the INSERT. Business numbers use
--     seq_customer_no, seq_policy_no, seq_claim_no and seq_invoice_no.
--   * PostgreSQL 8.0 has no DROP TABLE IF EXISTS (added in 8.2), so this file
--     only creates. docs/drop_all.sql removes everything, for a throw-away
--     demo database only.
--   * Apply to an empty database named pi_demo, on a local server.
-- ============================================================================

CREATE SEQUENCE seq_customer_no START 1;
CREATE SEQUENCE seq_policy_no   START 1;
CREATE SEQUENCE seq_claim_no    START 1;
CREATE SEQUENCE seq_invoice_no  START 1;

-- ---------------------------------------------------------------- meta, users, roles
CREATE TABLE app_meta (
  meta_key    VARCHAR(40)  NOT NULL PRIMARY KEY,
  meta_value  VARCHAR(200) NOT NULL
);

CREATE SEQUENCE seq_app_user START 1;
CREATE TABLE app_user (
  user_id        INTEGER      NOT NULL PRIMARY KEY,
  username       VARCHAR(40)  NOT NULL UNIQUE,
  full_name      VARCHAR(80)  NOT NULL,
  role_code      VARCHAR(20)  NOT NULL CHECK (role_code IN ('Admin','Underwriter','Adjuster','Billing','CSR','Manager','ReadOnly')),
  salt_hex       VARCHAR(64)  NOT NULL,
  pw_hash_hex    VARCHAR(80)  NOT NULL,
  pw_iterations  INTEGER      NOT NULL CHECK (pw_iterations >= 1000),
  active_flag    CHAR(1)      NOT NULL DEFAULT 'Y' CHECK (active_flag IN ('Y','N')),
  failed_count   INTEGER      NOT NULL DEFAULT 0,
  locked_until   TIMESTAMP    NULL,
  must_change    CHAR(1)      NOT NULL DEFAULT 'N' CHECK (must_change IN ('Y','N')),
  created_at     TIMESTAMP    NOT NULL
);

CREATE TABLE role_permission (
  role_code        VARCHAR(20) NOT NULL,
  permission_code  VARCHAR(40) NOT NULL,
  PRIMARY KEY (role_code, permission_code)
);

-- ---------------------------------------------------------------- audit, jobs, errors
CREATE SEQUENCE seq_audit_log START 1;
CREATE TABLE audit_log (
  audit_id     INTEGER      NOT NULL PRIMARY KEY,
  user_name    VARCHAR(40)  NULL,
  action_code  VARCHAR(40)  NOT NULL,
  entity_type  VARCHAR(40)  NOT NULL,
  entity_id    VARCHAR(40)  NULL,
  outcome      VARCHAR(10)  NOT NULL CHECK (outcome IN ('OK','DENIED','FAILED')),
  detail       VARCHAR(400) NULL,
  created_at   TIMESTAMP    NOT NULL
);
CREATE INDEX ix_audit_entity ON audit_log (entity_type, entity_id);
CREATE INDEX ix_audit_time ON audit_log (created_at);

CREATE SEQUENCE seq_job_run START 1;
CREATE TABLE job_run (
  job_run_id    INTEGER      NOT NULL PRIMARY KEY,
  job_name      VARCHAR(40)  NOT NULL,
  started_at    TIMESTAMP    NOT NULL,
  finished_at   TIMESTAMP    NULL,
  status        VARCHAR(10)  NOT NULL CHECK (status IN ('RUNNING','OK','FAILED')),
  rows_changed  INTEGER      NOT NULL DEFAULT 0,
  message       VARCHAR(400) NULL,
  started_by    VARCHAR(40)  NULL
);

CREATE SEQUENCE seq_error_log START 1;
CREATE TABLE error_log (
  error_id    INTEGER      NOT NULL PRIMARY KEY,
  source      VARCHAR(80)  NOT NULL,
  message     VARCHAR(400) NOT NULL,
  created_at  TIMESTAMP    NOT NULL
);

-- ---------------------------------------------------------------- lookups and rating
CREATE TABLE lookup_value (
  lookup_type  VARCHAR(30) NOT NULL,
  lookup_code  VARCHAR(20) NOT NULL,
  label        VARCHAR(80) NOT NULL,
  sort_order   INTEGER     NOT NULL DEFAULT 0,
  PRIMARY KEY (lookup_type, lookup_code)
);

CREATE TABLE rate_table (
  rate_code     VARCHAR(40)  NOT NULL PRIMARY KEY,
  description   VARCHAR(120) NOT NULL,
  rate_bp       INTEGER      NOT NULL CHECK (rate_bp > 0),
  effective_on  TIMESTAMP    NOT NULL
);

-- ---------------------------------------------------------------- customers and properties
CREATE SEQUENCE seq_customer START 1;
CREATE TABLE customer (
  customer_id    INTEGER      NOT NULL PRIMARY KEY,
  customer_no    VARCHAR(12)  NOT NULL UNIQUE,
  last_name      VARCHAR(60)  NOT NULL,
  first_name     VARCHAR(60)  NOT NULL,
  email          VARCHAR(120) NULL,
  phone          VARCHAR(20)  NULL,
  address1       VARCHAR(100) NOT NULL,
  city           VARCHAR(60)  NOT NULL,
  state_code     CHAR(2)      NOT NULL,
  postal_code    VARCHAR(10)  NOT NULL,
  status_code    VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status_code IN ('ACTIVE','INACTIVE')),
  created_at     TIMESTAMP    NOT NULL,
  created_by     VARCHAR(40)  NULL
);
CREATE INDEX ix_customer_name ON customer (last_name, first_name);

CREATE SEQUENCE seq_property START 1;
CREATE TABLE property (
  property_id       INTEGER      NOT NULL PRIMARY KEY,
  customer_id       INTEGER      NOT NULL REFERENCES customer(customer_id),
  address1          VARCHAR(100) NOT NULL,
  city              VARCHAR(60)  NOT NULL,
  state_code        CHAR(2)      NOT NULL,
  postal_code       VARCHAR(10)  NOT NULL,
  construction_code VARCHAR(20)  NOT NULL CHECK (construction_code IN ('FRAME','MASONRY','STEEL','MIXED')),
  year_built        INTEGER      NOT NULL CHECK (year_built BETWEEN 1800 AND 2030),
  sq_ft             INTEGER      NOT NULL CHECK (sq_ft > 0),
  protection_class  INTEGER      NOT NULL CHECK (protection_class BETWEEN 1 AND 10),
  tiv_cents         BIGINT       NOT NULL CHECK (tiv_cents > 0),
  flood_zone        CHAR(1)      NOT NULL DEFAULT 'X' CHECK (flood_zone IN ('A','B','C','X')),
  created_at        TIMESTAMP    NOT NULL
);
CREATE INDEX ix_property_customer ON property (customer_id);

-- ---------------------------------------------------------------- underwriting
CREATE SEQUENCE seq_moratorium START 1;
CREATE TABLE moratorium (
  moratorium_id  INTEGER      NOT NULL PRIMARY KEY,
  postal_code    VARCHAR(10)  NOT NULL,
  reason         VARCHAR(200) NOT NULL,
  start_on       TIMESTAMP    NOT NULL,
  end_on         TIMESTAMP    NOT NULL,
  CHECK (end_on >= start_on)
);

-- ---------------------------------------------------------------- policies
CREATE SEQUENCE seq_policy START 1;
CREATE TABLE policy (
  policy_id        INTEGER      NOT NULL PRIMARY KEY,
  policy_no        VARCHAR(14)  NOT NULL UNIQUE,
  customer_id      INTEGER      NOT NULL REFERENCES customer(customer_id),
  property_id      INTEGER      NOT NULL REFERENCES property(property_id),
  status_code      VARCHAR(12)  NOT NULL CHECK (status_code IN ('QUOTED','REFERRED','DECLINED','BOUND','CANCELLED','EXPIRED','RENEWED')),
  term_months      INTEGER      NOT NULL CHECK (term_months IN (6,12)),
  effective_on     TIMESTAMP    NOT NULL,
  expires_on       TIMESTAMP    NOT NULL,
  limit_cents      BIGINT       NOT NULL CHECK (limit_cents > 0),
  deductible_cents BIGINT       NOT NULL CHECK (deductible_cents >= 0),
  premium_cents    BIGINT       NOT NULL CHECK (premium_cents >= 0),
  risk_score       INTEGER      NOT NULL DEFAULT 0,
  renewed_from_id  INTEGER      NULL,
  cancelled_on     TIMESTAMP    NULL,
  created_at       TIMESTAMP    NOT NULL,
  created_by       VARCHAR(40)  NULL,
  CHECK (expires_on > effective_on)
);
CREATE INDEX ix_policy_customer ON policy (customer_id);
CREATE INDEX ix_policy_expires ON policy (status_code, expires_on);

CREATE SEQUENCE seq_coverage START 1;
CREATE TABLE coverage (
  coverage_id     INTEGER     NOT NULL PRIMARY KEY,
  policy_id       INTEGER     NOT NULL REFERENCES policy(policy_id),
  coverage_code   VARCHAR(20) NOT NULL CHECK (coverage_code IN ('DWELLING','CONTENTS','LIABILITY','LOSS_OF_USE')),
  limit_cents     BIGINT      NOT NULL CHECK (limit_cents > 0),
  premium_cents   BIGINT      NOT NULL CHECK (premium_cents >= 0),
  UNIQUE (policy_id, coverage_code)
);

CREATE SEQUENCE seq_policy_event START 1;
CREATE TABLE policy_event (
  event_id      INTEGER      NOT NULL PRIMARY KEY,
  policy_id     INTEGER      NOT NULL REFERENCES policy(policy_id),
  event_type    VARCHAR(20)  NOT NULL CHECK (event_type IN ('QUOTE','BIND','ENDORSE','CANCEL','REINSTATE','RENEW','EXPIRE','REFER','DECIDE')),
  amount_cents  BIGINT       NOT NULL DEFAULT 0,
  detail        VARCHAR(300) NULL,
  created_at    TIMESTAMP    NOT NULL,
  created_by    VARCHAR(40)  NULL
);
CREATE INDEX ix_policy_event_policy ON policy_event (policy_id);

CREATE SEQUENCE seq_underwriting_referral START 1;
CREATE TABLE underwriting_referral (
  referral_id   INTEGER      NOT NULL PRIMARY KEY,
  policy_id     INTEGER      NOT NULL REFERENCES policy(policy_id),
  reason        VARCHAR(200) NOT NULL,
  status_code   VARCHAR(10)  NOT NULL CHECK (status_code IN ('OPEN','APPROVED','DECLINED')),
  decision_note VARCHAR(300) NULL,
  created_at    TIMESTAMP    NOT NULL,
  decided_by    VARCHAR(40)  NULL,
  decided_at    TIMESTAMP    NULL
);
CREATE INDEX ix_referral_status ON underwriting_referral (status_code);

-- ---------------------------------------------------------------- claims
CREATE SEQUENCE seq_claim START 1;
CREATE TABLE claim (
  claim_id      INTEGER      NOT NULL PRIMARY KEY,
  claim_no      VARCHAR(14)  NOT NULL UNIQUE,
  policy_id     INTEGER      NOT NULL REFERENCES policy(policy_id),
  loss_on       TIMESTAMP    NOT NULL,
  reported_on   TIMESTAMP    NOT NULL,
  cause_code    VARCHAR(20)  NOT NULL CHECK (cause_code IN ('FIRE','WATER','WIND','THEFT','LIABILITY','OTHER')),
  description   VARCHAR(400) NOT NULL,
  status_code   VARCHAR(12)  NOT NULL CHECK (status_code IN ('OPEN','INVESTIGATING','APPROVED','DENIED','CLOSED')),
  fraud_score   INTEGER      NOT NULL DEFAULT 0,
  fraud_status  VARCHAR(10)  NOT NULL DEFAULT 'NONE' CHECK (fraud_status IN ('NONE','FLAGGED','CLEARED','CONFIRMED')),
  assigned_to   VARCHAR(40)  NULL,
  closed_at     TIMESTAMP    NULL,
  created_by    VARCHAR(40)  NULL,
  created_at    TIMESTAMP    NOT NULL
);
CREATE INDEX ix_claim_policy ON claim (policy_id);
CREATE INDEX ix_claim_status ON claim (status_code);

CREATE SEQUENCE seq_claim_reserve START 1;
CREATE TABLE claim_reserve (
  reserve_id    INTEGER     NOT NULL PRIMARY KEY,
  claim_id      INTEGER     NOT NULL REFERENCES claim(claim_id),
  reserve_type  VARCHAR(12) NOT NULL CHECK (reserve_type IN ('INDEMNITY','EXPENSE')),
  amount_cents  BIGINT      NOT NULL CHECK (amount_cents >= 0),
  set_at        TIMESTAMP   NOT NULL,
  set_by        VARCHAR(40) NULL
);
CREATE INDEX ix_reserve_claim ON claim_reserve (claim_id);

CREATE SEQUENCE seq_claim_payment START 1;
CREATE TABLE claim_payment (
  payment_id    INTEGER      NOT NULL PRIMARY KEY,
  claim_id      INTEGER      NOT NULL REFERENCES claim(claim_id),
  amount_cents  BIGINT       NOT NULL CHECK (amount_cents > 0),
  payee         VARCHAR(80)  NOT NULL,
  check_ref     VARCHAR(20)  NULL,
  paid_at       TIMESTAMP    NOT NULL,
  paid_by       VARCHAR(40)  NULL
);
CREATE INDEX ix_claim_payment_claim ON claim_payment (claim_id);

CREATE SEQUENCE seq_claim_activity START 1;
CREATE TABLE claim_activity (
  activity_id   INTEGER      NOT NULL PRIMARY KEY,
  claim_id      INTEGER      NOT NULL REFERENCES claim(claim_id),
  note          VARCHAR(400) NOT NULL,
  created_at    TIMESTAMP    NOT NULL,
  created_by    VARCHAR(40)  NULL
);
CREATE INDEX ix_claim_activity_claim ON claim_activity (claim_id);

CREATE SEQUENCE seq_recovery START 1;
CREATE TABLE recovery (
  recovery_id   INTEGER      NOT NULL PRIMARY KEY,
  claim_id      INTEGER      NOT NULL REFERENCES claim(claim_id),
  source_name   VARCHAR(80)  NOT NULL,
  amount_cents  BIGINT       NOT NULL CHECK (amount_cents > 0),
  received_at   TIMESTAMP    NOT NULL
);

CREATE SEQUENCE seq_fraud_flag START 1;
CREATE TABLE fraud_flag (
  flag_id      INTEGER      NOT NULL PRIMARY KEY,
  claim_id     INTEGER      NOT NULL REFERENCES claim(claim_id),
  rule_code    VARCHAR(30)  NOT NULL,
  points       INTEGER      NOT NULL CHECK (points > 0),
  detail       VARCHAR(200) NULL,
  created_at   TIMESTAMP    NOT NULL
);
CREATE INDEX ix_fraud_flag_claim ON fraud_flag (claim_id);

-- ---------------------------------------------------------------- billing
CREATE SEQUENCE seq_invoice START 1;
CREATE TABLE invoice (
  invoice_id    INTEGER      NOT NULL PRIMARY KEY,
  invoice_no    VARCHAR(14)  NOT NULL UNIQUE,
  policy_id     INTEGER      NOT NULL REFERENCES policy(policy_id),
  amount_cents  BIGINT       NOT NULL CHECK (amount_cents > 0),
  due_on        TIMESTAMP    NOT NULL,
  status_code   VARCHAR(10)  NOT NULL CHECK (status_code IN ('OPEN','PAID','OVERDUE','VOID')),
  created_at    TIMESTAMP    NOT NULL
);
CREATE INDEX ix_invoice_due ON invoice (status_code, due_on);
CREATE INDEX ix_invoice_policy ON invoice (policy_id);

CREATE SEQUENCE seq_billing_payment START 1;
CREATE TABLE billing_payment (
  payment_id    INTEGER      NOT NULL PRIMARY KEY,
  invoice_id    INTEGER      NOT NULL REFERENCES invoice(invoice_id),
  amount_cents  BIGINT       NOT NULL CHECK (amount_cents > 0),
  method_code   VARCHAR(10)  NOT NULL CHECK (method_code IN ('CHECK','CARD','CASH','EFT')),
  reference     VARCHAR(30)  NULL,
  received_at   TIMESTAMP    NOT NULL,
  received_by   VARCHAR(40)  NULL
);
CREATE INDEX ix_billing_payment_invoice ON billing_payment (invoice_id);

CREATE SEQUENCE seq_refund START 1;
CREATE TABLE refund (
  refund_id     INTEGER      NOT NULL PRIMARY KEY,
  policy_id     INTEGER      NOT NULL REFERENCES policy(policy_id),
  amount_cents  BIGINT       NOT NULL CHECK (amount_cents > 0),
  reason        VARCHAR(200) NOT NULL,
  status_code   VARCHAR(10)  NOT NULL CHECK (status_code IN ('REQUESTED','APPROVED','REJECTED')),
  requested_by  VARCHAR(40)  NULL,
  approved_by   VARCHAR(40)  NULL,
  created_at    TIMESTAMP    NOT NULL
);

CREATE SEQUENCE seq_commission START 1;
CREATE TABLE commission (
  commission_id  INTEGER     NOT NULL PRIMARY KEY,
  policy_id      INTEGER     NOT NULL REFERENCES policy(policy_id),
  agent_code     VARCHAR(12) NOT NULL,
  amount_cents   BIGINT      NOT NULL CHECK (amount_cents >= 0),
  status_code    VARCHAR(10) NOT NULL CHECK (status_code IN ('ACCRUED','PAID','VOID')),
  accrued_at     TIMESTAMP   NOT NULL
);

-- ---------------------------------------------------------------- reinsurance
CREATE SEQUENCE seq_treaty START 1;
CREATE TABLE treaty (
  treaty_id       INTEGER      NOT NULL PRIMARY KEY,
  treaty_code     VARCHAR(12)  NOT NULL UNIQUE,
  name            VARCHAR(80)  NOT NULL,
  retention_cents BIGINT       NOT NULL CHECK (retention_cents >= 0),
  limit_cents     BIGINT       NOT NULL CHECK (limit_cents > 0),
  share_bp        INTEGER      NOT NULL CHECK (share_bp BETWEEN 1 AND 10000),
  effective_on    TIMESTAMP    NOT NULL
);

CREATE SEQUENCE seq_cession START 1;
CREATE TABLE cession (
  cession_id    INTEGER     NOT NULL PRIMARY KEY,
  treaty_id     INTEGER     NOT NULL REFERENCES treaty(treaty_id),
  policy_id     INTEGER     NOT NULL REFERENCES policy(policy_id),
  ceded_cents   BIGINT      NOT NULL CHECK (ceded_cents >= 0),
  created_at    TIMESTAMP   NOT NULL,
  UNIQUE (treaty_id, policy_id)
);

-- ---------------------------------------------------------------- documents, correspondence, tasks
CREATE SEQUENCE seq_document START 1;
CREATE TABLE document (
  document_id    INTEGER      NOT NULL PRIMARY KEY,
  customer_id    INTEGER      NOT NULL REFERENCES customer(customer_id),
  claim_id       INTEGER      NULL REFERENCES claim(claim_id),
  file_name      VARCHAR(120) NOT NULL,
  content_type   VARCHAR(60)  NOT NULL,
  size_bytes     INTEGER      NOT NULL CHECK (size_bytes BETWEEN 1 AND 524288),
  sha256_hex     VARCHAR(64)  NOT NULL,
  stored_name    VARCHAR(80)  NOT NULL,
  uploaded_by    VARCHAR(40)  NULL,
  uploaded_at    TIMESTAMP    NOT NULL
);
CREATE INDEX ix_document_customer ON document (customer_id);

CREATE TABLE letter_template (
  template_code  VARCHAR(30)   NOT NULL PRIMARY KEY,
  title          VARCHAR(100)  NOT NULL,
  body           VARCHAR(2000) NOT NULL
);

CREATE SEQUENCE seq_correspondence START 1;
CREATE TABLE correspondence (
  corr_id        INTEGER       NOT NULL PRIMARY KEY,
  customer_id    INTEGER       NOT NULL REFERENCES customer(customer_id),
  template_code  VARCHAR(30)   NOT NULL REFERENCES letter_template(template_code),
  rendered_text  VARCHAR(2000) NOT NULL,
  created_at     TIMESTAMP     NOT NULL,
  created_by     VARCHAR(40)   NULL
);

CREATE SEQUENCE seq_task START 1;
CREATE TABLE task (
  task_id        INTEGER      NOT NULL PRIMARY KEY,
  title          VARCHAR(120) NOT NULL,
  task_kind      VARCHAR(20)  NOT NULL,
  status_code    VARCHAR(10)  NOT NULL CHECK (status_code IN ('OPEN','DONE')),
  due_on         TIMESTAMP    NOT NULL,
  assigned_to    VARCHAR(40)  NULL,
  related_type   VARCHAR(20)  NULL,
  related_id     INTEGER      NULL,
  created_at     TIMESTAMP    NOT NULL,
  completed_at   TIMESTAMP    NULL
);
CREATE INDEX ix_task_status ON task (status_code, due_on);
