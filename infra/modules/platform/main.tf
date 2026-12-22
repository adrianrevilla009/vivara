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
