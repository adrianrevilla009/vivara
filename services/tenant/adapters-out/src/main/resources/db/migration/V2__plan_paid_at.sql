-- When billing last had something to say about the plan: older news must not replace newer.
ALTER TABLE tenant ADD COLUMN plan_paid_at timestamptz;
