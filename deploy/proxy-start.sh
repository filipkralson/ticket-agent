#!/bin/sh
# Caddy wants a password hash, but a plain password is more convenient in .env.
set -e
OPERATOR_HASH=$(caddy hash-password --plaintext "$OPERATOR_PASSWORD")
TESTER_HASH=$(caddy hash-password --plaintext "$TESTER_PASSWORD")
export OPERATOR_HASH TESTER_HASH
exec caddy run --config /etc/caddy/Caddyfile
