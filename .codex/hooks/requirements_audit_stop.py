#!/usr/bin/env python3
"""Remind Codex to audit requirements after production-code changes."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
from pathlib import Path


AUDIT_MARKERS = ("requirements audit", "需求文档审计", "requirements-doc")
CONFIG_PATH = Path(".codex/ai-project-workflow.json")
STATE_DIR_NAME = "codex-requirements-audit"


def read_payload() -> dict:
    try:
        value = json.load(sys.stdin)
    except Exception:
        return {}
    return value if isinstance(value, dict) else {}


def run_git(args: list[str]) -> str:
    result = subprocess.run(
        ["git", *args],
        check=False,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
    )
    return result.stdout if result.returncode == 0 else ""


def git_root() -> Path | None:
    value = run_git(["rev-parse", "--show-toplevel"]).strip()
    return Path(value) if value else None


def normalize_prefix(value: str) -> str:
    normalized = Path(os.path.normpath(value)).as_posix().strip("/")
    return "" if normalized == "." else f"{normalized}/"


def load_config(root: Path) -> dict:
    path = root / CONFIG_PATH
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}
    return data if isinstance(data, dict) else {}


def config_prefixes(config: dict, key: str) -> tuple[str, ...]:
    values = config.get(key, [])
    if not isinstance(values, list):
        return ()
    return tuple(
        prefix
        for item in values
        if isinstance(item, str) and (prefix := normalize_prefix(item)) is not None
    )


def path_matches(path: str, prefixes: tuple[str, ...]) -> bool:
    for prefix in prefixes:
        if not prefix or path == prefix.rstrip("/") or path.startswith(prefix):
            return True
    return False


def changed_paths() -> list[str]:
    tracked = run_git(["diff", "--name-only", "HEAD", "--"])
    untracked = run_git(["ls-files", "--others", "--exclude-standard"])
    return sorted(
        {
            line.strip()
            for output in (tracked, untracked)
            for line in output.splitlines()
            if line.strip()
        }
    )


def walk_strings(value: object):
    if isinstance(value, dict):
        for item in value.values():
            yield from walk_strings(item)
    elif isinstance(value, list):
        for item in value:
            yield from walk_strings(item)
    elif isinstance(value, str):
        yield value


def normalize_payload_path(value: str, root: Path) -> str | None:
    if not value or "\x00" in value:
        return None
    candidate = Path(value.strip())
    if candidate.is_absolute():
        try:
            return candidate.resolve().relative_to(root).as_posix()
        except ValueError:
            return None
    normalized = Path(os.path.normpath(candidate.as_posix()))
    if normalized.is_absolute() or str(normalized).startswith(".."):
        return None
    return normalized.as_posix()


def extract_paths(payload: dict, root: Path) -> set[str]:
    paths: set[str] = set()
    prefixes = (
        "*** Add File: ",
        "*** Update File: ",
        "*** Delete File: ",
        "*** Move to: ",
    )
    for text in walk_strings(payload):
        for line in text.splitlines():
            for prefix in prefixes:
                if line.startswith(prefix):
                    path = normalize_payload_path(line[len(prefix) :], root)
                    if path:
                        paths.add(path)
    tool_input = payload.get("tool_input")
    if isinstance(tool_input, dict):
        for key in ("file_path", "notebook_path"):
            value = tool_input.get(key)
            if isinstance(value, str):
                path = normalize_payload_path(value, root)
                if path:
                    paths.add(path)
    return paths


def is_requirements_path(path: str, config: dict) -> bool:
    return path_matches(path, config_prefixes(config, "requirements_roots"))


def is_production_path(path: str, config: dict) -> bool:
    if is_requirements_path(path, config):
        return False
    if path_matches(path, config_prefixes(config, "ignore_roots")):
        return False
    return path_matches(path, config_prefixes(config, "production_roots"))


def session_id(payload: dict) -> str | None:
    for key in (
        "session_id",
        "codex_session_id",
        "thread_id",
        "conversation_id",
        "resourceId",
        "resource_id",
    ):
        value = payload.get(key)
        if isinstance(value, str) and value:
            return value
    for key in ("CODEX_SESSION_ID", "CODEX_THREAD_ID"):
        value = os.environ.get(key)
        if value:
            return value
    return None


def state_file(root: Path, payload: dict) -> Path | None:
    current_session = session_id(payload)
    if not current_session:
        return None
    digest = hashlib.sha256(f"{root}:{current_session}".encode()).hexdigest()
    state_dir = run_git(["rev-parse", "--git-path", STATE_DIR_NAME]).strip()
    return Path(state_dir) / f"{digest}.json" if state_dir else None


def load_session_paths(root: Path, payload: dict) -> set[str]:
    path = state_file(root, payload)
    if path is None or not path.exists():
        return set()
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return set()
    return {item for item in data.get("paths", []) if isinstance(item, str)}


def save_session_paths(root: Path, payload: dict, paths: set[str]) -> None:
    path = state_file(root, payload)
    if path is None:
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    data = {"paths": sorted(load_session_paths(root, payload) | paths)}
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def clear_session_paths(root: Path, payload: dict) -> None:
    path = state_file(root, payload)
    if path is not None:
        path.unlink(missing_ok=True)


def assistant_reported_audit(payload: dict) -> bool:
    message = str(payload.get("last_assistant_message") or "").lower()
    return any(marker in message for marker in AUDIT_MARKERS)


def print_reminder(paths: list[str]) -> None:
    sample = "\n".join(f"- {path}" for path in paths[:12])
    more = "" if len(paths) <= 12 else f"\n- ... and {len(paths) - 12} more"
    reason = (
        "Production code changed, but no requirements document changed. "
        "Audit the owning requirements before finishing. Update the requirement "
        "when externally observable behavior changed; otherwise state "
        "'requirements audit: no requirements update needed' in the final response."
        f"\n\nChanged production paths:\n{sample}{more}"
    )
    print(json.dumps({"decision": "block", "reason": reason}, ensure_ascii=False))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--mark-code-change", action="store_true")
    args = parser.parse_args()
    payload = read_payload()
    root = git_root()
    if root is None:
        return 0
    os.chdir(root)
    config = load_config(root)
    if not config_prefixes(config, "production_roots"):
        return 0

    if args.mark_code_change:
        paths = {
            path
            for path in extract_paths(payload, root)
            if is_production_path(path, config) or is_requirements_path(path, config)
        }
        if paths:
            save_session_paths(root, payload, paths)
        return 0

    all_paths = changed_paths()
    if args.once:
        paths = set(all_paths)
    else:
        paths = load_session_paths(root, payload) & set(all_paths)
        if not paths:
            clear_session_paths(root, payload)
            return 0

    production_paths = sorted(path for path in paths if is_production_path(path, config))
    if not production_paths:
        if not args.once:
            clear_session_paths(root, payload)
        return 0
    if any(is_requirements_path(path, config) for path in all_paths):
        if not args.once:
            clear_session_paths(root, payload)
        return 0
    if not args.once and assistant_reported_audit(payload):
        clear_session_paths(root, payload)
        return 0

    print_reminder(production_paths)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
