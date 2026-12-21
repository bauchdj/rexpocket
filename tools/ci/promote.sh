#!/usr/bin/env bash
# The checks of .github/workflows/promote.yml, one subcommand per step:
#   promote.sh dispatch <ref> <dry_run>   what this promotion may do: a dry run anywhere, a publish
#                                         only from `queue`'s own promote.yml
#   promote.sh runs <apk_run>   the android-apk run, the required runs on its commit, its upgrade-test
#   promote.sh apks <apk_run>   the run's own APKs: signer, package, version, and that the tag is free
#                               (needs APKSIGNER and AAPT2, the build-tools' binaries)
#   promote.sh summary          the verdict and the table of every check, as Markdown on stdout
#   promote.sh failures         how many checks are missing or failed
#
# Every check adds one row to $PROMOTE_DIR/checks.tsv (name, ok or FAIL, detail) and never stops the
# others, so a refusal names everything that is missing at once. What the publish job needs goes to
# $PROMOTE_DIR/facts (key=value) and, on Actions, to the step's outputs. Everything is read with
# `gh`, so a run can be checked by hand: GH_REPO=bauchdj/rexpocket tools/ci/promote.sh runs <id>.
set -euo pipefail

REPO=${GH_REPO:?GH_REPO must name the repository, owner/name}
DIR=${PROMOTE_DIR:-${RUNNER_TEMP:-/tmp}/promote}
SIGNER=d98c73b238e128b33cb876828a8fa5bd2d73894bd7d644c78d34abc78655c5bb
BRANCH=queue
# Every workflow whose success on the very commit is required, with its label in the summary.
REQUIRED=("ci.yml:CI" "device-test.yml:device-test" "netbird-e2e.yml:netbird-e2e" "rex-integration.yml:rex-integration" "rex-real.yml:rex-real")
# The release assets, by the names the updater (ForkRelease in UpdateTrust.kt) and the add-on
# (NetbirdAddon.APK_NAME) look for, each with its package and its key in the facts.
ASSETS=("rexpocket.apk:me.leaver.rexpocket:app" "rexpocket-netbird.apk:me.leaver.rexpocket:netbird" "rexpocket-netbird-addon.apk:me.leaver.rexpocket.netbird:addon")

mkdir -p "$DIR"
touch "$DIR/checks.tsv" "$DIR/facts"

check() { printf '%s\t%s\t%s\n' "$1" "$2" "$3" >> "$DIR/checks.tsv"; }
pass() { check "$1" ok "$2"; }
fail() { check "$1" FAIL "$2"; }
fact() {
  echo "$1=$2" >> "$DIR/facts"
  if [ -n "${GITHUB_OUTPUT:-}" ]; then echo "$1=$2" >> "$GITHUB_OUTPUT"; fi
}
known() { sed -n "s/^$1=//p" "$DIR/facts" | tail -1; }
link() { echo "[$1](https://github.com/$REPO/actions/runs/$1)"; }
joined() { local IFS=';'; echo "$*" | sed 's/;/; /g'; }

# "all N jobs succeeded", or what did not, for the latest attempt of run $1.
jobs_of() {
  gh api "repos/$REPO/actions/runs/$1/jobs?per_page=100" |
    jq -r '.jobs as $j | [$j[] | select(.conclusion != "success") | "\(.name): \(.conclusion // .status)"] as $bad |
      if ($j | length) == 0 then "BAD no jobs"
      elif ($bad | length) > 0 then "BAD " + ($bad | join(", "))
      elif ($j | length) == 1 then "its one job succeeded"
      else "all \($j | length) jobs succeeded" end'
}

# Runs of workflow file $1 on commit $2 from this repository, by push or dispatch, newest first.
runs_on() {
  gh api "repos/$REPO/actions/workflows/$1/runs?head_sha=$2&per_page=100" |
    jq --arg repo "$REPO" '[.workflow_runs[] | select(.head_repository.full_name == $repo and (.event == "push" or .event == "workflow_dispatch"))] | sort_by(.created_at) | reverse'
}

