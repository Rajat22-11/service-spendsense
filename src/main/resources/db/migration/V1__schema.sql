CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         TEXT        NOT NULL,
    password_hash TEXT        NOT NULL,
    display_name  TEXT        NOT NULL,
    role          TEXT        NOT NULL,              -- USER, ADMIN
    active        BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX users_email_key ON users (lower(email));

CREATE TABLE mailbox (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    mailbox_id TEXT   NOT NULL UNIQUE
);

CREATE TABLE account (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name         TEXT   NOT NULL,
    bank         TEXT   NOT NULL,
    instrument   TEXT   NOT NULL,                    -- BANK_ACCOUNT, CREDIT_CARD
    last4        TEXT   NOT NULL,
    card_product TEXT,
    UNIQUE (user_id, bank, instrument, last4),
    UNIQUE (id, user_id)
);

CREATE TABLE category (
    id      BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name    TEXT   NOT NULL,
    kind    TEXT   NOT NULL,                         -- EXPENSE, INCOME
    UNIQUE (user_id, name),
    UNIQUE (id, user_id)
);

CREATE TABLE txn (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    account_id        BIGINT,
    category_id       BIGINT,
    kind              TEXT           NOT NULL,       -- EXPENSE, INCOME, REFUND, TRANSFER
    direction         TEXT           NOT NULL,       -- DEBIT, CREDIT
    status            TEXT           NOT NULL,       -- NEW, REVIEWED, IGNORED
    source            TEXT           NOT NULL,       -- BANK, MANUAL
    amount            NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    txn_date          DATE           NOT NULL,
    occurred_at       TIMESTAMPTZ,
    channel           TEXT,                          -- UPI, CARD, NEFT; null for manual rows
    counterparty_name TEXT,
    counterparty_vpa  TEXT,
    reference_no      TEXT,
    note              TEXT,
    dedupe_key        TEXT,                          -- null for manual rows
    rule_id           TEXT,
    matched_text      TEXT,
    version           BIGINT         NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL,
    updated_at        TIMESTAMPTZ    NOT NULL,
    UNIQUE (user_id, dedupe_key),
    UNIQUE (id, user_id),
    FOREIGN KEY (account_id, user_id) REFERENCES account (id, user_id),
    FOREIGN KEY (category_id, user_id) REFERENCES category (id, user_id)
);
CREATE INDEX txn_user_date_idx ON txn (user_id, txn_date);
CREATE INDEX txn_user_status_idx ON txn (user_id, status);

CREATE TABLE friend (
    id      BIGSERIAL PRIMARY KEY,
    user_id BIGINT  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name    TEXT    NOT NULL,
    active  BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE (user_id, name),
    UNIQUE (id, user_id)
);

CREATE TABLE split (
    id        BIGSERIAL PRIMARY KEY,
    user_id   BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    txn_id    BIGINT         NOT NULL,
    friend_id BIGINT         NOT NULL,
    amount    NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    UNIQUE (txn_id, friend_id),
    FOREIGN KEY (txn_id, user_id) REFERENCES txn (id, user_id) ON DELETE CASCADE,
    FOREIGN KEY (friend_id, user_id) REFERENCES friend (id, user_id)
);
CREATE INDEX split_user_friend_idx ON split (user_id, friend_id);

CREATE TABLE settlement (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    friend_id  BIGINT         NOT NULL,
    txn_id     BIGINT,
    amount     NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    settled_on DATE           NOT NULL,
    note       TEXT,
    UNIQUE (txn_id, friend_id),
    FOREIGN KEY (txn_id, user_id) REFERENCES txn (id, user_id),
    FOREIGN KEY (friend_id, user_id) REFERENCES friend (id, user_id)
);
CREATE INDEX settlement_user_friend_idx ON settlement (user_id, friend_id);

CREATE TABLE card_statement (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    dedupe_key   TEXT           NOT NULL,
    account_id   BIGINT,
    card_product TEXT           NOT NULL,
    period       TEXT           NOT NULL,            -- yyyy-MM
    total_due    NUMERIC(14, 2) NOT NULL,
    minimum_due  NUMERIC(14, 2) NOT NULL,
    due_date     DATE           NOT NULL,
    UNIQUE (user_id, dedupe_key),
    FOREIGN KEY (account_id, user_id) REFERENCES account (id, user_id)
);

CREATE TABLE ingestion_failure (
    id            BIGSERIAL PRIMARY KEY,
    reason        TEXT        NOT NULL,              -- INVALID_EVENT, UNKNOWN_MAILBOX, UNEXPECTED_ERROR
    detail        TEXT        NOT NULL,
    mailbox_id    TEXT,
    payload       TEXT,
    topic         TEXT        NOT NULL,
    partition_no  INTEGER     NOT NULL,
    record_offset BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    UNIQUE (topic, partition_no, record_offset)
);
