output "exposure" {
  description = "What is reachable from the internet."
  value       = module.platform.exposure
}

output "resource_group_name" {
  description = "Resource group of the environment."
  value       = module.platform.resource_group_name
}
