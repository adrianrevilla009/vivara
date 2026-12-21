#!/usr/bin/env bash
# Creates the gateway's TLS secret for *.vivara.localhost before Envoy Gateway
# is installed (the stack runs it with STACK_CONTEXT and STACK_NAMESPACE).
# With mkcert installed the certificate is trusted by local browsers; without
# it (CI) a self-signed certificate is used. Keys stay in .cache/tls, which is
# ignored by Git.
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }

# k3s installs the Gateway API CRDs and its safe-upgrade policy from a
# packaged Helm chart at start-up. Installing ours while that job still runs
# races on the same objects, so wait for it (it may not exist on other k3s).
for _ in $(seq 1 30); do
  k -n kube-system get job helm-install-gateway-api-crd >/dev/null 2>&1 && break
  sleep 2
done
if k -n kube-system get job helm-install-gateway-api-crd >/dev/null 2>&1; then
  k -n kube-system wait --for=condition=complete job/helm-install-gateway-api-crd --timeout=300s
fi

k -n "$namespace" get secret vivara-local-tls >/dev/null 2>&1 && exit 0

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)
dir="$repo_root/.cache/tls"
mkdir -p "$dir"
chmod 700 "$dir"
cert="$dir/vivara.localhost.pem" key="$dir/vivara.localhost-key.pem"
if [[ ! -s $cert || ! -s $key ]]; then
  if command -v mkcert >/dev/null; then
    mkcert -cert-file "$cert" -key-file "$key" "*.vivara.localhost" vivara.localhost
  else
    echo "mkcert not found: using a self-signed certificate" >&2
    openssl req -x509 -newkey rsa:2048 -nodes -days 365 -subj "/CN=vivara.localhost" \
      -addext "subjectAltName=DNS:*.vivara.localhost,DNS:vivara.localhost" \
      -keyout "$key" -out "$cert" 2>/dev/null
  fi
fi
k -n "$namespace" create secret tls vivara-local-tls --cert "$cert" --key "$key"
