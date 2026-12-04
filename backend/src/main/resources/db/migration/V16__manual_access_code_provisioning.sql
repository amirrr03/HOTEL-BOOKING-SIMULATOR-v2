ALTER TABLE access_credential ADD COLUMN provisioned_at TIMESTAMPTZ;
CREATE INDEX access_credential_provisioning_idx ON access_credential(release_at)
    WHERE provisioned_at IS NULL AND revoked_at IS NULL;
