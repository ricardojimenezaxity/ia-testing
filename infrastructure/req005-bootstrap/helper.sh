#!/bin/sh
# Secrets arrive only on stdin; no tracing, environment export or raw diagnostics.
set -eu
umask 077
work=/run/bootstrap
cd "$work"
trap 'rm -f "$work/defaults.properties" "$work/output" "$work/preview.sql"' EXIT
trap 'exit 2' HUP INT TERM
fail() { printf '%s\n' "BLOCKED: bootstrap $1"; exit 2; }
read_secret() {
    IFS= read -r value || fail input
    value=$(printf '%s' "$value" | tr -d '\r')
    case "$value" in *[!a-f0-9]*|'') fail input;; esac
    [ "${#value}" -eq 64 ] || fail input
}
read_secret; admin=$value
read_secret; management=$value
read_secret; evidence=$value
read_secret; execution=$value
value=
url=jdbc:postgresql://postgres:5432/postgres
{
    printf '%s\n' "url=$url" 'username=req005_admin' "password=$admin" \
        'searchPath=/liquibase/req005-bootstrap' 'changeLogFile=changelog.xml' 'defaultSchemaName=public' 'liquibaseSchemaName=public' \
        "parameter.managementPassword=$management" "parameter.evidencePassword=$evidence" \
        "parameter.executionPassword=$execution"
} > "$work/defaults.properties"
admin= management= evidence= execution=
lb() {
    /liquibase/liquibase --defaults-file="$work/defaults.properties" \
        --log-level=off --show-banner=false --headless=true --monitor-performance=false "$@" > "$work/output" 2>&1
}
lb validate || fail validate
lb update-sql > /dev/null || fail preview
mv "$work/output" "$work/preview.sql"
# Assert defaults-file parameter expansion without disclosing the SQL.
if grep -q '\${.*Password}' "$work/preview.sql"; then fail parameters; fi
lb update || fail update
lb update || fail repeat
printf '%s\n' 'PASS: bootstrap validate/update-sql/update/repeat'
