#!/usr/bin/env sh
# CLI: ./agent.sh run [goal|all] [--build defects|hardened|both] [--model replay|ollama|record] | approvals <run> | approve <run> <id> --by <name> | app [port] [defects]
cd "$(dirname "$0")" && exec ./mvnw -q -B test-compile exec:exec@cli -Dcli="$*"
