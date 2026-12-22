# Container registry. Pulls use managed identities, never the admin account.

locals {
  private = var.private_endpoint != null
}

resource "azurerm_container_registry" "this" {
  name                          = "${replace(var.name, "-", "")}acr"
  location                      = var.location
  resource_group_name           = var.resource_group_name
  sku                           = local.private ? "Premium" : "Basic"
  admin_enabled                 = false
  public_network_access_enabled = !local.private
  zone_redundancy_enabled       = local.private
  tags                          = var.tags
}

resource "azurerm_private_endpoint" "this" {
  count = local.private ? 1 : 0

  name                = "${var.name}-acr-pe"
  location            = var.location
  resource_group_name = var.resource_group_name
  subnet_id           = var.private_endpoint.subnet_id
  tags                = var.tags

  private_service_connection {
    name                           = "registry"
    private_connection_resource_id = azurerm_container_registry.this.id
    subresource_names              = ["registry"]
    is_manual_connection           = false
  }

  private_dns_zone_group {
    name                 = "registry"
    private_dns_zone_ids = [var.private_endpoint.dns_zone_id]
  }
}
