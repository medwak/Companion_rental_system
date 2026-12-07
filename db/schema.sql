-- CompanionLink schema (PostgreSQL)
-- Platonic companionship marketplace: clients request companions for a set duration and rate the service.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TYPE user_role AS ENUM ('client', 'companion', 'admin');
CREATE TYPE booking_status AS ENUM ('pending', 'accepted', 'declined', 'cancelled', 'completed');

CREATE TABLE users (
    id              BIGSERIAL PRIMARY KEY,
    full_name       VARCHAR(120) NOT NULL,
    email           VARCHAR(190) NOT NULL UNIQUE,
    phone           VARCHAR(30),
    password_hash   TEXT NOT NULL,
    role            user_role NOT NULL DEFAULT 'client',
    is_verified     BOOLEAN NOT NULL DEFAULT FALSE,   -- ID verified by admin
    is_suspended    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE api_tokens (
    token_hash  CHAR(64) PRIMARY KEY,                 -- sha256 of the bearer token
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE companion_profiles (
    user_id         BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    headline        VARCHAR(160) NOT NULL,
    bio             TEXT NOT NULL,
    city            VARCHAR(80) NOT NULL,
    hourly_rate     NUMERIC(10,2) NOT NULL CHECK (hourly_rate > 0),
    currency        CHAR(3) NOT NULL DEFAULT 'KES',
    activities      TEXT[] NOT NULL DEFAULT '{}',     -- e.g. walks, movies, city tour, conversation
    languages       TEXT[] NOT NULL DEFAULT '{}',
    is_available    BOOLEAN NOT NULL DEFAULT TRUE,
    avg_rating      NUMERIC(3,2) NOT NULL DEFAULT 0,
    review_count    INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE bookings (
    id                BIGSERIAL PRIMARY KEY,
    client_id         BIGINT NOT NULL REFERENCES users(id),
    companion_id      BIGINT NOT NULL REFERENCES companion_profiles(user_id),
    start_time        TIMESTAMPTZ NOT NULL,
    duration_hours    NUMERIC(4,1) NOT NULL CHECK (duration_hours >= 1 AND duration_hours <= 12),
    activity          VARCHAR(120) NOT NULL,
    meeting_place     VARCHAR(200) NOT NULL,          -- must be a public place
    notes             TEXT,
    total_amount      NUMERIC(10,2) NOT NULL,
    status            booking_status NOT NULL DEFAULT 'pending',
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (client_id <> companion_id)
);
CREATE INDEX idx_bookings_client ON bookings(client_id);
CREATE INDEX idx_bookings_companion ON bookings(companion_id, start_time);

CREATE TABLE reviews (
    id            BIGSERIAL PRIMARY KEY,
    booking_id    BIGINT NOT NULL UNIQUE REFERENCES bookings(id) ON DELETE CASCADE,  -- one review per booking
    client_id     BIGINT NOT NULL REFERENCES users(id),
    companion_id  BIGINT NOT NULL REFERENCES companion_profiles(user_id),
    rating        SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment       TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_reviews_companion ON reviews(companion_id);

CREATE TABLE messages (
    id          BIGSERIAL PRIMARY KEY,
    booking_id  BIGINT NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
    sender_id   BIGINT NOT NULL REFERENCES users(id),
    body        TEXT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE reports (
    id           BIGSERIAL PRIMARY KEY,
    reporter_id  BIGINT NOT NULL REFERENCES users(id),
    reported_id  BIGINT NOT NULL REFERENCES users(id),
    booking_id   BIGINT REFERENCES bookings(id),
    reason       TEXT NOT NULL,
    status       VARCHAR(20) NOT NULL DEFAULT 'open',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
