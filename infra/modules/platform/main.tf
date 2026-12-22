# The Azure estate of one environment, composed from the modules next to this
# one. Environments differ only in the values they pass.

locals {
  name = "vivara-${var.environment}"
  tags = {
    application = "vivara"
    environment = var.environment
    managed-by  = "terraform"
  }
}

data "azurerm_client_config" "current" {}

resource "azurerm_resource_group" "this" {
  name     = "${local.name}-rg"
  location = var.location
  tags     = local.tags
}

module "network" {
  source = "../network"

  name                = local.name
  location            = var.location
  resource_group_name = azurerm_resource_group.this.name
  tags                = local.tags
  address_space       = var.address_space
  private_dns_zones = {
    vault    = "privatelink.vaultcore.azure.net"
    registry = "privatelink.azurecr.io"
  }
}

module "observability" {
  source = "../observability"

  name                = local.name
  location            = var.location
  resource_group_name = azurerm_resource_group.this.name
  tags                = local.tags
  retention_days      = var.logs.retention_days
  daily_quota_gb      = var.logs.daily_quota_gb
}

module "registry" {
  source = "../registry"

  name                = local.name
  location            = var.location
  resource_group_name = azurerm_resource_group.this.name
  tags                = local.tags
  private_endpoint = var.private_registry ? {
    subnet_id   = module.network.private_endpoint_subnet_id
    dns_zone_id = module.network.private_dns_zone_ids["registry"]
  } : null
}

module "key_vault" {
  source = "../key-vault"

  name                = local.name
  location            = var.location
  resource_group_name = azurerm_resource_group.this.name
  tags                = local.tags
  tenant_id           = data.azurerm_client_config.current.tenant_id
  workspace_id        = module.observability.workspace_id
  private_endpoint = {
    subnet_id   = module.network.private_endpoint_subnet_id
    dns_zone_id = module.network.private_dns_zone_ids["vault"]
  }
}

module "aks" {
  source = "../aks"

  name                = local.name
  location            = var.location
  resource_group_name = azurerm_resource_group.this.name
  tags                = local.tags
  kubernetes_version  = var.cluster.kubernetes_version
  sku_tier            = var.cluster.sku_tier
  node_pool           = var.cluster.node_pool
  node_subnet_id      = module.network.node_subnet_id
  registry_id         = module.registry.id
  workspace_id        = module.observability.workspace_id
  tenant_id           = data.azurerm_client_config.current.tenant_id
}
