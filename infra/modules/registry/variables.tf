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

variable "private_endpoint" {
  description = "Private endpoint placement. When set, the registry uses the Premium tier and closes public access."
  type = object({
    subnet_id   = string
    dns_zone_id = string
  })
  default = null
}
