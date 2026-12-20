#!/bin/sh
# Docker получает путь на хосте, хотя Compose запущен внутри Jenkins.
set -eu
src=$(docker inspect --format '{{range .Mounts}}{{if eq .Destination "/project"}}{{.Source}}{{end}}{{end}}' "$(hostname)")
case "$src" in
  /*) printf '%s\n' "$src" ;;
  [A-Za-z]:[\\/]*)
    drive=$(printf '%s' "${src%%:*}" | tr 'A-Z' 'a-z')
    path=$(printf '%s' "${src#*:}" | tr '\134' '/')
    printf '/run/desktop/mnt/host/%s%s\n' "$drive" "$path"
    ;;
  *) echo 'Не найден путь проекта на хосте' >&2; exit 1 ;;
esac
