# Development: smallest sizes, public registry endpoint, no uptime guarantee.

module "platform" {
  source = "../../modules/platform"

  environment      = "dev"
  location         = "spaincentral"
  address_space    = "10.10.0.0/16"
  private_registry = false

  logs = {
    retention_days = 30
    daily_quota_gb = 1
  }

  cluster = {
    kubernetes_version = "1.36"
    sku_tier           = "Free"
    node_pool = {
      vm_size   = "Standard_D2as_v5"
      min_count = 1
      max_count = 3
      zones     = ["1"]
    }
  }
}
