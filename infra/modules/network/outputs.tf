output "node_subnet_id" {
  description = "Subnet for the cluster nodes."
  value       = azurerm_subnet.nodes.id
}

output "private_endpoint_subnet_id" {
  description = "Subnet for private endpoints."
  value       = azurerm_subnet.private_endpoints.id
}

output "private_dns_zone_ids" {
  description = "Private DNS zone ids by the key given in private_dns_zones."
  value       = { for key, zone in azurerm_private_dns_zone.this : key => zone.id }
}
