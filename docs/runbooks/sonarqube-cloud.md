# Runbook: set up SonarQube Cloud (once, owner)

`pr-check` analyses every pull request with SonarQube Cloud and waits for its
quality gate. Until the token exists, the step is skipped with a notice.

1. Sign in at <https://sonarcloud.io> with GitHub and import the `vivara`
   repository under the free plan (free for public repositories).
2. Check that the organization key is `adrianrevilla009` and the project key
   `adrianrevilla009_vivara`; if they differ, change them in the root `pom.xml`.
3. In the project, open Administration, Analysis Method, and switch off
   Automatic Analysis: it conflicts with the analysis from CI.
4. Create a token (My Account, Security) and save it in GitHub under
   Settings, Secrets and variables, Actions, as `SONAR_TOKEN`.

The default quality gate ("Sonar way") already requires 80% coverage and at
most 3% duplication on new code.

To rotate: create a new token, replace the GitHub secret, revoke the old one.
