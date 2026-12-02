#!/bin/sh
# omalauncher: Claude Code's hooks say here when it works, so the phone's processor stays on only then (KeepAlive.kt).
# A file per session in /run/user/0/awake holds the pid of its claude; on renews it, off removes it.
dir=/run/user/0/awake
input=$(cat)
id=$(printf '%s' "$input" | tr -d '\n' | sed -n 's/^[^}]*"session_id" *: *"\([A-Za-z0-9-]*\)".*/\1/p')
[ -n "$id" ] || exit 0
case $1 in
on)
    pid=$PPID
    while [ "${pid:-0}" -gt 1 ]; do
        read -r name 2>/dev/null < "/proc/$pid/comm" || exit 0
        [ "$name" = claude ] && break
        pid=$(sed 's/.*) . \([0-9]*\).*/\1/' "/proc/$pid/stat" 2>/dev/null)
    done
    [ "${pid:-0}" -gt 1 ] || exit 0
    mkdir -p "$dir" && echo "$pid" > "$dir/$id"
    ;;
off)
    # A turn can end with commands still running in the background: those keep it until they're done or it runs out.
    case $input in *'"background_tasks":[{'*) exit 0 ;; esac
    rm -f "$dir/$id"
    ;;
esac
exit 0
