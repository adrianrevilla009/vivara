output "resource_group_name" {
  description = "Resource group of the environment."
  value       = azurerm_resource_group.this.name
}

output "oidc_issuer_url" {
  description = "Cluster issuer for workload identity."
  value       = module.aks.oidc_issuer_url
}

output "exposure" {
  description = "What is reachable from the internet; the tests check it."
  value = {
    registry_public   = module.registry.public_network_access_enabled
    vault_public      = module.key_vault.public_network_access_enabled
    api_private       = module.aks.private_cluster_enabled
    no_local_accounts = module.aks.local_account_disabled
  }
}
