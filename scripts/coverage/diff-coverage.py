#!/usr/bin/env python3
import argparse
from collections import defaultdict
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET


def git(*args):
    return subprocess.check_output(["git", *args], text=True)


def changed_lines(base):
    files = defaultdict(set)
    path = None
    for line in git("diff", "--no-ext-diff", "--no-color", "-U0", base, "--", ":(glob)**/src/main/java/**/*.java").splitlines():
        if line.startswith("+++ "):
            path = line[6:] if line.startswith("+++ b/") else None
        elif path and (match := re.match(r"^@@ .* \+(\d+)(?:,(\d+))? @@", line)):
            start = int(match[1])
            files[path].update(range(start, start + int(match[2] or 1)))
    for path in git("ls-files", "--others", "--exclude-standard", "--", ":(glob)**/src/main/java/**/*.java").splitlines():
        files[path].update(range(1, len(Path(path).read_text().splitlines()) + 1))
    return {path: lines for path, lines in files.items() if lines}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="origin/feature-try-ai-dlc")
    parser.add_argument("--threshold", type=int, default=80)
    args = parser.parse_args()
    files = changed_lines(git("merge-base", "HEAD", args.base).strip())
    covered = total = 0
    for path, changed in sorted(files.items()):
        module, _, source = path.partition("/src/main/java/")
        report = Path(module, "build/reports/jacoco/test/jacocoTestReport.xml")
        if not report.is_file():
            parser.exit(1, f"Missing JaCoCo report: {report}\n")
        package, _, filename = source.rpartition("/")
        lines = ET.parse(report).findall(f"./package[@name='{package}']/sourcefile[@name='{filename}']/line")
        if not lines:
            # JaCoCo leaves out classes without executable code (for example an interface with only
            # abstract methods and constants). Accept that only when the compiled class exists, so a
            # stale or missing report still fails.
            compiled = Path(module, "build/classes/java/main", package, filename.removesuffix(".java") + ".class")
            if compiled.is_file():
                print(f"{path}: no executable lines")
                continue
            parser.exit(1, f"Missing JaCoCo source: {path}\n")
        executable = [line for line in lines if int(line.attrib["nr"]) in changed]
        hits = sum(int(line.attrib["ci"]) > 0 for line in executable)
        print(f"{path}: {hits}/{len(executable)}")
        covered += hits
        total += len(executable)
    if not total:
        print("No executable changed Java lines")
        return 0
    print(f"Changed Java coverage: {covered}/{total} ({covered / total:.1%})")
    return int(covered * 100 < total * args.threshold)


if __name__ == "__main__":
    raise SystemExit(main())
