terraform {
  required_version = ">= 1.17.0"
  required_providers {
    azurerm = {
      source  = "hashicorp/azurerm"
      version = "~> 5.15"
    }
  }
  # No backend on purpose: nothing here is ever applied (see infra/README.md).
}

provider "azurerm" {
  features {}
}
