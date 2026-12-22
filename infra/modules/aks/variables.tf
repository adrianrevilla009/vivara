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

variable "kubernetes_version" {
  description = "Kubernetes minor version, for example 1.36."
  type        = string
}

variable "sku_tier" {
  description = "Free (no uptime guarantee) or Standard."
  type        = string

  validation {
    condition     = contains(["Free", "Standard"], var.sku_tier)
    error_message = "sku_tier must be Free or Standard."
  }
}

variable "node_pool" {
  description = "Size and limits of the node pool."
  type = object({
    vm_size   = string
    min_count = number
    max_count = number
    zones     = list(string)
  })
}

variable "node_subnet_id" {
  description = "Subnet for the nodes."
  type        = string
}

variable "registry_id" {
  description = "Registry the nodes may pull from."
  type        = string
}

variable "workspace_id" {
  description = "Log Analytics workspace for the control-plane audit log."
  type        = string
}

variable "tenant_id" {
  description = "Microsoft Entra tenant for cluster sign-in."
  type        = string
}
