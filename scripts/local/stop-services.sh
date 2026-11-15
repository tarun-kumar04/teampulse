#!/bin/bash

PID_DIR="/tmp/teampulse-pids"

services=(
    notification
    insight
    event-tracking
    challenge
    habit
    identity
)

echo "======================================"
echo " Stopping TeamPulse Microservices"
echo "======================================"

for service in "${services[@]}"; do
    pid_file="$PID_DIR/${service}.pid"
    jar_name="${service}-service-0.1.0-SNAPSHOT.jar"

    echo ""
    echo "========== STOPPING $service =========="

    if [[ ! -f "$pid_file" ]]; then
        echo "No PID file found. Skipping."
        continue
    fi

    pid="$(cat "$pid_file")"

    if ! kill -0 "$pid" 2>/dev/null; then
        echo "Process is already stopped."
        rm -f "$pid_file"
        continue
    fi

    process_command="$(ps -p "$pid" -o command= 2>/dev/null || true)"

    if [[ "$process_command" != *"$jar_name"* ]]; then
        echo "PID does not belong to $service. Skipping for safety."
        rm -f "$pid_file"
        continue
    fi

    echo "Stopping PID: $pid"

    kill "$pid"

    stopped=false

    for attempt in {1..15}; do
        if ! kill -0 "$pid" 2>/dev/null; then
            stopped=true
            break
        fi
        sleep 1
    done

    if [[ "$stopped" == false ]]; then
        echo "Graceful shutdown timed out. Forcing termination..."
        kill -9 "$pid" 2>/dev/null || true
    fi

    rm -f "$pid_file"

    echo "$service stopped."
done

echo ""
echo "======================================"
echo " TeamPulse shutdown completed"
echo "======================================"