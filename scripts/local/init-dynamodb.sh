#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

# Load local environment variables.
if [[ -f .env ]]; then
  set -a
  source .env
  set +a
fi

export AWS_ACCESS_KEY_ID="${TEAM_PULSE_LOCAL_AWS_ACCESS_KEY_ID:-test}"
export AWS_SECRET_ACCESS_KEY="${TEAM_PULSE_LOCAL_AWS_SECRET_ACCESS_KEY:-test}"
export AWS_DEFAULT_REGION="${TEAM_PULSE_LOCAL_AWS_REGION:-ap-south-1}"

ENDPOINT="${DYNAMODB_ENDPOINT:-http://localhost:8000}"
TABLE="${INSIGHT_DYNAMODB_TABLE:-teampulse-insight}"

echo "Checking DynamoDB table: $TABLE"

if aws dynamodb describe-table \
  --table-name "$TABLE" \
  --endpoint-url "$ENDPOINT" >/dev/null 2>&1; then
  echo "Table already exists. Skipping creation."
else
  echo "Table missing. Creating $TABLE..."

  aws dynamodb create-table \
    --table-name "$TABLE" \
    --attribute-definitions \
      AttributeName=PK,AttributeType=S \
      AttributeName=SK,AttributeType=S \
    --key-schema \
      AttributeName=PK,KeyType=HASH \
      AttributeName=SK,KeyType=RANGE \
    --billing-mode PAY_PER_REQUEST \
    --endpoint-url "$ENDPOINT"

  echo "Waiting for table to become ACTIVE..."

  aws dynamodb wait table-exists \
    --table-name "$TABLE" \
    --endpoint-url "$ENDPOINT"
fi

STATUS="$(aws dynamodb describe-table \
  --table-name "$TABLE" \
  --endpoint-url "$ENDPOINT" \
  --query 'Table.TableStatus' \
  --output text)"

echo "DynamoDB table $TABLE status: $STATUS"
