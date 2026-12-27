#!/bin/sh
# Publishes a signed GitHub release that the mods' self-updater (Updater.java) accepts.
#
#   GH_TOKEN=... tools/release.sh OWNER/REPO JAR VERSION
#
# Checks that JAR's fabric.mod.json says VERSION, signs it with the release key (tools/Sign.java), creates release
# vVERSION (GitHub tags the default branch's head) and uploads REPO_NAME-VERSION.jar and its .sig. Build the jar first.
#
# Environment: GH_TOKEN (required; a token for the repo's owner), SIGNING_KEY (default
# ~/.config/oneclient-mods/release-signing.key), JAVA (default: java on PATH; needs 15+). Stops unless the token's
# account is the repo's owner.
set -eu

[ $# -eq 3 ] || { echo "usage: GH_TOKEN=... $0 OWNER/REPO JAR VERSION" >&2; exit 2; }
repo=$1 jar=$2 version=$3
key=${SIGNING_KEY:-$HOME/.config/oneclient-mods/release-signing.key}
java=${JAVA:-java}
: "${GH_TOKEN:?set GH_TOKEN}"
[ -f "$jar" ] || { echo "no jar at $jar" >&2; exit 1; }
[ -f "$key" ] || { echo "no signing key at $key" >&2; exit 1; }

inside=$(unzip -p "$jar" fabric.mod.json | jq -r .version)
[ "$inside" = "$version" ] || { echo "$jar says version $inside, not $version" >&2; exit 1; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
# The token goes to curl through a private file, not its command line, where other processes could read it.
(umask 077 && printf 'Authorization: Bearer %s\n' "$GH_TOKEN" > "$work/auth")
api() { curl -fsS -H @"$work/auth" -H "Accept: application/vnd.github+json" "$@"; }

login=$(api https://api.github.com/user | jq -r .login)
if [ "$login" != "${repo%%/*}" ]; then
  echo "token belongs to $login, not ${repo%%/*}; stopping" >&2
  exit 1
fi

asset="${repo#*/}-$version.jar"
cp "$jar" "$work/$asset"
"$java" "$(dirname "$0")/Sign.java" sign "$key" "$work/$asset"

release=$(jq -n --arg tag "v$version" '{tag_name: $tag, name: $tag, body: "Signed build. Installs itself over older versions when the game closes."}' \
  | api -X POST "https://api.github.com/repos/$repo/releases" -d @-)
id=$(printf '%s' "$release" | jq -r .id)
for file in "$asset" "$asset.sig"; do
  api -X POST -H "Content-Type: application/octet-stream" --data-binary "@$work/$file" \
    "https://uploads.github.com/repos/$repo/releases/$id/assets?name=$file" > /dev/null
done
printf '%s\n' "$release" | jq -r .html_url
shasum -a 256 "$work/$asset" | cut -d' ' -f1
