"""Local smoke checks for the isolated review launcher. No external data needed."""
from pathlib import Path
from tempfile import TemporaryDirectory
import secrets
import unittest

import bcrypt
import review


class ProfileTests(unittest.TestCase):
    def test_first_launch_uses_synthetic_data_and_does_not_reset_it(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            chosen = secrets.token_urlsafe(16)
            path = review.seed_file(root, lambda: chosen)
            contents = path.read_text(encoding="utf-8")
            self.assertNotIn(chosen, contents)
            self.assertNotIn("!LOCAL_SETUP_REQUIRED!", contents)
            self.assertIn("人工智能基础", contents)
            self.assertIn("student16", contents)
            self.assertIn("t_exam", contents)
            self.assertEqual(contents.count("INSERT INTO t_lesson ("), 16)
            self.assertEqual(contents.count("INSERT INTO t_teaching_class ("), 2)
            teacher = next(line for line in contents.splitlines() if line.startswith("INSERT INTO t_user (") and "'teacher'" in line)
            self.assertTrue(bcrypt.checkpw(chosen.encode(), teacher.split("'")[3].encode()))
            self.assertEqual(path, review.seed_file(root, lambda: self.fail("unexpected reset")))
            self.assertEqual(path.read_text(encoding="utf-8"), contents)

    def test_short_password_does_not_write_a_file(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            with self.assertRaises(ValueError):
                review.seed_file(root, lambda: "short")
            self.assertFalse(list(root.iterdir()))


if __name__ == "__main__":
    unittest.main()

