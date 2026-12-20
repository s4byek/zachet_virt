#!/bin/bash
# Только для Ubuntu с NAT внутри VirtualBox.
set -eu
cd "$HOME/sop"
case "${1:-}" in
  37481|38671) first=$1 ;;
  *) echo 'bash transfer/vm/range.sh 37481 | 38671'; exit 2 ;;
esac
test -f .env
grep -qx 'BIND_IP=0.0.0.0' .env || { echo 'Expected VM settings'; exit 1; }
for key in APP_PORT KC_PORT JENKINS_PORT GRAFANA_PORT PROM_PORT; do
  grep -q "^$key=" .env || exit 1
done
cp -n .env .env.vm-backup
sed -i -e "s/^APP_PORT=.*/APP_PORT=$first/" \
       -e "s/^KC_PORT=.*/KC_PORT=$((first+1))/" \
       -e "s/^JENKINS_PORT=.*/JENKINS_PORT=$((first+2))/" \
       -e "s/^GRAFANA_PORT=.*/GRAFANA_PORT=$((first+3))/" \
       -e "s/^PROM_PORT=.*/PROM_PORT=$((first+4))/" .env
docker compose -f compose.jenkins.yaml up -d --force-recreate --no-build --pull never
