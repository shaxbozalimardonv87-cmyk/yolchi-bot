#!/usr/bin/env python3
"""Read-only sampler for the four named local PoC containers; no message/credential inspection."""
import argparse
import datetime
import json
from pathlib import Path
import re
import subprocess
import time

root = Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser()
parser.add_argument("--container",default="yolchi-poc-benchmark")
parser.add_argument("--output",default="resources.jsonl")
args=parser.parse_args()
output = root / "reports" / args.output
names = [args.container, "yolchi-poc-kafka-1", "yolchi-poc-rabbitmq-1", "yolchi-poc-postgres-1"]


def docker(*args):
    return subprocess.run(["docker", *args], text=True, capture_output=True, timeout=15)


output.parent.mkdir(parents=True, exist_ok=True)
with output.open("a") as stream:
    for _ in range(160):  # bounded to 80 minutes; exit sooner once benchmark finishes
        state = docker("inspect", "--format", "{{.State.Running}}", names[0])
        if state.returncode or state.stdout.strip() != "true":
            break
        stats = docker("stats", "--no-stream", "--format", "{{json .}}", *names)
        top = docker("top", names[0], "-eo", "pid,comm,args")
        java_line = next((line for line in top.stdout.splitlines() if re.match(r"\s*\d+\s+java\s", line)), "")
        broker = re.search(r"--broker=(kafka|rabbit)", java_line)
        rate = re.search(r"--rate=(\d+)", java_line)
        duration = re.search(r"--duration=(\d+)", java_line)
        sample = {
            "utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
            "broker": broker.group(1) if broker else "between-runs",
            "requestedRate": int(rate.group(1)) if rate else None,
            "requestedSeconds": int(duration.group(1)) if duration else None,
            "containers": [json.loads(line) for line in stats.stdout.splitlines() if line.startswith("{")],
        }
        stream.write(json.dumps(sample) + "\n")
        stream.flush()
        time.sleep(30)
print(f"Resource samples saved: {output}")
