#!/usr/bin/env bash
# Pre-commit guard (Star Next) — bloqueia `git commit` quando o stage contém
# chaves/certificados (.pem/.key/...), o arquivo .env, ou blocos de chave privada.
# Alinhado à regra do CLAUDE.md: "Nunca commitar segredos nem os arquivos .pem".
#
# Recebe o JSON do hook no stdin (PreToolUse/Bash). Decide via git diff --cached.
# Saída: JSON com permissionDecision "deny" quando encontra violação; senão nada.
set -uo pipefail

# Só interessa o que está staged (adicionado/copiado/modificado).
staged=$(git diff --cached --name-only --diff-filter=ACM 2>/dev/null || true)
[ -z "$staged" ] && exit 0

violations=""

# 1) Arquivos de chave/certificado por extensão.
keys=$(printf '%s\n' "$staged" | grep -iE '\.(pem|key|p12|pfx|jks|keystore)$' || true)
[ -n "$keys" ] && violations="${violations}• chaves/certificados staged:\n$(printf '%s' "$keys" | sed 's/^/    /')\n"

# 2) O próprio .env (segredos de ambiente).
envf=$(printf '%s\n' "$staged" | grep -E '(^|/)\.env(\.|$)' | grep -viE '\.env\.example$' || true)
[ -n "$envf" ] && violations="${violations}• arquivo .env staged (use .env.example):\n$(printf '%s' "$envf" | sed 's/^/    /')\n"

# 3) Conteúdo: bloco de chave privada em linhas adicionadas.
privkey=$(git diff --cached --diff-filter=ACM -U0 2>/dev/null \
  | grep -E '^\+' \
  | grep -E 'BEGIN (RSA |EC |OPENSSH |DSA |PGP )?PRIVATE KEY' || true)
[ -n "$privkey" ] && violations="${violations}• bloco de chave privada em conteúdo staged\n"

# 4) Conteúdo: credencial AWS hardcoded (AKIA...) em linhas adicionadas.
aws=$(git diff --cached --diff-filter=ACM -U0 2>/dev/null \
  | grep -E '^\+' \
  | grep -E 'AKIA[0-9A-Z]{16}' || true)
[ -n "$aws" ] && violations="${violations}• possível AWS Access Key ID (AKIA...) em conteúdo staged\n"

[ -z "$violations" ] && exit 0

reason=$(printf 'Commit bloqueado pelo pre-commit guard da Star Next:\n%bRemova do stage (git restore --staged <arquivo>) ou confirme que o arquivo está no .gitignore antes de commitar.' "$violations")
jq -n --arg r "$reason" '{hookSpecificOutput:{hookEventName:"PreToolUse",permissionDecision:"deny",permissionDecisionReason:$r}}'
exit 0
