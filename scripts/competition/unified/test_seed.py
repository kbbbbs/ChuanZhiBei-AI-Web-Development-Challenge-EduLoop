"""Run with python -m unittest discover scripts/competition/unified."""
import unittest
import sqlite3
import re
from seed import build, RES


class SceneTest(unittest.TestCase):
    def check_scene(self, small):
        sql = build(small)
        db = sqlite3.connect(':memory:')
        self.addCleanup(db.close)
        for table, cols in re.findall(r'INSERT INTO (\w+) \(([^)]+)\)', sql):
            db.execute(f'CREATE TABLE IF NOT EXISTS {table} ({cols})')
        db.executescript(sql)
        db.execute("UPDATE t_lesson SET content='edited' WHERE id=1006107")
        db.executescript(sql)
        one = lambda q: db.execute('SELECT '+q).fetchone()[0]
        self.assertEqual(one('count(*) FROM t_course'), 1)
        self.assertEqual(one('count(*) FROM t_chapter'), 8)
        self.assertEqual(one('count(*) FROM t_lesson'), 16)
        self.assertEqual(one('content FROM t_lesson WHERE id=1006107'), 'edited')
        self.assertEqual(one("count(*) FROM t_lesson WHERE status=1 AND duration=2700 AND resource_type='markdown'"),16)
        self.assertEqual(one('count(*) FROM t_teaching_class WHERE course_open=TRUE'), 2)
        self.assertIn('实验导读',one('title FROM t_lesson WHERE id=1006108 AND chapter_id=1006004 AND sort_order=2'))
        self.assertEqual(one('count(distinct student_id) FROM t_class_student'), 2 if small else 16)
        names = db.execute('SELECT u.username FROM t_class_student c JOIN t_user u ON u.id=c.student_id ORDER BY c.id').fetchall()
        self.assertEqual(names, [('student'+str(i),) for i in range(1,3 if small else 17)])
        self.assertEqual(one("username FROM t_user WHERE id=1003901"), "teacher")
        base = (RES/'contest-demo-seed.sql').read_text(encoding='utf8')
        for role in ('teacher', 'student'):
            verifier = re.search(r"SELECT \d+,\s*'"+role+r"',\s*'([^']+)'",base)[1]
            self.assertTrue(all(row[0]==verifier for row in db.execute('SELECT password FROM t_user WHERE username LIKE ?', (role+'%',))))
        self.assertEqual(one('count(*) FROM t_learning_progress WHERE lesson_id>=1006108'), 0)
        self.assertEqual(one('count(*) FROM t_learning_progress WHERE progress=100'), 14 if small else 108)
        self.assertEqual(one('count(*) FROM t_learning_progress WHERE lesson_id=1006107 AND student_id IN (1003902,1005922,1005941)'), 2 if small else 3)
        self.assertNotIn('两组损失曲线',sql)

    def test_probe(self):
        self.check_scene(True)

    def test_full(self):
        self.check_scene(False)
