"""Exercise positive and negative validation cases independently of Codex."""

from contextlib import redirect_stderr, redirect_stdout
import io
from pathlib import Path
import tempfile
import unittest

from scripts.validate_agents import PROJECT_ROOT, ROLES, main, validate_project


class AgentConfigurationTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.agents = self.root / ".codex" / "agents"
        self.agents.mkdir(parents=True)
        self.config = self.agents.parent / "config.toml"
        self.set_limit("4")
        for document in ("AGENTS.md", "README.md"):
            (self.root / document).write_text("Documentation\n", encoding="utf-8")
        for role in ROLES:
            self.write_role(role)

    def set_limit(self, value: str) -> None:
        self.config.write_text(
            f"[agents]\nmax_concurrent_threads_per_session = {value}\n",
            encoding="utf-8",
        )

    def write_role(self, role: str, *, name: str | None = None,
                   description: str = '"Role description"',
                   instructions: str = '"Instructions"',
                   extra: str = "") -> None:
        (self.agents / f"{role}.toml").write_text(
            f'name = "{name or role}"\n'
            f"description = {description}\n"
            f"developer_instructions = {instructions}\n"
            f"{extra}\n", encoding="utf-8",
        )

    def test_repository_configuration(self) -> None:
        self.assertEqual(validate_project(PROJECT_ROOT), [])

    def test_valid_fixture(self) -> None:
        for value in ("1", "4"):
            with self.subTest(value=value):
                self.set_limit(value)
                self.assertEqual(validate_project(self.root), [])

    def test_rejects_invalid_concurrency(self) -> None:
        for value in ("0", "5", "true", '"4"', "4.0"):
            with self.subTest(value=value):
                self.set_limit(value)
                self.assertTrue(any("max_concurrent" in error
                                    for error in validate_project(self.root)))

    def test_unexpected_global_settings_fail(self) -> None:
        previous = self.config.read_text(encoding="utf-8")
        self.config.write_text('approval_policy = "never"\n' + previous,
                               encoding="utf-8")
        self.assertTrue(any("only the agents table" in error
                            for error in validate_project(self.root)))

    def test_unexpected_agent_settings_fail(self) -> None:
        with self.config.open("a", encoding="utf-8") as file:
            file.write("enabled = false\n")
        self.assertTrue(any("unexpected or missing agents setting" in error
                            for error in validate_project(self.root)))

    def test_unexpected_role_settings_fail(self) -> None:
        self.write_role("qa", extra='sandbox_mode = "danger-full-access"')
        self.assertIn(".codex/agents/qa.toml: unexpected role setting",
                      validate_project(self.root))

    def test_empty_document_fails(self) -> None:
        (self.root / "README.md").write_text("  \n", encoding="utf-8")
        self.assertIn("README.md: required document is empty",
                      validate_project(self.root))

    def test_missing_config_fails(self) -> None:
        self.config.unlink()
        self.assertTrue(any("config.toml" in error
                            for error in validate_project(self.root)))

    def test_missing_role_fails(self) -> None:
        (self.agents / "security.toml").unlink()
        self.assertIn(".codex/agents/security.toml: required role is missing",
                      validate_project(self.root))

    def test_unexpected_role_fails(self) -> None:
        self.write_role("extra")
        self.assertIn(".codex/agents/extra.toml: unexpected role",
                      validate_project(self.root))

    def test_malformed_role_fails(self) -> None:
        (self.agents / "qa.toml").write_text("name = [", encoding="utf-8")
        self.assertTrue(any("invalid TOML" in error and "qa.toml" in error
                            for error in validate_project(self.root)))

    def test_mismatched_role_name_fails(self) -> None:
        self.write_role("qa", name="other")
        self.assertIn(".codex/agents/qa.toml: name must match filename",
                      validate_project(self.root))

    def test_empty_or_nonstring_fields_fail(self) -> None:
        self.write_role("architect", description='"  "', instructions="false")
        errors = validate_project(self.root)
        self.assertTrue(any("description" in error for error in errors))
        self.assertTrue(any("developer_instructions" in error for error in errors))

    def test_explicit_model_override_fails(self) -> None:
        self.write_role("security", extra='model = "any-model"')
        self.assertTrue(any("inherit" in error for error in validate_project(self.root)))

    def test_missing_document_fails(self) -> None:
        (self.root / "AGENTS.md").unlink()
        self.assertTrue(any("AGENTS.md" in error
                            for error in validate_project(self.root)))

    def test_symlink_role_not_read(self) -> None:
        role_path = self.agents / "security.toml"
        role_path.unlink()
        role_path.symlink_to(self.agents / "qa.toml")
        self.assertIn(".codex/agents/security.toml: symbolic links are not allowed",
                      validate_project(self.root))

    def test_cli_status(self) -> None:
        stdout, stderr = io.StringIO(), io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            self.assertEqual(main(["--root", str(self.root)]), 0)
            self.config.unlink()
            self.assertEqual(main(["--root", str(self.root)]), 1)
        self.assertIn("Validated 7 agent roles", stdout.getvalue())
        self.assertIn("config.toml", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
