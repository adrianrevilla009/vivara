# Development: smallest sizes, public registry endpoint, no uptime guarantee.

module "platform" {
  source = "../../modules/platform"

  environment   = "dev"
  location      = "spaincentral"
  address_space = "10.10.0.0/16"

  logs = {
    retention_days = 30
    daily_quota_gb = 1
  }
}
