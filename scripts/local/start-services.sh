
#!/bin/bash

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"

cd "$ROOT_DIR"

# Load environment variables
if [[ -f "$ROOT_DIR/.env" ]]; then
    set -a
    source "$ROOT_DIR/.env"
    set +a
else
    echo "ERROR: .env file not found!"
    exit 1
fi

# Configure Java 21
if [[ -z "${JAVA_HOME:-}" ]] && command -v brew >/dev/null 2>&1; then
    JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
    export JAVA_HOME
fi

if [[ -z "${JAVA_HOME:-}" || ! -x "$JAVA_HOME/bin/java" ]]; then
    echo "ERROR: Java 21 not found. Configure JAVA_HOME."
    exit 1
fi

export PATH="$JAVA_HOME/bin:$PATH"
JAVA_BIN="$JAVA_HOME/bin/java"

LOG_DIR="/tmp/teampulse-logs"
PID_DIR="/tmp/teampulse-pids"

mkdir -p "$LOG_DIR" "$PID_DIR"

services=(
    identity
    habit
    challenge
    event-tracking
    insight
    notification
)

ports=(8081 8082 8083 8084 8085 8086)

echo "======================================"
echo " Starting TeamPulse Microservices"
echo "======================================"

# Check DynamoDB Local availability
echo ""
echo "========== CHECKING DYNAMODB LOCAL =========="

DYNAMODB_ENDPOINT="${DYNAMODB_ENDPOINT:-http://localhost:8000}"

dynamodb_ready=false

for attempt in {1..30}; do
    if curl -sS --max-time 2 "$DYNAMODB_ENDPOINT" >/dev/null 2>&1; then
        dynamodb_ready=true
        break
    fi
    sleep 2
done

if [[ "$dynamodb_ready" != true ]]; then
    echo "ERROR: DynamoDB Local is unavailable at $DYNAMODB_ENDPOINT"
    echo "Start infrastructure using Podman Compose first."
    exit 1
fi

echo "DynamoDB Local is available."

# Initialize DynamoDB table if missing
echo ""
echo "========== INITIALIZING DYNAMODB =========="

"$SCRIPT_DIR/init-dynamodb.sh"

echo "DynamoDB initialization completed."

# Pre-check all JARs and ports
echo ""
echo "========== PRE-CHECKING SERVICES =========="

for i in "${!services[@]}"; do
    service="${services[$i]}"
    port="${ports[$i]}"
    jar="backend/${service}-service/target/${service}-service-0.1.0-SNAPSHOT.jar"

    if [[ ! -f "$jar" ]]; then
        echo "ERROR: JAR not found: $jar"
        echo "Run scripts/local/build-services.sh first."
        exit 1
    fi

    if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
        echo "ERROR: Port $port is already occupied."
        echo "Stop existing services before starting again."
        exit 1
    fi
done

# Start services sequentially
for i in "${!services[@]}"; do
    service="${services[$i]}"
    port="${ports[$i]}"
    jar="backend/${service}-service/target/${service}-service-0.1.0-SNAPSHOT.jar"

    log_file="$LOG_DIR/${service}.log"
    pid_file="$PID_DIR/${service}.pid"

    echo ""
    echo "========== STARTING $service =========="

    nohup "$JAVA_BIN" -jar "$jar" \
        --spring.profiles.active=local \
        > "$log_file" 2>&1 < /dev/null &

    pid=$!
    echo "$pid" > "$pid_file"

    echo "PID: $pid"
    echo "Waiting for startup..."

    started=false

    for attempt in {1..60}; do
        if grep -q 'Started .*Application' "$log_file"; then
            started=true
            break
        fi

        if ! kill -0 "$pid" 2>/dev/null; then
            break
        fi

        sleep 1
    done

    if [[ "$started" == true ]]; then
        echo "SUCCESS: $service started on port $port"
    else
        echo "FAILED: $service did not start successfully."
        tail -40 "$log_file"
        exit 1
    fi
done

echo ""
echo "======================================"
echo " All six services started successfully"
echo "======================================"

echo ""
echo "========== RUNNING SERVICE PORTS =========="

for port in "${ports[@]}"; do
    echo "--- Port $port ---"
    lsof -nP -iTCP:"$port" -sTCP:LISTEN
done

echo ""
echo "Logs: $LOG_DIR"
echo "PIDs: $PID_DIR"
