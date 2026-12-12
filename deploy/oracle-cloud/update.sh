#!/usr/bin/env bash
# Pull the latest code from a branch (default: staging) and rebuild the backend.
#   bash update.sh            # staging
#   bash update.sh master     # another branch
set -euo pipefail
BRANCH="${1:-staging}"
cd "$(dirname "$0")"
git fetch origin "$BRANCH"
git checkout "$BRANCH"
git pull --ff-only origin "$BRANCH"
docker compose up -d --build app
docker image prune -f >/dev/null
echo "Updated to $(git log --oneline -1). Follow logs with: docker compose logs -f app"
