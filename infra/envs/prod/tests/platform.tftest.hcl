# Runs against a mocked provider: no Azure login, nothing is created.

mock_provider "azurerm" {
  source = "../../tests/mocks"
}

run "only_what_is_meant_to_be_public_is_public" {
  assert {
    condition     = output.exposure.registry_public == false
    error_message = "The prod registry has the wrong exposure."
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
    condition     = output.resource_group_name == "vivara-prod-rg"
    error_message = "Resources must carry the environment name."
  }
}
