-- scope1090 MySQL 8.0 schema
-- All timestamps: BIGINT epoch milliseconds UTC (no DATETIME/TIMESTAMP -> no JDBC timezone conversion bugs)

CREATE DATABASE IF NOT EXISTS scope1090_data CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS scope1090_auth CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- ===================== scope1090_data =====================
USE scope1090_data;

-- 항적 이력. 파티션 테이블: 모든 UNIQUE/PK에 파티션 컬럼(ts_event_ms) 포함 필수, FK 사용 불가.
CREATE TABLE track_points (
  icao24       CHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '소문자 hex 6자',
  ts_event_ms  BIGINT  NOT NULL COMMENT '관측 시각 epoch ms UTC',
  ts_ingest_ms BIGINT  NOT NULL COMMENT '수집 시각 epoch ms UTC',
  lat          DOUBLE  NOT NULL,
  lon          DOUBLE  NOT NULL,
  alt_baro_ft  INT     NULL,
  alt_geom_ft  INT     NULL,
  gs_kt        FLOAT   NULL,
  track_deg    FLOAT   NULL,
  vrate_fpm    INT     NULL,
  on_ground    TINYINT(1) NULL,
  squawk       CHAR(4) CHARACTER SET ascii NULL,
  callsign     VARCHAR(8) CHARACTER SET ascii NULL,
  phase        VARCHAR(8) CHARACTER SET ascii NULL,
  flags        VARCHAR(64) CHARACTER SET ascii NULL,
  source       VARCHAR(16) CHARACTER SET ascii NOT NULL,
  sig_type     VARCHAR(16) CHARACTER SET ascii NULL COMMENT '신호 종류(adsb_icao, adsb_icao_nt, mlat 등)',
  late         TINYINT(1) NOT NULL DEFAULT 0 COMMENT '늦게 도착한 점',
  PRIMARY KEY (icao24, ts_event_ms)
) ENGINE=InnoDB
PARTITION BY RANGE (ts_event_ms) (
  PARTITION p20261213 VALUES LESS THAN (1797206400000) COMMENT='2026-12-13 UTC',
  PARTITION p20261214 VALUES LESS THAN (1797292800000) COMMENT='2026-12-14 UTC',
  PARTITION p20261215 VALUES LESS THAN (1797379200000) COMMENT='2026-12-15 UTC',
  PARTITION p20261216 VALUES LESS THAN (1797465600000) COMMENT='2026-12-16 UTC',
  PARTITION p20261217 VALUES LESS THAN (1797552000000) COMMENT='2026-12-17 UTC',
  PARTITION p20261218 VALUES LESS THAN (1797638400000) COMMENT='2026-12-18 UTC',
  PARTITION p20261219 VALUES LESS THAN (1797724800000) COMMENT='2026-12-19 UTC',
  PARTITION p20261220 VALUES LESS THAN (1797811200000) COMMENT='2026-12-20 UTC',
  PARTITION p20261221 VALUES LESS THAN (1797897600000) COMMENT='2026-12-21 UTC',
  PARTITION pmax VALUES LESS THAN MAXVALUE
);

CREATE TABLE flight_events (
  event_id     VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  type         VARCHAR(24) CHARACTER SET ascii NOT NULL,
  icao24       CHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  callsign     VARCHAR(8) CHARACTER SET ascii NULL,
  ts_event_ms  BIGINT NOT NULL,
  lat          DOUBLE NULL,
  lon          DOUBLE NULL,
  airport_icao CHAR(4) CHARACTER SET ascii NULL,
  details      JSON NULL,
  PRIMARY KEY (event_id),
  KEY ix_ev_ts (ts_event_ms),
  KEY ix_ev_type_ts (type, ts_event_ms),
  KEY ix_ev_airport_ts (airport_icao, ts_event_ms),
  KEY ix_ev_icao_ts (icao24, ts_event_ms)
) ENGINE=InnoDB;

-- P5
CREATE TABLE event_analyses (
  id           BIGINT NOT NULL AUTO_INCREMENT,
  event_id     VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  summary      TEXT NOT NULL,
  claims       JSON NOT NULL COMMENT '[{field, value, source_call_id}]',
  model        VARCHAR(64) CHARACTER SET ascii NOT NULL,
  tokens_in    INT NULL,
  tokens_out   INT NULL,
  status       VARCHAR(12) CHARACTER SET ascii NOT NULL COMMENT 'OK/REJECTED/ERROR',
  created_ms   BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_analysis_event (event_id),
  CONSTRAINT fk_analysis_event FOREIGN KEY (event_id) REFERENCES flight_events(event_id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- ===================== scope1090_auth (P6) =====================
USE scope1090_auth;

CREATE TABLE users (
  id            BIGINT NOT NULL AUTO_INCREMENT,
  email         VARCHAR(254) CHARACTER SET ascii NOT NULL COMMENT '소문자 정규화 후 저장',
  password_hash VARCHAR(255) CHARACTER SET ascii NOT NULL,
  display_name  VARCHAR(50) NOT NULL,
  role          VARCHAR(10) CHARACTER SET ascii NOT NULL DEFAULT 'USER' COMMENT 'USER/ADMIN',
  created_ms    BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_users_email (email)
) ENGINE=InnoDB;

CREATE TABLE refresh_tokens (
  id         BIGINT NOT NULL AUTO_INCREMENT,
  user_id    BIGINT NOT NULL,
  token_hash CHAR(64) CHARACTER SET ascii NOT NULL COMMENT 'SHA-256 hex',
  family_id  CHAR(36) CHARACTER SET ascii NOT NULL COMMENT '재사용 탐지용',
  created_ms BIGINT NOT NULL,
  expires_ms BIGINT NOT NULL,
  used_ms    BIGINT NULL,
  revoked_ms BIGINT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_rt_hash (token_hash),
  KEY ix_rt_user (user_id),
  KEY ix_rt_family (family_id),
  CONSTRAINT fk_rt_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE agent_usage (
  user_id    BIGINT NOT NULL,
  usage_day  DATE NOT NULL,
  call_count INT NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, usage_day),
  CONSTRAINT fk_au_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE watch_items (
  id         BIGINT NOT NULL AUTO_INCREMENT,
  user_id    BIGINT NOT NULL,
  icao24     CHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '소문자 hex 6자',
  memo       VARCHAR(500) NULL COMMENT '작성자에게만 보임',
  created_ms BIGINT NOT NULL,
  updated_ms BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_wi_user_icao (user_id, icao24),
  KEY ix_wi_updated (updated_ms, id),
  CONSTRAINT fk_wi_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
