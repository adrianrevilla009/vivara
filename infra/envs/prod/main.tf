# Production: three zones, private registry, longer log retention.

module "platform" {
  source = "../../modules/platform"

  environment      = "prod"
  location         = "spaincentral"
  address_space    = "10.20.0.0/16"
  private_registry = true

  logs = {
    retention_days = 90
    daily_quota_gb = 10
  }

  cluster = {
    kubernetes_version = "1.36"
    sku_tier           = "Standard"
    node_pool = {
      vm_size   = "Standard_D4as_v5"
      min_count = 3
      max_count = 9
      zones     = ["1", "2", "3"]
    }
  }
}
