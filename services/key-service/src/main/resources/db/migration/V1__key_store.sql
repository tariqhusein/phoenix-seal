CREATE TABLE device_keys (
    device_id      uuid      PRIMARY KEY,
    user_id        uuid      NOT NULL,
    registration_id int      NOT NULL CHECK (registration_id BETWEEN 1 AND 16383),
    identity_key   bytea     NOT NULL CHECK (octet_length(identity_key) = 32),
    signature_scheme text    NOT NULL CHECK (signature_scheme = 'xeddsa'),
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE signed_prekeys (
    device_id   uuid    NOT NULL,
    key_id      int     NOT NULL CHECK (key_id >= 0),
    public_key  bytea   NOT NULL CHECK (octet_length(public_key) = 32),
    signature   bytea   NOT NULL CHECK (octet_length(signature) = 64),
    created_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (device_id, key_id),
    FOREIGN KEY (device_id) REFERENCES device_keys(device_id)
);

CREATE TABLE one_time_prekeys (
    device_id   uuid    NOT NULL,
    key_id      int     NOT NULL CHECK (key_id >= 0),
    public_key  bytea   NOT NULL CHECK (octet_length(public_key) = 32),
    used_at     timestamptz,
    PRIMARY KEY (device_id, key_id),
    FOREIGN KEY (device_id) REFERENCES device_keys(device_id)
);

CREATE INDEX idx_device_keys_user_id ON device_keys(user_id);
CREATE INDEX idx_one_time_prekeys_unused ON one_time_prekeys(device_id) WHERE used_at IS NULL;
