#!/bin/sh
# Puts the command-line tool of one release into /opt/totum (ADR 267). Both images run it as their last layer, so that a
# new release makes that one layer and no other.
set -eu
version=${1:?usage: get-cli.sh <release, e.g. 0.1.800>}
from=https://github.com/dewijones92/totum/releases/download/v$version
cd "$(mktemp -d)"
curl -fsSLO --retry 3 "$from/totum-cli.tar.gz"
curl -fsSLO --retry 3 "$from/totum-cli.tar.gz.sha256"
sha256sum -c totum-cli.tar.gz.sha256
tar -xzf totum-cli.tar.gz -C /opt
rm -r "$PWD"
