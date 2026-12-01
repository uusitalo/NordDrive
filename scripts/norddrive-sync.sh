#!/usr/bin/env bash
# NordDrive ← StradaOS automatic sync.
#
# Merges the newest StradaOS release tag into the current branch (NordDrive main), keeps NordDrive's
# branding/version files, bumps the NordDrive version and writes the changelog + update.json.
# Used by .github/workflows/norddrive-upstream-sync.yml; can also be run by hand from the repo root.
#
# Result (also written to $GITHUB_OUTPUT when set):
#   status=uptodate   nothing new upstream
#   status=merged     merge committed locally (not pushed); version=<new NordDrive version>
#   status=conflict   merge needs a human; nothing committed; conflicts listed in conflicts.txt
#                     (KEEP_CONFLICTS=1 leaves the half-done merge in place to resolve by hand)
set -euo pipefail

UPSTREAM_URL=${UPSTREAM_URL:-https://github.com/lordnordic-debug/StradaOS}
out() { echo "$1"; [ -n "${GITHUB_OUTPUT:-}" ] && echo "$1" >> "$GITHUB_OUTPUT"; return 0; }

git remote get-url upstream >/dev/null 2>&1 || git remote add upstream "$UPSTREAM_URL"
# Upstream tags go to their own namespace so they never clash with NordDrive's own v* tags.
git fetch -q --no-tags upstream '+refs/tags/v*:refs/upstream-tags/v*'

TAG=$(git for-each-ref --format='%(refname:strip=2)' refs/upstream-tags \
      | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -1)
[ -n "$TAG" ] || { echo "No upstream release tags found"; exit 1; }
UPV=${TAG#v}
REF=refs/upstream-tags/$TAG
out "upstream=$UPV"

if git merge-base --is-ancestor "$REF" HEAD; then
  out "status=uptodate"; exit 0
fi

OLDV=$(grep -oP "versionName '\K[^']+" app/build.gradle)
OLDC=$(grep -oP 'versionCode \K[0-9]+' app/build.gradle)
IFS=. read -r MA MI PA <<< "$OLDV"
NEWV="$MA.$((MI + 1)).0"
NEWC=$((OLDC + 1))
TODAY=$(date -u +%F)

OURS_CL=$(mktemp); cp CHANGELOG.md "$OURS_CL"

git merge --no-ff --no-commit "$REF" >/dev/null 2>&1 || true

# --- Files NordDrive always keeps its own version of -------------------------------------------
# build.gradle: take upstream's (new deps/config) and re-apply the NordDrive identity on top.
git checkout --theirs app/build.gradle 2>/dev/null || git show "$REF":app/build.gradle > app/build.gradle
sed -i -E \
  -e "s/applicationId '[^']+'/applicationId 'com.osku.norddrive'/" \
  -e "s/versionCode [0-9]+/versionCode $NEWC/" \
  -e "s/versionName '[^']+'/versionName '$NEWV'/" \
  -e "s/appLabel: 'StradaOS Prueba'/appLabel: 'NordDrive Test'/" \
  -e "s/appLabel: 'StradaOS'/appLabel: 'NordDrive'/" \
  -e "s/versionNameSuffix '-prueba'/versionNameSuffix '-test'/" \
  -e 's/"StradaOS-\$\{variant.versionName\}.apk"/"NordDrive-${variant.versionName}.apk"/' \
  app/build.gradle
git add app/build.gradle

# Upstream release notes (English part of its update.json), for the NordDrive changelog.
NOTES=$(git show "$REF":update.json 2>/dev/null | python3 -c '
import json, sys
try:
    n = json.load(sys.stdin).get("notes", "")
except Exception:
    n = ""
if "(English)" in n:
    n = n.split("(English)", 1)[1]
    n = n.split("\n", 1)[1] if "\n" in n else ""
lines = [l for l in n.strip().splitlines() if l.strip().startswith("-")]
print("\n".join("  " + l.strip() for l in lines))
' || true)

{
  echo "# NordDrive changelog"
  echo
  echo "## $NEWV — $TODAY"
  echo "- **Updated to StradaOS $UPV** (automatic sync). All NordDrive features kept; every theme stays unlocked."
  if [ -n "$NOTES" ]; then echo "- From StradaOS $UPV:"; echo "$NOTES"; fi
  echo "- Full upstream notes: $UPSTREAM_URL/releases/tag/$TAG"
  tail -n +2 "$OURS_CL"
} > CHANGELOG.md
git add CHANGELOG.md

python3 - "$NEWV" "$UPV" > update.json <<'PY'
import json, sys
v, up = sys.argv[1], sys.argv[2]
base = "https://github.com/uusitalo/NordDrive/releases"
print(json.dumps({
    "version": v,
    "notes": f"# NordDrive {v}\n\n- Updated to StradaOS {up}, with all NordDrive features kept.\n",
    "url": f"{base}/tag/v{v}",
    "apk": f"{base}/download/v{v}/NordDrive-{v}.apk",
}, indent=2, ensure_ascii=False))
PY
git add update.json

# Upstream CI workflows are parked, not run (and GITHUB_TOKEN may not push workflow files).
for f in $(git diff --cached --name-only --diff-filter=AR -- .github/workflows); do
  case "$(basename "$f")" in norddrive-*) continue ;; esac
  mkdir -p .github/workflows-stradaos
  git mv -f "$f" ".github/workflows-stradaos/$(basename "$f")"
done

# --- Anything still conflicted needs a human ---------------------------------------------------
git diff --name-only --diff-filter=U > conflicts.txt || true
BAD_WF=$(git diff --cached --name-only -- .github/workflows | grep -v '/norddrive-' || true)
[ -n "$BAD_WF" ] && echo "$BAD_WF (upstream workflow change)" >> conflicts.txt
if [ -s conflicts.txt ] && [ -n "${KEEP_CONFLICTS:-}" ]; then
  out "status=conflict"; echo "Left in place for manual resolving (KEEP_CONFLICTS):"; cat conflicts.txt
  exit 0
fi
if [ -s conflicts.txt ]; then
  git merge --abort
  out "status=conflict"
  echo "Needs a manual merge:"; cat conflicts.txt
  exit 0
fi
rm -f conflicts.txt

git commit -q -m "NordDrive $NEWV: merge StradaOS $UPV (automatic sync)"
out "status=merged"
out "version=$NEWV"

# Visible-brand check: new "StradaOS" texts in English translations (reported, not blocking).
git diff HEAD^1 HEAD -U0 -- app/src/main/assets/i18n/en.txt \
  | grep -E '^\+[^+]' | cut -f2- | grep -n 'StradaOS' > brand-check.txt || true
echo "Merged StradaOS $UPV → NordDrive $NEWV"
