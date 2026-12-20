#!/usr/bin/env bash
set -euo pipefail
project="$(cd "$(dirname "$0")/../.." && pwd)"
output="$(mktemp -d)"
trap 'rm -rf "$output"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -sourcepath "$project/app/src/main/java"   -d "$output" "$project/manual/checks/DomainChecks.java"
java -cp "$output" DomainChecks
