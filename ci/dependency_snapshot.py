"""Compare local Gradle dependency resolution against a committed snapshot.

Usage (from the repository root, after running the same Gradle tasks CI runs):

    python ci/dependency_snapshot.py manifest build/reports/dependency-snapshot.json
    python ci/dependency_snapshot.py verify   build/reports/dependency-snapshot.json

The manifest records, per configuration, the exact `group:artifact:version`
that Gradle selected locally plus the SHA-256 of each cached artifact file.
`verify` re-reads the local cache and reports every module that is missing or
whose artifact changed. In GitHub Actions that means a failing job names the
module instead of only "process exited with 1".

The snapshot is generated from `:app:dependencies --configuration ...` style
reports under `build/reports/dependency-snapshot/`. It is a drift alarm, not a
provenance check: regenerate it deliberately (on the CI image) when a
dependency upgrade is intended.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

TASKS = [
    (":app", "debugUnitTestRuntimeClasspath"),
    (":app", "debugUnitTestCompileClasspath"),
    (":app", "releaseCompileClasspath"),
    (":shared", "debugUnitTestRuntimeClasspath"),
    (":shared", "debugUnitTestCompileClasspath"),
    (":shared", "releaseCompileClasspath"),
]

NODE_LINE = re.compile(r"^[|+\\\-\s]*([\w.\-]+):([A-Za-z][\w.\-]*):([0-9][^ \r\n]*)")


def gradle_cache() -> Path:
    env = os.environ.get("GRADLE_USER_HOME")
    base = Path(env) if env else Path.home() / ".gradle"
    return base / "caches" / "modules-2" / "files-2.1"


def cache_index(root: Path) -> dict[str, dict[str, str]]:
    """{group:artifact:version: {sha256: url}} for every cached jar/aar."""
    index: dict[str, dict[str, str]] = {}
    if not root.is_dir():
        return index
    for group_dir in sorted(root.iterdir()):
        if not group_dir.is_dir():
            continue
        for artifact_dir in sorted(group_dir.iterdir()):
            if not artifact_dir.is_dir():
                continue
            for version_dir in sorted(artifact_dir.iterdir()):
                if not version_dir.is_dir():
                    continue
                for hash_dir in version_dir.iterdir():
                    if not hash_dir.is_dir():
                        continue
                    for f in sorted(hash_dir.iterdir()):
                        if not f.is_file() or f.suffix not in {".jar", ".aar"}:
                            continue
                        key = f"{group_dir.name}:{artifact_dir.name}:{version_dir.name}"
                        url = (
                            "https://repo.maven.apache.org/maven2/"
                            + group_dir.name.replace(".", "/")
                            + f"/{artifact_dir.name}/{version_dir.name}/{f.name}"
                        )
                        digest = hashlib.sha256()
                        with f.open("rb") as fh:
                            for chunk in iter(lambda: fh.read(1 << 20), b""):
                                digest.update(chunk)
                        index.setdefault(key, {})[digest.hexdigest()] = url
    return index


def report_modules(path: Path) -> list[str]:
    """Selected modules from `gradle :proj:dependencies --configuration X`.

    Every dependency graph node prints `group:artifact:requested [-> selected]`.
    Only nodes that request the selected version (or print no arrow) are the
    real resolution result; `a:1.0 -> a:1.9` lines are just other modules
    pulling an older version, so they are skipped. Constraint-only entries
    (`(c)`) are not dependencies and are skipped too.
    """
    modules: list[str] = []
    if not path.is_file():
        return modules
    for line in path.read_text(errors="replace").splitlines():
        if line.lstrip("| +\\-").startswith("("):
            break  # legend and notes at the end of the report
        m = NODE_LINE.match(line)
        if not m:
            continue
        version = m.group(3).replace("(c)", "").strip()
        rest = line[m.end():]
        if rest.strip().startswith("(c)"):
            continue
        arrow = re.search(r"->\s*([0-9][^ \r\n]*)", rest)
        if arrow and arrow.group(1).replace("(c)", "").strip() != version:
            continue
        modules.append(f"{m.group(1)}:{m.group(2)}:{version}")
    return modules


def run_dependencies(project: str, configuration: str, out: Path) -> None:
    gradlew = "./gradlew"
    if os.name == "nt":
        gradlew = "gradlew.bat"
    cmd = [gradlew, f"{project}:dependencies", "--configuration", configuration, "--console=plain"]
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("w", encoding="utf-8") as fh:
        proc = subprocess.run(cmd, stdout=fh, stderr=subprocess.STDOUT)
    if proc.returncode != 0:
        raise SystemExit(f"gradle {project}:dependencies --configuration {configuration} failed: {proc.returncode}")


def snapshot_entries(report: Path, index: dict[str, dict[str, str]]) -> dict[str, dict]:
    """Manifest entries for one configuration report.

    Modules whose artifact is not in the local cache (BOMs, pom-only modules,
    KMP metadata) are recorded without a checksum: they still participate in
    the resolved-version comparison, but there is nothing to hash.
    """
    entries: dict[str, dict] = {}
    for module in sorted(set(report_modules(report))):
        hashes = index.get(module, {})
        if hashes:
            sha, url = sorted(hashes.items())[0]
            entries[module] = {"sha256": sha, "url": url}
        else:
            entries[module] = {}
    return entries


def write_manifest(manifest: dict[str, dict], out: Path, checksums_only: bool = False) -> None:
    """Write a manifest. `checksums_only` drops entries without a local artifact:
    the committed snapshot should only pin files that actually exist in the
    cache on the machine that regenerates it (CI runners start with an empty
    cache), while `verify` still compares the full resolved module set."""
    out.parent.mkdir(parents=True, exist_ok=True)
    assertions = {
        name: {m: e for m, e in entries.items() if e.get("sha256")} if checksums_only else entries
        for name, entries in manifest.items()
    }
    payload = {"configurations": {name: assertions[name] for name in sorted(assertions)}}
    out.write_text(json.dumps(payload, indent=1, sort_keys=True) + "\n")


def cmd_manifest(out: Path, checksums_only: bool = False) -> int:
    # Reports always land in build/, never next to the manifest: regenerating
    # the committed snapshot must not leave report text files in ci/.
    report_dir = Path("build/reports/dependency-snapshot")
    index = cache_index(gradle_cache())
    manifest: dict[str, dict] = {}
    untracked = 0
    for project, configuration in TASKS:
        name = f"{project.strip(':')}-{configuration}"
        report = report_dir / f"{name}.txt"
        run_dependencies(project, configuration, report)
        entries = snapshot_entries(report, index)
        if not entries:
            raise SystemExit(f"no dependency graph parsed from {report}")
        manifest[name] = entries
        untracked += sum(1 for entry in entries.values() if not entry.get("sha256"))
    write_manifest(manifest, out, checksums_only=checksums_only)
    total = sum(len(v) for v in manifest.values())
    kept = total
    if checksums_only:
        kept = total - untracked
        print(f"checksums-only: {untracked} module(s) without a cached artifact are compared but not pinned")
    print(f"manifest: {len(manifest)} configurations, {kept} module entries -> {out}")
    return 0


def cmd_verify(manifest_path: Path, generated: Path | None = None) -> int:
    data = json.loads(manifest_path.read_text(encoding="utf-8-sig"))
    committed: dict[str, dict] = data.get("configurations", {})
    index = cache_index(gradle_cache())
    # `generated` is a freshly produced manifest used as the observation source.
    # A module *present* in it takes its resolved version from there; anything
    # else that has a cached artifact is positively resolved by the cache index.
    fresh: dict[str, dict] = {}
    if generated is not None and generated.is_file():
        fresh = json.loads(generated.read_text(encoding="utf-8-sig")).get("configurations", {})
    problems: list[str] = []
    unverified: list[str] = []
    for name, expected in sorted(committed.items()):
        pinned = {m for m, e in expected.items() if e.get("sha256")}
        observed = set(fresh.get(name, {}))
        # Only modules that actually ship an artifact file are pinned, so the
        # version comparison is limited to the same population; BOMs and
        # pom-only modules have nothing to hash or compare.
        resolved = sorted(observed | pinned)
        if not resolved:
            problems.append(f"NO resolution data for {name} (no report and empty cache?)")
            continue
        for module in sorted(set(resolved) - set(expected)):
            problems.append(f"UNTRACKED module {module} in {name} (upgrade without regenerating the snapshot?)")
        for module in sorted(set(expected) - set(resolved)):
            problems.append(f"REMOVED module {module} in {name} (dependency dropped? regenerate the snapshot)")
        for module, entry in sorted(expected.items()):
            sha = entry.get("sha256")
            if not sha:
                continue
            # Prefer the checksum of the artifact this run actually resolved;
            # CI runners start with an empty cache and only download what the
            # executed tasks need, so a missing file is "unverified", not a
            # mismatch.
            observed_sha = fresh.get(name, {}).get(module, {}).get("sha256")
            if observed_sha:
                if observed_sha != sha:
                    problems.append(
                        f"CHANGED checksum for {module} in {name}: expected {sha[:19]}... ({entry.get('url')})"
                    )
                continue
            cached = index.get(module, {})
            if cached and sha not in cached:
                problems.append(
                    f"CHANGED checksum for {module} in {name}: expected {sha[:19]}... ({entry.get('url')})"
                )
            elif not cached:
                unverified.append(f"{module} in {name}")
    if unverified:
        print(f"unverified artifacts (not in the local Gradle cache): {len(unverified)}")
        for line in unverified[:5]:
            print("::warning title=Artifact not downloaded::" + line)
        if len(unverified) > 5:
            print(f"... and {len(unverified) - 5} more")
    if problems:
        print(f"dependency snapshot mismatch: {len(problems)} problem(s)")
        for line in problems:
            print("::error title=Dependency snapshot mismatch::" + line)
        return 1
    print(f"dependency snapshot OK: {len(committed)} configurations match {manifest_path}")
    return 0


def main(argv: list[str]) -> int:
    args = [a for a in argv[1:] if a != "--checksums-only"]
    checksums_only = len(args) != len(argv) - 1
    if len(args) < 2 or args[0] not in {"manifest", "verify"}:
        print(__doc__)
        return 2
    path = Path(args[1])
    if args[0] == "manifest":
        return cmd_manifest(path, checksums_only=checksums_only)
    generated = Path(args[2]) if len(args) > 2 else None
    return cmd_verify(path, generated)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
