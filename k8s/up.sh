#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export PATH="$PATH:/Applications/Docker.app/Contents/Resources/bin"
CLUSTER=checkout

./mvnw -q -DskipTests package
for s in order-service inventory-service payment-service; do
  docker build -q --build-arg SERVICE="$s" -t "checkout/$s:dev" . >/dev/null
done

kind get clusters | grep -qx "$CLUSTER" || kind create cluster --config k8s/kind-config.yaml
for s in order-service inventory-service payment-service; do
  kind load docker-image "checkout/$s:dev" --name "$CLUSTER"
done

kubectl apply -k k8s
kubectl -n checkout rollout restart deployment order-service inventory-service payment-service >/dev/null
kubectl -n checkout rollout status statefulset/postgres --timeout=180s
kubectl -n checkout rollout status deployment/kafka --timeout=180s
for s in order-service inventory-service payment-service; do
  kubectl -n checkout rollout status "deployment/$s" --timeout=300s
done
kubectl -n checkout get pods
