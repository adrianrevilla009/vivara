# Learning note: the preview

- **An origin is more than a name.** The address of each forwarded port is an origin of its own behind a sign-in of its own. A background request to another
  one gets a login page instead of an answer, so an app and its identity provider have to share one origin there.
- **An issuer is a name, not a route.** Tokens name the public address of Keycloak, and services compare it letter by letter, but they fetch
  the keys from inside the cluster. So the public address can change without a way back in from outside.
- **cgroups.** Linux limits memory and processors with them, in two versions. New kubelets refuse version 1 unless told otherwise, and a host you
  do not own may still have it.
- **Read a script while it runs, and it changes under you.** Bash reads a script bit by bit. Replacing the file by renaming a new one keeps
  the old one alive for whoever is reading it.
