#!/bin/sh
# Run from the repo root: sh tests/device/installer-settings.sh SERIAL
# Use a synthetic file and verify read-only behavior, including rejected legacy writes.
set -eu
test -s resources/assets/installer54502.sh
{
cat <<'BEGIN'
set -eu
dir=$(mktemp -d /data/local/tmp/hp-installer.XXXXXX)
trap 'rm -rf "$dir"' EXIT
cd "$dir"
sed -e 's|^cd "/data/user/.*|cd "."|' \
    -e 's/^pkg=.*/pkg=io.github.hyperpriv.syntheticfixture/' \
    -e 's/^guard=.*/guard=0/' >run.sh <<'SCRIPT'
BEGIN
cat resources/assets/installer54502.sh
cat <<'END'

SCRIPT
! grep -q '/data/user/' run.sh || exit 1
cat >common.xml <<'FIXTURE'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="unrelated">中文 &amp; other data</string>
    <boolean name="secure_verify_enable" value="true" />
    <boolean name="ads_enable" value="true" />
</map>
FIXTURE
cp common.xml orig
check() {
    result=$(sh run.sh 0 "$1" | grep '^HP ')
    [ "$result" = "$2" ] || { echo "Unexpected $1: $result"; exit 1; }
}
check READ 'HP true 0'
for op in ON OFF; do
    if sh run.sh 0 "$op"; then exit 1; fi
done
cmp orig common.xml
grep -v ads_enable orig >common.xml
check READ 'HP true 0'
touch common.xml.bak
if sh run.sh 0 READ; then exit 1; fi
rm common.xml.bak
sed '/secure_verify_enable/p' orig >common.xml
if sh run.sh 0 READ; then exit 1; fi
echo "Installer settings: read-only, rejected legacy operations, backup and duplicate checks passed"
END
} | adb -s "$1" shell 'su -c "sh -s"'
