#!/usr/bin/env bash
# Flyway reminder (Star Next) — ao editar uma entidade JPA (ou mapeamento que
# afeta o schema), lembra que ddl-auto=validate exige uma migration Flyway nova,
# já sugerindo o próximo V{N}. Não bloqueia — apenas injeta contexto no modelo.
#
# Recebe o JSON do hook no stdin (PostToolUse/Write|Edit).
set -uo pipefail

f=$(jq -r '.tool_input.file_path // .tool_response.filePath // empty' 2>/dev/null)
[ -z "$f" ] && exit 0
case "$f" in
  *.java) ;;
  *) exit 0 ;;
esac
[ -f "$f" ] || exit 0

# Só reage a anotações que impactam o schema.
grep -qE '@(Entity|Table|Column|JoinColumn|JoinTable|ManyToOne|OneToMany|ManyToMany|OneToOne|Enumerated|Embedded|Lob)\b' "$f" 2>/dev/null || exit 0

mig_dir="src/main/resources/db/migration"
next="Vx"
if [ -d "$mig_dir" ]; then
  last=$(ls "$mig_dir" 2>/dev/null | grep -oE '^V[0-9]+' | grep -oE '[0-9]+' | sort -n | tail -1)
  [ -n "$last" ] && next="V$((last + 1))"
fi

msg=$(printf 'Editou uma entidade/mapeamento JPA (%s). O projeto usa ddl-auto=validate: qualquer mudança de schema exige uma migration Flyway nova. Se alterou colunas/tabelas/relacionamentos, crie %s__descricao.sql em %s. Se foi só lógica/anotação sem impacto no schema, ignore.' "$(basename "$f")" "$next" "$mig_dir")
jq -n --arg m "$msg" '{hookSpecificOutput:{hookEventName:"PostToolUse",additionalContext:$m}}'
exit 0
