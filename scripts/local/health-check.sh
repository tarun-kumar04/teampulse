#!/bin/bash

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"

services=(
    identity
    habit
    challenge
    event-tracking
    insight
    notification
)

ports=(8081 8082 8083 8084 8085 8086)

HEALTHY=0
UNHEALTHY=0

echo "=========================================="
echo "       TeamPulse Health Check"
echo "=========================================="

for i in "${!services[@]}"; do
    service="${services[$i]}"
    port="${ports[$i]}"
    url="http://localhost:$port/actuator/health"

    echo ""
    echo "Checking $service (port $port)..."

    response=$(curl -sS --max-time 5 -w "\n%{http_code}" "$url" 2>/dev/null)

    if [[ $? -ne 0 || -z "$response" ]]; then
        echo "STATUS: DOWN"
        echo "No response from service."
        ((UNHEALTHY++))
        continue
    fi

    http_code=$(echo "$response" | tail -n 1)
    body=$(echo "$response" | sed '$d')

    if [[ "$http_code" == "200" ]] && echo "$body" | grep -q '"status"[[:space:]]*:[[:space:]]*"UP"'; then
        echo "STATUS: UP"
        echo "HTTP: $http_code"
        echo "RESPONSE: $body"
        ((HEALTHY++))
    else
        echo "STATUS: UNHEALTHY / AUTHENTICATION REQUIRED"
        echo "HTTP: $http_code"
        echo "RESPONSE: $body"
        ((UNHEALTHY++))
    fi
done

echo ""
echo "=========================================="
echo "           HEALTH CHECK SUMMARY"
echo "=========================================="
echo "Total services : ${#services[@]}"
echo "Healthy        : $HEALTHY"
echo "Unhealthy      : $UNHEALTHY"
echo "=========================================="

if [[ "$UNHEALTHY" -gt 0 ]]; then
    exit 1
fi

exit 0
