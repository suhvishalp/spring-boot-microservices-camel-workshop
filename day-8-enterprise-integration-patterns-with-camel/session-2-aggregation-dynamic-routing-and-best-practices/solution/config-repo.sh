#!/usr/bin/env sh
# Makes the configuration repository the config server reads: a local Git repository, so that the course works
# without a network. The files come from the folder config-repo/ of this project.
#
#   ./config-repo.sh            make local-config-repo/ (branch main, one commit) if it is not there yet
#   ./config-repo.sh --reset    throw it away and make it again from config-repo/
#
# run.sh calls this. Afterwards local-config-repo/ is yours: change a file there, commit, and the config server
# serves the commit with its next answer:
#   cd local-config-repo && git commit -am "Bulk discount 8%"
# Windows: config-repo.cmd does the same. Needs git.
set -eu
cd "$(dirname "$0")"

TARGET="local-config-repo"

if [ "${1:-}" = "--reset" ]; then
  rm -rf "$TARGET"
fi

if [ -d "$TARGET/.git" ]; then
  echo "The configuration repository is there: $TARGET ($(git -C "$TARGET" log --oneline | wc -l | tr -d ' ') commit(s)). --reset makes it again."
  exit 0
fi

mkdir -p "$TARGET"
cp config-repo/*.yml "$TARGET/"
git -C "$TARGET" init -q -b main
git -C "$TARGET" add -A
# A name for the commits of this repository only; nothing is signed and nothing is pushed.
git -C "$TARGET" -c user.name="ShopCentral" -c user.email="config@shopcentral.example" -c commit.gpgsign=false \
  commit -q -m "The configuration of ShopCentral"
git -C "$TARGET" config user.name "ShopCentral"
git -C "$TARGET" config user.email "config@shopcentral.example"
git -C "$TARGET" config commit.gpgsign false
echo "Made the configuration repository: $(pwd)/$TARGET"
