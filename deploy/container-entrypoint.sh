#!/bin/sh
set -eu
if [ "$(id -u)" = 0 ]; then
  mkdir -p /data/keys /data/session
  chown 10001:10001 /data /data/keys /data/session
  exec su -s /bin/sh yolchi -c 'exec /opt/java/openjdk/bin/java -XX:MaxRAMPercentage=65 -jar /app/yolchi.jar'
fi
exec java -XX:MaxRAMPercentage=65 -jar /app/yolchi.jar
