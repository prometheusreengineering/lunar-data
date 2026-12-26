#!/usr/bin/env bash
# Records published.jsonl with the account Verity has (verity account login). Needs mvn package, port 443 free (on Linux:
# sudo sysctl -w net.ipv4.ip_unprivileged_port_start=443), and VERITY_CLI, the path of Verity's CLI jar.
set -euo pipefail
cd "$(dirname "$0")/.."

python -I scripts/lunar_client.py fetch lunar 1.21.11-fabric
cp launch/target/lunar-launch.jar replay/target/lunar-replay.jar lunar/
cp lunar/1.21.11-fabric/offline/multiver/lunar.jar lunar/ # its messages, for the recorder
rm -f published.jsonl lunar/setup/trust.p12
java -jar lunar/lunar-replay.jar record --setup lunar/setup --out published.jsonl &
trap 'kill %1' EXIT
until [ -f lunar/setup/trust.p12 ]; do kill -0 %1; sleep 1; done
java -jar "$VERITY_CLI" run verity-record.json -r record-report
head -1 published.jsonl