required() {
  local file=${1%%:*} label=${1#*:} sha=$2 runs id jobs
  if ! runs=$(runs_on "$file" "$sha" 2>/dev/null); then
    fail "$label" "cannot list the $file runs"
    return
  fi
  if [ "$(jq length <<< "$runs")" = 0 ]; then
    fail "$label" "missing: no run on \`${sha:0:12}\`"
    return
  fi
  # Each run's conclusion is its latest attempt's; any successful run on the commit will do.
  id=$(jq -r '[.[] | select(.status == "completed" and .conclusion == "success")] | first | .id // empty' <<< "$runs")
  if [ -z "$id" ]; then
    fail "$label" "failed: no successful run on \`${sha:0:12}\`; $(jq -r --arg repo "$REPO" '[.[] | "[\(.id)](https://github.com/\($repo)/actions/runs/\(.id)) \(.conclusion // .status)"] | join(", ")' <<< "$runs")"
    return
  fi
  jobs=$(jobs_of "$id" 2>/dev/null) || jobs="BAD cannot list its jobs"
  local how
  how=$(jq -r --argjson id "$id" '.[] | select(.id == $id) | "\(.event) on `\(.head_branch)`, attempt \(.run_attempt)"' <<< "$runs")
  case $jobs in
    BAD*) fail "$label" "run $(link "$id") ($how) is marked successful, but not every job is: ${jobs#BAD }" ;;
    *) pass "$label" "$(link "$id") ($how): $jobs"; local key=${file%.yml}; fact "run_${key//-/_}" "$id" ;;
  esac
}

# The upgrade from the release phones have now to this very android-apk run, on the same commit.
upgrade() {
  local apk_run=$1 sha=$2 runs newest id record reasons=() jobs
  newest=$(gh release list -R "$REPO" --exclude-drafts --limit 1 --json tagName --jq '.[0].tagName' 2>/dev/null || true)
  if ! runs=$(runs_on upgrade-test.yml "$sha" 2>/dev/null); then
    fail "upgrade-test" "cannot list the upgrade-test runs"
    return
  fi
  # upgrade-test's run-name names the android-apk run; its upgrade-record artifact is the proof.
  runs=$(jq --arg r "$apk_run" '[.[] | select(.display_title | test("android-apk run " + $r + "( |$)"))]' <<< "$runs")
  if [ "$(jq length <<< "$runs")" = 0 ]; then
    fail "upgrade-test" "missing: no upgrade-test of android-apk run $apk_run on \`${sha:0:12}\`"
    return
  fi
  for id in $(jq -r '.[].id' <<< "$runs"); do
    if [ "$(jq -r --argjson id "$id" '.[] | select(.id == $id) | "\(.status)/\(.conclusion)"' <<< "$runs")" != completed/success ]; then
      reasons+=("$(link "$id") $(jq -r --argjson id "$id" '.[] | select(.id == $id) | .conclusion // .status' <<< "$runs")")
      continue
    fi
    record="$DIR/upgrade-$id"
    rm -rf "$record"
    if ! gh run download "$id" -R "$REPO" -n upgrade-record -D "$record" >/dev/null 2>&1; then
      reasons+=("$(link "$id") has no upgrade-record")
      continue
    fi
    if [ "$(jq -r .apk_run "$record/upgrade-record.json")" != "$apk_run" ] || [ "$(jq -r .new_sha "$record/upgrade-record.json")" != "$sha" ]; then
      reasons+=("$(link "$id") tested $(jq -r '"run \(.apk_run) at \(.new_sha[0:12])"' "$record/upgrade-record.json")")
      continue
    fi
    # The very artifact this promotion would publish, not one a re-run of android-apk replaced.
    if [ "$(jq -r '.apk_artifact // "none"' "$record/upgrade-record.json")" != "$(known apk_artifact)" ]; then
      reasons+=("$(link "$id") tested artifact $(jq -r '.apk_artifact // "unrecorded"' "$record/upgrade-record.json"), the run's is $(known apk_artifact)")
      continue
    fi
    local from
    from=$(jq -r .old_tag "$record/upgrade-record.json")
    if [ -z "$newest" ] || [ "$from" != "$newest" ]; then
      reasons+=("$(link "$id") upgraded from \`$from\`, but the newest release is \`${newest:-none}\`")
      continue
    fi
    jobs=$(jobs_of "$id" 2>/dev/null) || jobs="BAD cannot list its jobs"
    case $jobs in
      BAD*) reasons+=("$(link "$id") not every job succeeded: ${jobs#BAD }"); continue ;;
    esac
    pass "upgrade-test" "$(link "$id"): from \`$from\` to android-apk run $apk_run; $jobs"
    fact run_upgrade_test "$id"
    fact old_tag "$from"
    return
  done
  fail "upgrade-test" "no successful upgrade-test of android-apk run $apk_run from the newest release: $(joined "${reasons[@]}")"
}

