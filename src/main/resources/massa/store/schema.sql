-- Esquema do MASSA (roteiro, secao 2.5). Executado a cada abertura; idempotente.
CREATE TABLE IF NOT EXISTS run (
  run_id        VARCHAR PRIMARY KEY,
  started_at    TIMESTAMP NOT NULL,
  finished_at   TIMESTAMP,
  massa_version VARCHAR NOT NULL,
  genome_build  VARCHAR NOT NULL,
  input_path    VARCHAR NOT NULL,
  input_sha256  VARCHAR NOT NULL,
  config_json   VARCHAR NOT NULL,
  status        VARCHAR NOT NULL
);
CREATE TABLE IF NOT EXISTS run_source (
  run_id         VARCHAR NOT NULL,
  source_name    VARCHAR NOT NULL,
  source_version VARCHAR NOT NULL,
  source_date    DATE,
  access_mode    VARCHAR NOT NULL,
  license        VARCHAR,
  PRIMARY KEY (run_id, source_name)
);
CREATE TABLE IF NOT EXISTS variant (
  run_id   VARCHAR NOT NULL,
  vkey     VARCHAR NOT NULL,
  chrom    VARCHAR NOT NULL,
  pos      INTEGER NOT NULL,
  ref      VARCHAR NOT NULL,
  alt      VARCHAR NOT NULL,
  input_id VARCHAR,
  filter   VARCHAR, qual DOUBLE, genotype VARCHAR,
  PRIMARY KEY (run_id, vkey)
);
CREATE INDEX IF NOT EXISTS variant_pos ON variant(run_id, chrom, pos);
CREATE TABLE IF NOT EXISTS annotation (
  run_id      VARCHAR NOT NULL,
  vkey        VARCHAR NOT NULL,
  source_name VARCHAR NOT NULL,
  field       VARCHAR NOT NULL,
  status      VARCHAR NOT NULL,
  value       VARCHAR,
  PRIMARY KEY (run_id, vkey, source_name, field)
);
CREATE TABLE IF NOT EXISTS annotation_cache (
  source_name    VARCHAR NOT NULL,
  source_version VARCHAR NOT NULL,
  vkey           VARCHAR NOT NULL,
  payload_json   VARCHAR NOT NULL,
  fetched_at     TIMESTAMP NOT NULL,
  PRIMARY KEY (source_name, source_version, vkey)
);
CREATE TABLE IF NOT EXISTS filter_result (
  run_id        VARCHAR NOT NULL,
  vkey          VARCHAR NOT NULL,
  passed        BOOLEAN NOT NULL,
  failed_filter VARCHAR,
  PRIMARY KEY (run_id, vkey)
);
CREATE TABLE IF NOT EXISTS evidence (
  run_id VARCHAR NOT NULL, vkey VARCHAR NOT NULL, code VARCHAR NOT NULL, pathogenic BOOLEAN,
  strength VARCHAR, state VARCHAR, points INTEGER, rationale VARCHAR, source_ids VARCHAR,
  PRIMARY KEY (run_id, vkey, code)
);
CREATE TABLE IF NOT EXISTS classification (
  run_id VARCHAR NOT NULL, vkey VARCHAR NOT NULL, points INTEGER,
  label VARCHAR, disclaimer VARCHAR NOT NULL, PRIMARY KEY (run_id, vkey)
);
CREATE TABLE IF NOT EXISTS ranking (
  run_id VARCHAR NOT NULL, vkey VARCHAR NOT NULL, rank INTEGER, score DOUBLE,
  components_json VARCHAR, missing_json VARCHAR, PRIMARY KEY (run_id, vkey)
);
CREATE TABLE IF NOT EXISTS genotype (
  run_id VARCHAR NOT NULL, vkey VARCHAR NOT NULL, sample VARCHAR NOT NULL, gt VARCHAR, dp INTEGER, gq INTEGER,
  PRIMARY KEY (run_id, vkey, sample)
);
CREATE TABLE IF NOT EXISTS enrichment (
  run_id VARCHAR NOT NULL, collection VARCHAR NOT NULL, term_id VARCHAR NOT NULL, description VARCHAR,
  k INTEGER, big_k INTEGER, n INTEGER, big_n INTEGER, ratio DOUBLE, p DOUBLE, q DOUBLE, genes VARCHAR,
  PRIMARY KEY (run_id, collection, term_id)
);
CREATE TABLE IF NOT EXISTS llm_audit (
  created_at TIMESTAMP NOT NULL, agent VARCHAR NOT NULL, run_id VARCHAR, vkey VARCHAR, model_id VARCHAR NOT NULL,
  is_local BOOLEAN NOT NULL, prompt_sha256 VARCHAR NOT NULL, prompt_chars INTEGER NOT NULL, prompt_text VARCHAR,
  response_text VARCHAR, input_tokens INTEGER, output_tokens INTEGER, millis BIGINT, accepted BOOLEAN NOT NULL,
  reject_reason VARCHAR
);
CREATE TABLE IF NOT EXISTS llm_literature (
  run_id VARCHAR NOT NULL, vkey VARCHAR NOT NULL, claim VARCHAR NOT NULL, pmids VARCHAR NOT NULL,
  verified BOOLEAN NOT NULL, status VARCHAR NOT NULL
);
CREATE TABLE IF NOT EXISTS llm_draft (
  run_id VARCHAR NOT NULL, vkey VARCHAR NOT NULL, json VARCHAR NOT NULL, status VARCHAR NOT NULL,
  reviewer VARCHAR, reviewed_at TIMESTAMP, edited_text VARCHAR, PRIMARY KEY (run_id, vkey)
);
