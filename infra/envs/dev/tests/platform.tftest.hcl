# Runs against a mocked provider: no Azure login, nothing is created.

mock_provider "azurerm" {
  source = "../../tests/mocks"
}

run "resources_carry_the_environment_name" {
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
    environment   = "dev"
    location      = "eastus"
    address_space = "10.10.0.0/16"
    logs          = { retention_days = 30, daily_quota_gb = 1 }
  }

  expect_failures = [var.location]
}
