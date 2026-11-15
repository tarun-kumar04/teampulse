#!/usr/bin/env bash
set -euo pipefail

REGION="${AWS_DEFAULT_REGION:-us-east-1}"
ACCOUNT_ID="000000000000"
BUS_NAME="default"
RULE_PREFIX="teampulse-local-"

echo "Waiting for LocalStack EventBridge and SQS..."
ready=false
for attempt in $(seq 1 60); do
  if awslocal events list-rules --event-bus-name "$BUS_NAME" >/dev/null 2>&1 \
    && awslocal sqs list-queues >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 2
done
if [[ "$ready" != true ]]; then
  echo "LocalStack EventBridge/SQS did not become ready in time." >&2
  exit 1
fi

json_string() {
  python -c 'import json,sys; print(json.dumps(sys.stdin.read()))'
}

queue_url_for() {
  awslocal sqs create-queue --queue-name "$1" --query QueueUrl --output text
}

queue_arn_for() {
  awslocal sqs get-queue-attributes --queue-url "$1" \
    --attribute-names QueueArn --query 'Attributes.QueueArn' --output text
}

create_consumer_queue() {
  local consumer="$1"
  local queue_name="teampulse-${consumer}"
  local dlq_name="${queue_name}-dlq"
  local dlq_url dlq_arn queue_url queue_arn redrive policy attributes

  dlq_url="$(queue_url_for "$dlq_name")"
  dlq_arn="$(queue_arn_for "$dlq_url")"
  redrive="$(printf '{"deadLetterTargetArn":"%s","maxReceiveCount":"5"}' "$dlq_arn")"
  attributes="$(printf '%s' "$redrive" | python -c 'import json,sys; print(json.dumps({"RedrivePolicy": json.dumps(json.load(sys.stdin), separators=(",", ":"))}))')"
  queue_url="$(awslocal sqs create-queue --queue-name "$queue_name" --attributes "$attributes" --query QueueUrl --output text)"
  queue_arn="$(queue_arn_for "$queue_url")"

  policy="$(cat <<POLICY
{"Version":"2012-10-17","Statement":[{"Sid":"AllowTeamPulseLocalEventBridgeRules","Effect":"Allow","Principal":{"Service":"events.amazonaws.com"},"Action":"sqs:SendMessage","Resource":"${queue_arn}","Condition":{"ArnLike":{"aws:SourceArn":"arn:aws:events:${REGION}:${ACCOUNT_ID}:rule/${RULE_PREFIX}*"}}}]}
POLICY
)"
  attributes="$(printf '%s' "$policy" | json_string | python -c 'import json,sys; print(json.dumps({"Policy": json.load(sys.stdin)}))')"
  awslocal sqs set-queue-attributes --queue-url "$queue_url" --attributes "$attributes" >/dev/null

  case "$consumer" in
    challenge) CHALLENGE_QUEUE_ARN="$queue_arn" ;;
    insight) INSIGHT_QUEUE_ARN="$queue_arn" ;;
    event-tracking) EVENT_TRACKING_QUEUE_ARN="$queue_arn" ;;
    habit) HABIT_QUEUE_ARN="$queue_arn" ;;
    *) echo "Unknown consumer: $consumer" >&2; return 1 ;;
  esac
  echo "Configured ${queue_name} with DLQ ${dlq_name}."
}

create_consumer_queue challenge
create_consumer_queue insight
create_consumer_queue event-tracking
create_consumer_queue habit

create_route() {
  local suffix="$1" source="$2" detail_type="$3" queue_arn="$4" target_id="$5"
  local rule_name="${RULE_PREFIX}${suffix}"
  local pattern
  pattern="$(printf '{"source":["%s"],"detail-type":["%s"]}' "$source" "$detail_type")"
  awslocal events put-rule --event-bus-name "$BUS_NAME" --name "$rule_name" \
    --event-pattern "$pattern" --state ENABLED >/dev/null
  awslocal events put-targets --event-bus-name "$BUS_NAME" --rule "$rule_name" \
    --targets "Id=${target_id},Arn=${queue_arn}" --query FailedEntryCount --output text |
    grep -qx '0'
  echo "Routed ${source} / ${detail_type} to ${target_id}."
}

create_route activity-completed com.teampulse.eventtracking ActivityCompleted.v1 "$CHALLENGE_QUEUE_ARN" challenge
create_route activity-completed com.teampulse.eventtracking ActivityCompleted.v1 "$INSIGHT_QUEUE_ARN" insight
create_route streak-updated com.teampulse.eventtracking StreakUpdated.v1 "$INSIGHT_QUEUE_ARN" insight
create_route challenge-joined com.teampulse.challenge ChallengeJoined.v1 "$INSIGHT_QUEUE_ARN" insight
create_route challenge-progress-updated com.teampulse.challenge ChallengeProgressUpdated.v1 "$INSIGHT_QUEUE_ARN" insight
create_route badge-awarded com.teampulse.challenge BadgeAwarded.v1 "$INSIGHT_QUEUE_ARN" insight
create_route habit-created-insight com.teampulse.habit HabitCreated.v1 "$INSIGHT_QUEUE_ARN" insight
create_route habit-sharing-changed com.teampulse.habit HabitSharingChanged.v1 "$INSIGHT_QUEUE_ARN" insight
create_route habit-deleted-insight com.teampulse.habit HabitDeleted.v1 "$INSIGHT_QUEUE_ARN" insight
create_route habit-created-event-tracking com.teampulse.habit HabitCreated.v1 "$EVENT_TRACKING_QUEUE_ARN" event-tracking
create_route habit-deleted-event-tracking com.teampulse.habit HabitDeleted.v1 "$EVENT_TRACKING_QUEUE_ARN" event-tracking
create_route team-membership-changed com.teampulse.identity TeamMembershipChanged.v1 "$HABIT_QUEUE_ARN" habit
create_route employee-deactivated com.teampulse.identity EmployeeDeactivated.v1 "$HABIT_QUEUE_ARN" habit

echo "Local TeamPulse EventBridge routing is ready on the default bus."