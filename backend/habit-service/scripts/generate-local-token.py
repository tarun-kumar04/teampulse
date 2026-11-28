#!/usr/bin/env python3
"""Generate a short-lived synthetic employee JWT for the local profile only."""

import argparse
import base64
import hashlib
import hmac
import json
import os
import sys
import time
import uuid


def b64url(value: bytes) -> str:
    return base64.urlsafe_b64encode(value).rstrip(b"=").decode("ascii")


def main() -> int:
    profiles = {item.strip() for item in os.environ.get("SPRING_PROFILES_ACTIVE", "").split(",") if item.strip()}
    if profiles != {"local"}:
        print("Refusing to issue a token unless SPRING_PROFILES_ACTIVE is exactly 'local'.", file=sys.stderr)
        return 2

    secret = os.environ.get("TEAM_PULSE_LOCAL_JWT_SECRET", "")
    if len(secret.encode("utf-8")) < 32:
        print("TEAM_PULSE_LOCAL_JWT_SECRET must contain at least 32 bytes.", file=sys.stderr)
        return 2

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("employee_id", type=uuid.UUID, help="Synthetic employee UUID")
    parser.add_argument("--team-id", action="append", type=uuid.UUID, default=None,
                        help="Synthetic team UUID scope hint; may be supplied more than once")
    parser.add_argument("--role", action="append", choices=("EMPLOYEE", "MANAGER", "ADMIN"), default=None)
    parser.add_argument("--lifetime-seconds", type=int, default=300)
    args = parser.parse_args()
    if not 1 <= args.lifetime_seconds <= 900:
        parser.error("--lifetime-seconds must be between 1 and 900")

    now = int(time.time())
    employee_id = str(args.employee_id)
    payload = {
        "iss": os.environ.get("TEAM_PULSE_LOCAL_JWT_ISSUER", "http://teampulse.local/issuer"),
        "sub": f"local:{employee_id}",
        "aud": [os.environ.get("TEAM_PULSE_API_AUDIENCE", "teampulse-api")],
        "iat": now,
        "nbf": now - 1,
        "exp": now + args.lifetime_seconds,
        "jti": str(uuid.uuid4()),
        "employee_id": employee_id,
        "roles": args.role or ["EMPLOYEE"],
    }
    if args.team_id:
        payload["team_ids"] = list(dict.fromkeys(str(team_id) for team_id in args.team_id))
    header = {"alg": "HS256", "typ": "JWT"}
    signing_input = f"{b64url(json.dumps(header, separators=(',', ':')).encode())}.{b64url(json.dumps(payload, separators=(',', ':')).encode())}"
    signature = hmac.new(secret.encode("utf-8"), signing_input.encode("ascii"), hashlib.sha256).digest()
    print(f"{signing_input}.{b64url(signature)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
