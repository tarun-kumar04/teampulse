#!/bin/bash

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"

cd "$ROOT_DIR"

# Configure Java 21
if [[ -z "${JAVA_HOME:-}" ]] && command -v brew >/dev/null 2>&1; then
    JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
    export JAVA_HOME
fi

export PATH="$JAVA_HOME/bin:$PATH"

echo "======================================"
echo " Building TeamPulse Microservices"
echo "======================================"

services=(
    identity
    habit
    challenge
    event-tracking
    insight
    notification
)

for service in "${services[@]}"; do
    echo ""
    echo "========== BUILDING $service =========="

    mvn -f "backend/${service}-service/pom.xml" clean package -DskipTests

    if [[ $? -ne 0 ]]; then
        echo "BUILD FAILED: $service"
        exit 1
    fi

    echo "BUILD SUCCESSFUL: $service"
done

echo ""
echo "======================================"
echo " All six services built successfully!"
echo "======================================"