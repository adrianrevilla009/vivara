# Rules for every module and environment; run through `task iac:check`.
config {
  call_module_type = "local"
}

plugin "terraform" {
  enabled = true
  preset  = "all"
}

plugin "azurerm" {
  enabled = true
  version = "0.33.0"
  source  = "github.com/terraform-linters/tflint-ruleset-azurerm"
}

# Every module here is private to the repository; one versions.tf per module is enough.
rule "terraform_standard_module_structure" {
  enabled = false
}
