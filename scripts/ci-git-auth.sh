#!/usr/bin/env bash
# Prints `export ...` lines that let git (and cargo, with CARGO_NET_GIT_FETCH_WITH_CLI=true)
# fetch the private FFI repos with $FB_DEPS_TOKEN, through env-only git config. Nothing is
# written to ~/.gitconfig, so the token never persists on the runner.
#   eval "$(scripts/ci-git-auth.sh)"
#
# The rewrite is scoped to the core repos: a blanket github.com/0x000NULL/ rewrite
# would also catch repos outside the token's scope. credential.helper is reset so the
# host credential helper (none in the runner image anyway) is skipped.
set -euo pipefail
if [[ -z "${FB_DEPS_TOKEN:-}" ]]; then
    echo "::error::FB_DEPS_TOKEN is not set (repository secret, see README)" >&2
    exit 1
fi
i=0
for repo in GBA_Emulator crabapple olive mulberry pear fig coconut kiwi cherry durian plum kumquat starfruit; do
    echo "export GIT_CONFIG_KEY_$i='url.https://x-access-token:${FB_DEPS_TOKEN}@github.com/0x000NULL/${repo}.insteadOf'"
    echo "export GIT_CONFIG_VALUE_$i='https://github.com/0x000NULL/${repo}'"
    i=$((i + 1))
done
echo "export GIT_CONFIG_KEY_$i='credential.helper'"
echo "export GIT_CONFIG_VALUE_$i=''"
echo "export GIT_CONFIG_COUNT=$((i + 1))"
echo "export GIT_TERMINAL_PROMPT=0"
echo "export CARGO_NET_GIT_FETCH_WITH_CLI=true"
