#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export PATH="$PATH:/Applications/Docker.app/Contents/Resources/bin"
CLUSTER=loot
SERVICES="auth-service market-service item-service wallet-service"
SECRETS=k8s/.secrets
mkdir -p "$SECRETS"
chmod 700 "$SECRETS"

[ -f "$SECRETS/jwt-private.pem" ] || openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$SECRETS/jwt-private.pem" 2>/dev/null
[ -f "$SECRETS/admin-password" ] || openssl rand -base64 18 | tr -d '\n' > "$SECRETS/admin-password"
chmod 600 "$SECRETS"/*

./mvnw -q -DskipTests package
for s in $SERVICES; do
  docker build -q --build-arg SERVICE="$s" -t "loot/$s:dev" . >/dev/null
done

kind get clusters | grep -qx "$CLUSTER" || kind create cluster --config k8s/kind-config.yaml
for s in $SERVICES; do
  kind load docker-image "loot/$s:dev" --name "$CLUSTER"
done

kubectl apply -f k8s/namespace.yaml
kubectl -n loot create secret generic jwt-signing-key --from-file=jwt-private.pem="$SECRETS/jwt-private.pem" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n loot create secret generic admin-credentials --from-file=ADMIN_PASSWORD="$SECRETS/admin-password" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -k k8s
kubectl -n loot rollout restart deployment $SERVICES >/dev/null
kubectl -n loot rollout status statefulset/postgres --timeout=180s
kubectl -n loot rollout status deployment/kafka --timeout=180s
kubectl -n loot rollout status deployment/redis --timeout=120s
for s in $SERVICES; do
  kubectl -n loot rollout status "deployment/$s" --timeout=300s
done
kubectl -n loot get pods
echo "admin password: $(cat "$SECRETS/admin-password")"
