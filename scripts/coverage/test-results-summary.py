#!/usr/bin/env python3
"""Gradle 테스트 결과 XML(build/test-results/<작업>/TEST-*.xml)을 모듈·작업별로 합계해 출력합니다(#58).

verify.sh가 `gradle test` 직후에 출력하고, 끝난 뒤 다시 실행해 결과 파일이 덮어써지지 않았는지 비교하는 데 씁니다.
실패·오류가 있어도 종료 코드는 0입니다(판정은 Gradle이 합니다).
"""
import argparse
import pathlib
import xml.etree.ElementTree as ET


def summarize(root: pathlib.Path):
    rows = {}
    for xml_file in sorted(root.glob("*/build/test-results/*/TEST-*.xml")):
        module = xml_file.parts[len(root.parts)]
        task = xml_file.parent.name
        suite = ET.parse(xml_file).getroot()
        counts = rows.setdefault((module, task), [0, 0, 0, 0, 0])
        counts[0] += 1
        for i, name in enumerate(("tests", "failures", "errors", "skipped"), start=1):
            counts[i] += int(suite.get(name, "0"))
    return rows


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default=".")
    args = parser.parse_args()
    rows = summarize(pathlib.Path(args.root).resolve())
    for (module, task), (classes, tests, failures, errors, skipped) in sorted(rows.items()):
        print(f"Gradle test results: {module} {task}: classes={classes} tests={tests} "
              f"failures={failures} errors={errors} skipped={skipped}")
    if not rows:
        print("Gradle test results: none")


if __name__ == "__main__":
    main()
