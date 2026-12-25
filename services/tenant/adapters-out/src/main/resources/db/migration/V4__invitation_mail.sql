-- Which mails left in the last day, so that nobody fills a mailbox by inviting and revoking again and again.
-- The address is a fingerprint, and rows go after that day.
CREATE TABLE invitation_mail (
  tenant_id uuid        NOT NULL,
  address   text        NOT NULL,
  sent_at   timestamptz NOT NULL
);
CREATE INDEX invitation_mail_tenant ON invitation_mail (tenant_id, sent_at);
ALTER TABLE invitation_mail ENABLE ROW LEVEL SECURITY;
ALTER TABLE invitation_mail FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON invitation_mail USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
