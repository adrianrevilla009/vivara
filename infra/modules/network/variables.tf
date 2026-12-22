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

variable "address_space" {
  description = "CIDR block of the virtual network, at least a /20."
  type        = string

  validation {
    condition     = can(cidrsubnet(var.address_space, 0, 0)) && try(tonumber(split("/", var.address_space)[1]), 32) <= 20
    error_message = "address_space must be a CIDR block of /20 or larger."
  }
}

variable "private_dns_zones" {
  description = "Private DNS zones linked to the network, keyed by a short name."
  type        = map(string)
}
