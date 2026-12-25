"""Validate the seven-role Codex orchestration configuration, without dependencies."""

from __future__ import annotations

import argparse
from pathlib import Path
import sys
import tomllib

ROLES = frozenset({
    "architect", "developer", "qa", "inspector",
    "security", "auto_fix", "release",
})
MAX_CONCURRENT = 4
PROJECT_ROOT = Path(__file__).resolve().parents[1]


def read_toml(path: Path, label: str, errors: list[str]) -> dict | None:
    """Read configuration without disclosing file contents or following symlinks."""
    if path.is_symlink():
        errors.append(f"{label}: symbolic links are not allowed")
        return None
    try:
        with path.open("rb") as file:
            return tomllib.load(file)
    except (OSError, UnicodeDecodeError, tomllib.TOMLDecodeError):
        errors.append(f"{label}: missing, unreadable, or invalid TOML")
        return None


def validate_project(root: Path) -> list[str]:
    """Return structural errors; an empty result indicates a valid configuration."""
    errors: list[str] = []
    for filename in ("AGENTS.md", "README.md"):
        document = root / filename
        if document.is_symlink() or not document.is_file():
            errors.append(f"{filename}: required regular file is missing")
            continue
        try:
            if not document.read_text(encoding="utf-8").strip():
                errors.append(f"{filename}: required document is empty")
        except (OSError, UnicodeDecodeError):
            errors.append(f"{filename}: required document is unreadable")

    codex_dir = root / ".codex"
    if codex_dir.is_symlink():
        return errors + [".codex: symbolic links are not allowed"]

    config = read_toml(codex_dir / "config.toml", ".codex/config.toml", errors)
    if config is not None:
        if set(config) != {"agents"}:
            errors.append(".codex/config.toml: only the agents table is allowed")
        agents = config.get("agents")
        if isinstance(agents, dict) and set(agents) != {
            "max_concurrent_threads_per_session"
        }:
            errors.append(".codex/config.toml: unexpected or missing agents setting")
        maximum = (
            agents.get("max_concurrent_threads_per_session")
            if isinstance(agents, dict) else None
        )
        if type(maximum) is not int or not 1 <= maximum <= MAX_CONCURRENT:
            errors.append(
                f".codex/config.toml: max_concurrent_threads_per_session "
                f"must be an integer from 1 to {MAX_CONCURRENT}"
            )

    roles_dir = codex_dir / "agents"
    if roles_dir.is_symlink() or not roles_dir.is_dir():
        return errors + [".codex/agents: required regular directory is missing"]
    actual = {path.stem for path in roles_dir.glob("*.toml")}
    for name in sorted(ROLES - actual):
        errors.append(f".codex/agents/{name}.toml: required role is missing")
    for name in sorted(actual - ROLES):
        errors.append(f".codex/agents/{name}.toml: unexpected role")

    for name in sorted(ROLES & actual):
        label = f".codex/agents/{name}.toml"
        role = read_toml(roles_dir / f"{name}.toml", label, errors)
        if role is None:
            continue
        required = {"name", "description", "developer_instructions"}
        if set(role) - required:
            errors.append(f"{label}: unexpected role setting")
        for key in sorted(required):
            value = role.get(key)
            if not isinstance(value, str) or not value.strip():
                errors.append(f"{label}: {key} must be a non-empty string")
        if role.get("name") != name:
            errors.append(f"{label}: name must match filename")
        if "model" in role or "model_reasoning_effort" in role:
            errors.append(f"{label}: model settings must inherit from the parent")
    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root", type=Path, default=PROJECT_ROOT,
        help="repository root (defaults to this script's repository)",
    )
    arguments = parser.parse_args(argv)
    errors = validate_project(arguments.root)
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print(f"Validated {len(ROLES)} agent roles and concurrency configuration.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
