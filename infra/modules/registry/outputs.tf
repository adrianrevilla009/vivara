output "id" {
  description = "Registry id, the scope for pull permissions."
  value       = azurerm_container_registry.this.id
}

output "public_network_access_enabled" {
  description = "Whether the registry is reachable from the internet."
  value       = azurerm_container_registry.this.public_network_access_enabled
}