runs() {
  local id=$1 run problems=() path branch status conclusion repo sha event number attempt detail
  if ! [[ "$id" =~ ^[0-9]+$ ]]; then
    fail "android-apk run" "\`$id\` is not a run ID"
    return
  fi
  if ! run=$(gh api "repos/$REPO/actions/runs/$id" 2>/dev/null); then
    fail "android-apk run" "run $id is not a run of $REPO"
    return
  fi
  IFS=$'\t' read -r path branch status conclusion repo sha event number attempt < <(
    jq -r '[.path, .head_branch, .status, .conclusion, .head_repository.full_name, .head_sha, .event, .run_number, .run_attempt] | map(. // "none" | tostring) | @tsv' <<< "$run")
  [ "$path" = .github/workflows/android-apk.yml ] || problems+=("it is a run of $path, not android-apk.yml")
  [ "$repo" = "$REPO" ] || problems+=("it built $repo, not $REPO")
  [ "$branch" = "$BRANCH" ] || problems+=("its branch is \`$branch\`, not \`$BRANCH\`")
  [ "$event" = push ] || [ "$event" = workflow_dispatch ] || problems+=("its event is $event")
  [ "$status/$conclusion" = completed/success ] || problems+=("it is $status, $conclusion")
  detail="$(link "$id") (#$number, $event on \`$branch\`, attempt $attempt) at \`$sha\`"
  if ((${#problems[@]})); then
    fail "android-apk run" "$detail: $(joined "${problems[@]}")"
  else
    pass "android-apk run" "$detail"
  fi
  fact sha "$sha"
  fact run_number "$number"
  local queue_head
  # gh prints an error's JSON body on stdout, so a failed call is told by its status, not its output.
  queue_head=$(gh api "repos/$REPO/git/ref/heads/$BRANCH" --jq .object.sha 2>/dev/null) || queue_head=unknown
  fact queue_head "$queue_head"
  # The run's one signed artifact, which upgrade-test must have tested and the publish job uploads.
  # Every attempt uploads its own `rexpocket-apks` and the run lists all of them, so a re-run run
  # has one per attempt (until the older expires) and it is refused rather than one guessed by time;
  # a new android-apk dispatch costs one build. Checked on run 50914111641 (re-run: two artifacts).
  local artifact
  artifact=$(gh api "repos/$REPO/actions/runs/$id/artifacts?name=rexpocket-apks" \
    --jq '[.artifacts[] | select(.expired | not) | .id] | if length == 1 then .[0] else "none" end' 2>/dev/null) || artifact=none
  fact apk_artifact "$artifact"
  for wf in "${REQUIRED[@]}"; do required "$wf" "$sha"; done
  upgrade "$id" "$sha"
}

apks() {
  local id=$1 out="$DIR/apks" name code names=() codes=() artifact
  [[ "$id" =~ ^[0-9]+$ ]] || return 0
  : "${APKSIGNER:?APKSIGNER must be the build-tools apksigner}" "${AAPT2:?AAPT2 must be the build-tools aapt2}"
  artifact=$(known apk_artifact)
  if [ -z "$artifact" ] || [ "$artifact" = none ]; then
    fail "APKs" "run $id has no single rexpocket-apks artifact: none left (signed APKs are kept 3 days), or one per attempt of a re-run (dispatch android-apk again)"
    return
  fi
  rm -rf "$out"
  mkdir -p "$out"
  if ! gh api "repos/$REPO/actions/artifacts/$artifact/zip" > "$DIR/apks.zip" 2> "$DIR/download.log" ||
    ! unzip -q "$DIR/apks.zip" -d "$out" 2>> "$DIR/download.log"; then
    fail "APKs" "artifact $artifact of run $id cannot be downloaded: $(tr '\n' ' ' < "$DIR/download.log" | cut -c1-200)"
    return
  fi
  pass "APKs" "artifact $artifact of run $id, downloaded"
  for asset in "${ASSETS[@]}"; do
    local file=${asset%%:*} rest=${asset#*:} package key certs signers badging got problems=()
    package=${rest%%:*}
    key=${rest#*:}
    if [ ! -f "$out/$file" ]; then
      fail "$file" "missing from the artifact"
      continue
    fi
    if ! certs=$("$APKSIGNER" verify --print-certs "$out/$file" 2>&1); then
      fail "$file" "apksigner does not verify it: $(tail -1 <<< "$certs")"
      continue
    fi
    signers=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' <<< "$certs")
    [ "$signers" = "$SIGNER" ] || problems+=("signers: $(echo $signers)")
    badging=$("$AAPT2" dump badging "$out/$file")
    got=$(head -1 <<< "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
    code=$(head -1 <<< "$badging" | sed -n "s/.* versionCode='\([0-9]*\)'.*/\1/p")
    name=$(head -1 <<< "$badging" | sed -n "s/.* versionName='\([^']*\)'.*/\1/p")
    [ "$got" = "$package" ] || problems+=("package $got, not $package")
    # The add-on is a debug build by design (docs/design/netbird-addon.md); the app never is.
    if [ "$key" != addon ] && grep -q application-debuggable <<< "$badging"; then problems+=("debuggable"); fi
    names+=("$name")
    codes+=("$code")
    fact "sha256_$key" "$(sha256sum "$out/$file" | awk '{print $1}')"
    if ((${#problems[@]})); then
      fail "$file" "$(joined "${problems[@]}")"
    else
      pass "$file" "signer \`$signers\`; \`$package\` $name ($code)"
    fi
  done
  ((${#names[@]})) || return 0
  local number versions
  number=$(known run_number)
  versions=$(paste -d' ' <(printf '%s\n' "${names[@]}") <(printf '%s\n' "${codes[@]}") | sort -u)
  name=${names[0]}
  code=${codes[0]}
  if [ "$(wc -l <<< "$versions")" != 1 ]; then
    fail "version" "the APKs differ: $(tr '\n' ';' <<< "$versions")"
  elif ! [[ "$name" =~ ^[0-9]+\.[0-9]+\.[0-9]+-pocket\.[0-9]+$ ]]; then
    fail "version" "$name is not a pocket build's name"
  elif [ -n "$number" ] && { [ "$code" != $((1000 + number)) ] || [ "${name##*.}" != "$number" ]; }; then
    fail "version" "$name ($code) is not run #$number's version"
  else
    pass "version" "$name, versionCode $code"
  fi
  fact version_name "$name"
  fact version_code "$code"
  fact tag "v$name"
  # A published release's APK is never replaced; a tag may stay from an earlier, failed publish of
  # this very commit.
  local release tagged
  release=$(gh release view "v$name" -R "$REPO" --json isDraft --jq 'if .isDraft then "draft" else "published" end' 2>/dev/null) || release=none
  tagged=$(gh api "repos/$REPO/git/ref/tags/v$name" --jq '"\(.object.type) \(.object.sha)"' 2>/dev/null) || tagged=none
  if [ "$release" = published ]; then
    fail "release v$name" "already published; a release's APKs are never replaced"
  elif [ "$tagged" != none ] && [ "$tagged" != "commit $(known sha)" ]; then
    fail "release v$name" "the tag exists elsewhere: $tagged"
  else
    pass "release v$name" "not published yet (tag: ${tagged/#none/none yet}; release: $release)"
  fi
}

# A dry run publishes nothing from anywhere; a publish only from the promote.yml on `queue`.
dispatch() {
  local ref=$1 dry=$2
  if [ "$dry" = true ]; then
    pass "mode" "dry run from \`$ref\`: nothing is published"
  elif [ "$ref" = "refs/heads/$BRANCH" ]; then
    pass "mode" "publish, from \`$ref\`"
  else
    fail "mode" "publishing is dispatched on \`$ref\`; only promote.yml on \`$BRANCH\` publishes"
  fi
}

summary() {
  local failed
  failed=$(failures)
  if [ ! -s "$DIR/checks.tsv" ]; then
    echo "**Refused**: no check ran."
  elif [ "$failed" = 0 ]; then
    echo "**Every check passed** for \`$(known version_name)\` (versionCode $(known version_code)) at \`$(known sha)\`."
  else
    echo "**Refused**: $failed check(s) missing or failed:"
    echo
    awk -F'\t' '$2 != "ok" { print "- **" $1 "**: " $3 }' "$DIR/checks.tsv"
  fi
  echo
  echo "| Check | Result | Detail |"
  echo "| --- | --- | --- |"
  awk -F'\t' '{ gsub(/\|/, "\\|", $3); print "| " $1 " | " ($2 == "ok" ? "ok" : "**FAIL**") " | " $3 " |" }' "$DIR/checks.tsv"
  echo
  echo "Signer required: \`$SIGNER\`. Newest release now: \`$(gh release list -R "$REPO" --exclude-drafts --limit 1 --json tagName --jq '.[0].tagName' 2>/dev/null || echo unknown)\`. \`$BRANCH\` is at \`$(known queue_head)\`."
}

failures() { awk -F'\t' '$2 != "ok"' "$DIR/checks.tsv" | wc -l | tr -d ' '; }

case ${1:-} in
  dispatch) dispatch "${2:?ref}" "${3:?dry_run}" ;;
  runs) runs "${2:?apk_run}" ;;
  apks) apks "${2:?apk_run}" ;;
  summary) summary ;;
  failures) failures ;;
  *) echo "usage: promote.sh dispatch <ref> <dry_run> | runs|apks <apk_run> | summary | failures" >&2; exit 2 ;;
esac
