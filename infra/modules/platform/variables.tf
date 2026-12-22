variable "environment" {
  description = "Environment name, part of every resource name."
  type        = string

  validation {
    condition     = contains(["dev", "prod"], var.environment)
    error_message = "environment must be dev or prod."
  }
}

variable "location" {
  description = "Azure region. Health data stays in the EU."
  type        = string

  validation {
    condition     = contains(["spaincentral", "westeurope", "northeurope", "francecentral", "germanywestcentral", "swedencentral"], var.location)
    error_message = "location must be a region in the European Union."
  }
}

variable "address_space" {
  description = "CIDR block of the virtual network."
  type        = string
}

variable "private_registry" {
  description = "Whether the registry closes public access (Premium tier)."
  type        = bool
}

variable "logs" {
  description = "Log retention and daily ingestion cap."
  type = object({
    retention_days = number
    daily_quota_gb = number
  })
}

variable "cluster" {
  description = "Kubernetes version, tier and node pool."
  type = object({
    kubernetes_version = string
    sku_tier           = string
    node_pool = object({
      vm_size   = string
      min_count = number
      max_count = number
      zones     = list(string)
    })
  })
}
