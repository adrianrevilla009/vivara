# Production: three zones, private registry, longer log retention.

module "platform" {
  source = "../../modules/platform"

  environment   = "prod"
  location      = "spaincentral"
  address_space = "10.20.0.0/16"

  logs = {
    retention_days = 90
    daily_quota_gb = 10
  }
}
