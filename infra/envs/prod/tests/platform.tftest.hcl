# Runs against a mocked provider: no Azure login, nothing is created.

mock_provider "azurerm" {
  source = "../../tests/mocks"
}

run "resources_carry_the_environment_name" {
  assert {
    condition     = output.resource_group_name == "vivara-prod-rg"
    error_message = "Resources must carry the environment name."
  }
}
