#!/bin/sh
set -eu

# Reutiliza a base de vulnerabilidades e exporta somente as imagens solicitadas.
scanner='aquasec/trivy@sha256:be1190afcb28352bfddc4ddeb71470835d16462af68d310f9f4bca710961a41e'
work=$(mktemp -d)
trap 'rm -f "$work/image.tar"; rmdir "$work"' EXIT
cache="${RUNNER_TEMP:-/tmp}/ecommerce-trivy-cache"
mkdir -p "$cache"
result=0
for image in "$@"; do
    docker save "$image" -o "$work/image.tar"
    echo "Verificando $image"
    docker run --rm -v "$work:/scan:ro" -v "$cache:/root/.cache/trivy" "$scanner" \
        image --input /scan/image.tar --timeout 15m --severity HIGH,CRITICAL --exit-code 1 --scanners vuln || result=1
done
exit "$result"
