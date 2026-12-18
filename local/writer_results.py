"""Extract aggregate metrics from one completed writer benchmark log on stdin."""
import argparse
import csv
import sys

STAGES = (
    "orderPool prepare market processing ordercommit snapshot snapshotPool writePool firstWrite "
    "statement failedStatement afterFirst afterLast writecommit writerollback write"
).split()
WRITERS = ["OFF", "ORIGINAL", "BATCH", "MULTI"]


def rotation(bursts):
    for rep in range(6):
        for i in ([6] if bursts else range(10 if rep else 1)):
            for j in range(4):
                index = (rep + j + (0 if bursts else i)) % 4
                if bursts:
                    writer = WRITERS[2 + index // 2]
                    mode = ("ONCE", "RETRY")[index % 2]
                else:
                    writer = WRITERS[index]
                    mode = "ONCE" if index else "OFF"
                yield str(rep), str(6200 + i), writer, mode


def extract(lines, bursts):
    key = None
    results = []
    for line in lines:
        if line.startswith(("COMPARE ", "BURST ")):
            if key:
                raise ValueError("Incomplete run")
            if bursts:
                _, rep, writer, mode = line.split()
                seed = "6206"
            else:
                _, rep, seed, writer = line.split()
                mode = "OFF" if writer == "OFF" else "ONCE"
            key = (rep, seed, writer, mode)
            stages = {}
        elif line.startswith("STAGE ") and not line.startswith("STAGE check "):
            _, rep, seed, writer, name, count, stats, maximum = line.split()
            if not key or key[:3] != (rep, seed, writer) or name in stages or int(count) <= 0:
                raise ValueError("Unexpected stage")
            mean, median, p95, p99 = stats.split("/")
            if not 0 <= float(median) <= float(p95) <= float(p99) <= float(maximum):
                raise ValueError("Invalid percentiles")
            stages[name] = (mean, p99)
        elif line.startswith("SUSTAINED "):
            (_, seed, scenario, mode, rate, stats, maximum, cycles, first, commits,
             retries, gap, recovery, direct, downstream) = line.split()
            if not key or seed != key[1] or mode != key[3]:
                raise ValueError("Unexpected workload")
            if not 0 <= int(first) <= int(commits) <= int(cycles):
                raise ValueError("Invalid capture counts")
            if mode != "RETRY" and (retries != "0" or first != commits):
                raise ValueError("Unexpected retries")
            required = STAGES[:5]
            if writer != "OFF":
                required += ["snapshot", "snapshotPool", "writePool", "write"]
                if int(commits):
                    required += ["statement", "firstWrite", "afterFirst", "afterLast", "writecommit"]
                if first != cycles:
                    required += ["failedStatement", "writerollback"]
            if not set(required).issubset(stages):
                raise ValueError(f"Missing stages for {key}: {set(required) - stages.keys()}")
            timings = [v for stage in STAGES for v in stages.get(stage, ("", ""))]
            results.append([*key, scenario, rate, *stats.split("/"), maximum, cycles, first, commits,
                            retries, gap, recovery, direct, downstream, *timings])
            key = None
    if key or [tuple(row[:4]) for row in results] != list(rotation(bursts)):
        raise ValueError("Incomplete or out-of-order benchmark")
    return results[4:]  # omit the warm-up


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bursts", action="store_true", help="read the retry follow-up instead")
    rows = extract(sys.stdin, parser.parse_args().bursts)
    output = csv.writer(sys.stdout, lineterminator="\n")
    output.writerow(["rep", "seed", "writer", "mode", "scenario", "orders_per_second", "mean_ms",
                     "p50_ms", "p95_ms", "p99_ms", "max_ms", "cycles", "first_pass", "committed",
                     "retries", "longest_gap", "recovery_ms", "peak_direct", "peak_downstream"] +
                    [f"{stage}_{stat}_ms" for stage in STAGES for stat in ("mean", "p99")])
    output.writerows(rows)
