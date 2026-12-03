#!/usr/bin/env bash
# Rebuild the Spring Boot core (mirrors core/Dockerfile): produces core/target/core-*.jar
#
#   scripts/build-core.sh          clean package, tests skipped
#   scripts/build-core.sh --test   clean package, tests run (needs Docker for Testcontainers)

LOG_TAG=build-core
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

require java mvn

mvn_args=(clean package -B)
if [[ "${1:-}" != "--test" ]]; then
  mvn_args+=(-DskipTests)
fi

java_major="$(java -XshowSettings:properties -version 2>&1 | awk -F'= ' '/java.specification.version/ {print $2}')"
[[ "${java_major:-0}" -ge 21 ]] || die "JDK 21+ required (found ${java_major:-unknown})"

cd "$ROOT_DIR/core"
log "mvn ${mvn_args[*]}"
mvn "${mvn_args[@]}"

jar="$(ls -t target/*.jar 2>/dev/null | grep -v '\.original$' | head -1 || true)"
[[ -n "$jar" ]] || die "build finished but no jar found in core/target/"
log "built core/$jar"
