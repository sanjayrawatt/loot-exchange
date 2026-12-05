#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export PATH="$PATH:/Applications/Docker.app/Contents/Resources/bin"
CLUSTER=loot

./mvnw -q -DskipTests package
for s in market-service item-service wallet-service; do
  docker build -q --build-arg SERVICE="$s" -t "loot/$s:dev" . >/dev/null
done

kind get clusters | grep -qx "$CLUSTER" || kind create cluster --config k8s/kind-config.yaml
for s in market-service item-service wallet-service; do
  kind load docker-image "loot/$s:dev" --name "$CLUSTER"
done

kubectl apply -k k8s
kubectl -n loot rollout restart deployment market-service item-service wallet-service >/dev/null
kubectl -n loot rollout status statefulset/postgres --timeout=180s
kubectl -n loot rollout status deployment/kafka --timeout=180s
for s in market-service item-service wallet-service; do
  kubectl -n loot rollout status "deployment/$s" --timeout=300s
done
kubectl -n loot get pods
