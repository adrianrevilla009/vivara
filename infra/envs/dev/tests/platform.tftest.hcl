# Runs against a mocked provider: no Azure login, nothing is created.

mock_provider "azurerm" {
  source = "../../tests/mocks"
}

run "only_what_is_meant_to_be_public_is_public" {
  assert {
    condition     = output.exposure.registry_public == true
    error_message = "The dev registry has the wrong exposure."
  }
  assert {
    condition     = !output.exposure.vault_public
    error_message = "The key vault must not be reachable from the internet."
  }
  assert {
    condition     = output.exposure.api_private && output.exposure.no_local_accounts
    error_message = "The cluster API must be private and without local accounts."
  }
  assert {
    condition     = output.resource_group_name == "vivara-dev-rg"
    error_message = "Resources must carry the environment name."
  }
}

run "a_region_outside_the_eu_is_rejected" {
  command = plan

  module {
    source = "../../modules/platform"
  }

  variables {
    environment      = "dev"
    location         = "eastus"
    address_space    = "10.10.0.0/16"
    private_registry = false
    logs             = { retention_days = 30, daily_quota_gb = 1 }
    cluster = {
      kubernetes_version = "1.36"
      sku_tier           = "Free"
      node_pool          = { vm_size = "Standard_D2as_v5", min_count = 1, max_count = 3, zones = ["1"] }
    }
  }

  expect_failures = [var.location]
}
