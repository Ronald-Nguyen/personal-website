#!/usr/bin/env bash
# Pins a demo to a new commit of its own repository.
#
# Usage: bash demos/bump-ref.sh <pokedex|couplebubble> <40-character commit hash>
#
# The pinned commits live in frontend/Dockerfile (ARG POKEDEX_REF / COUPLEBUBBLE_REF),
# so a plain `docker compose up --build` always builds the version Git says it should.
# Used by .github/workflows/deploy.yml when a demo repository reports a new commit.
set -euo pipefail

demo="${1:-}"
ref="${2:-}"

case "$demo" in
  pokedex)      arg=POKEDEX_REF ;;
  couplebubble) arg=COUPLEBUBBLE_REF ;;
  *) echo "Unknown demo '$demo' (expected: pokedex or couplebubble)" >&2; exit 1 ;;
esac

if ! [[ "$ref" =~ ^[0-9a-f]{40}$ ]]; then
  echo "Not a full commit hash: '$ref'" >&2
  exit 1
fi

dockerfile="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../frontend/Dockerfile"

if ! grep -Eq "^ARG ${arg}=[0-9a-f]{40}$" "$dockerfile"; then
  echo "Line 'ARG ${arg}=<hash>' not found in $dockerfile" >&2
  exit 1
fi

sed -i -E "s/^(ARG ${arg}=)[0-9a-f]{40}$/\1${ref}/" "$dockerfile"
echo "${arg} -> ${ref}"
