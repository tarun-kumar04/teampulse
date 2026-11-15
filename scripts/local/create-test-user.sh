#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

ROLE="${1:-}"
if [[ ! "$ROLE" =~ ^(ADMIN|MANAGER|EMPLOYEE)$ ]]; then
  echo "Usage: $0 ADMIN|MANAGER|EMPLOYEE"
  exit 1
fi

if [[ ! -f .env ]]; then
  echo "Missing .env in project root."
  exit 1
fi

set -a
source .env
set +a
export SPRING_PROFILES_ACTIVE=local

ADMIN_ID_FILE=".local-test-users/admin-employee-id"
if [[ ! -s "$ADMIN_ID_FILE" ]]; then
  echo "Missing local ADMIN employee ID: $ADMIN_ID_FILE"
  exit 1
fi

ADMIN_ID="$(cat "$ADMIN_ID_FILE")"
HELPER="backend/habit-service/scripts/generate-local-token.py"

ADMIN_TOKEN="$(python3 "$HELPER" "$ADMIN_ID" --role ADMIN)"
ISSUER_SUBJECT="local:$(python3 -c 'import uuid; print(uuid.uuid4())')"

echo "Provisioning $ROLE..."

RESPONSE="$(curl --fail-with-body -sS \
  -X POST http://localhost:8081/v1/admin/employees \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{\"issuerSubject\":\"$ISSUER_SUBJECT\",\"roles\":[\"$ROLE\"],\"active\":true}")"

EMPLOYEE_ID="$(printf '%s' "$RESPONSE" | python3 -c \
  'import json,sys; print(json.load(sys.stdin)["employeeId"])')"

TOKEN="$(python3 "$HELPER" "$EMPLOYEE_ID" --role "$ROLE")"

umask 077
ROLE_LOWER="$(printf "%s" "$ROLE" | tr '[:upper:]' '[:lower:]')" 
TOKEN_FILE=".local-test-users/${ROLE_LOWER}-${EMPLOYEE_ID}.token"
printf '%s' "$TOKEN" > "$TOKEN_FILE"
chmod 600 "$TOKEN_FILE"

echo "$RESPONSE"
echo ""
echo "Token saved securely to: $TOKEN_FILE"
echo "Load it with:"
echo "TOKEN=\$(cat \"$TOKEN_FILE\")"
