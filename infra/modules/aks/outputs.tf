output "oidc_issuer_url" {
  description = "Issuer that federated credentials for workload identity trust."
  value       = azurerm_kubernetes_cluster.this.oidc_issuer_url
}

output "private_cluster_enabled" {
  description = "Whether the API server is private."
  value       = azurerm_kubernetes_cluster.this.private_cluster_enabled
}

output "local_account_disabled" {
  description = "Whether static cluster credentials are disabled."
  value       = azurerm_kubernetes_cluster.this.local_account_disabled
}
