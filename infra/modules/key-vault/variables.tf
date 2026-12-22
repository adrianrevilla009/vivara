variable "name" {
  description = "Name prefix of every resource, for example vivara-dev."
  type        = string
}

variable "location" {
  description = "Azure region."
  type        = string
}

variable "resource_group_name" {
  description = "Resource group that holds the resources."
  type        = string
}

variable "tags" {
  description = "Tags applied to every resource."
  type        = map(string)
}

variable "tenant_id" {
  description = "Microsoft Entra tenant that authenticates requests."
  type        = string
}

variable "workspace_id" {
  description = "Log Analytics workspace that receives the audit log."
  type        = string
}

variable "private_endpoint" {
  description = "Private endpoint placement."
  type = object({
    subnet_id   = string
    dns_zone_id = string
  })
}
