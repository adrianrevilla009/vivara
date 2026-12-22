output "id" {
  description = "Key Vault id, the scope for secret permissions."
  value       = azurerm_key_vault.this.id
}

output "public_network_access_enabled" {
  description = "Whether the vault is reachable from the internet."
  value       = azurerm_key_vault.this.public_network_access_enabled
}
