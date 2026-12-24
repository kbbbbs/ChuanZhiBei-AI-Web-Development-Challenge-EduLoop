"""Generate re-runnable synthetic T05 SQL. This script does not connect to any database."""
import argparse
from datetime import datetime, timedelta
import json
from pathlib import Path

if __package__:
    from .bank import PAPERS
else:
    from bank import PAPERS


COURSE = 1005911
TEACHER = 1003901
ROSTERS = {1005931: (1003902, *range(1005922, 1005929)), 1005932: tuple(range(1005941, 1005949))}


def literal(value):
    if value is None:
        return "NULL"
    if isinstance(value, int):
        return str(value)
    if isinstance(value, (list, dict)):
        value = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
    return "'" + str(value).replace("'", "''") + "'"


def insert(table, row_id, **columns):
    values = ", ".join(literal(v) for v in columns.values())
    return (f"INSERT INTO t_{table} (id,{','.join(columns)}) SELECT {row_id}, {values} "
            f"WHERE NOT EXISTS (SELECT 1 FROM t_{table} WHERE id={row_id});")


def snapshot(question, order):
    """Same immutable fields as both Java SubmissionService.QuestionSnapshot records."""
    return {
        "questionType": "SINGLE_CHOICE" if question.choices else "SHORT_ANSWER",
        "stem": question.stem,
        "options": [dict(optionKey=chr(64 + n), optionContent=text, sortOrder=n)
                    for n, text in enumerate(question.choices, start=1)],
        "analysis": question.analysis,
        "maxScore": question.points,
        "correctAnswers": [question.answer],
        "sortOrder": order,
        "requiredAnswer": True,
    }


def grade(question, code, graded_at):
    if question.choices:
        if not "A" <= code <= chr(64 + len(question.choices)):
            raise ValueError(f"Unknown option {code} for {question.stem}")
        correct = code == question.answer
        return dict(student_answer=code, score=question.points if correct else 0, is_correct=int(correct),
                    grade_status=2, grader_id=None, grade_time=None, comment=None)
    response = question.responses[code]
    return dict(student_answer=response.text, score=sum(response.marks), is_correct=None,
                grade_status=4, grader_id=TEACHER, grade_time=graded_at, comment=response.feedback)


def submission(paper, question_base, session_id, class_id, student_id, seat, codes, start, end):
    kind = paper.kind
    record_id = 1011000 + 10 * (session_id - 1010200) + seat
    started = start + timedelta(minutes=seat % 4)
    submitted = started + timedelta(minutes=(32 if kind == "exam" else 18) + seat % 7)
    graded = end + timedelta(minutes=5 * seat)
    published = end + timedelta(hours=1)
    answers = [grade(q, code, graded) for q, code in zip(paper.questions, codes, strict=True)]
    objective = sum(a["score"] for a in answers if a["grade_status"] == 2)
    subjective = sum(a["score"] for a in answers if a["grade_status"] == 4)
    total = objective + subjective
    feedback = answers[-1]["comment"]
    yield insert(f"{kind}_record", record_id, **{f"{kind}_session_id": session_id},
                 student_id=student_id, candidate_id=str(student_id), start_time=started, submit_time=submitted,
                 total_score=total, objective_score=objective, subjective_score=subjective, status=2,
                 comment=feedback, create_time=started, update_time=graded)
    for order, (q, answer) in enumerate(zip(paper.questions, answers, strict=True), start=1):
        question_id = question_base + order
        answer_id = 1012000 + (record_id - 1011000) * 10 + order
        yield insert(f"{kind}_answer", answer_id, **{f"{kind}_record_id": record_id},
                     question_id=question_id, paper_question_id=question_id,
                     correct_answer=q.answer, question_snapshot=snapshot(q, order), **answer)
    yield insert("grade_record", record_id, student_id=student_id, class_id=class_id,
                 course_id=COURSE, teacher_id=TEACHER, grade_name=paper.title,
                 source_type=kind, source_id=session_id, score=total,
                 full_score=sum(q.points for q in paper.questions), grade_comment=feedback,
                 create_time=published, update_time=published)


def rows():
    for index, paper in enumerate(PAPERS, start=1):
        kind = paper.kind
        paper_id = 1010100 + index
        question_base = 1010000 + index * 10
        duration = 45 if kind == "exam" else 30
        start = datetime.fromisoformat(paper.date + " 09:00:00")
        end = start + timedelta(minutes=duration if kind == "exam" else 1440)
        created = start - timedelta(days=2)
        description = "《人工智能基础》合成教学样例，供历史答卷和学情分析演示。"
        yield insert(f"{kind}_paper", paper_id, course_id=COURSE, teacher_id=TEACHER,
                     title=paper.title, description=description, total_score=sum(q.points for q in paper.questions),
                     duration_minutes=duration, status=1, create_time=created, update_time=created)
        for order, q in enumerate(paper.questions, start=1):
            question_id = question_base + order
            yield insert("question", question_id, course_id=COURSE, teacher_id=TEACHER,
                         question_type="single" if q.choices else "short_answer", title=q.stem,
                         options=snapshot(q, order)["options"], answer=[dict(answerContent=q.answer, sortOrder=1)],
                         analysis=q.analysis, knowledge_point=q.topic, difficulty=1 if q.choices else 2,
                         score=q.points, status=1, create_time=created, update_time=created)
            yield insert(f"{kind}_paper_question", question_id, paper_id=paper_id,
                         question_id=question_id, score=q.points, sort_order=order, required_answer=1)
        for group, (class_id, roster) in enumerate(ROSTERS.items()):
            session_id = 1010201 + 2 * (index - 1) + group
            offset = timedelta(hours=group * 2)
            yield insert(f"{kind}_session", session_id, class_id=class_id, paper_id=paper_id,
                         teacher_id=TEACHER, title=paper.title, description=description,
                         start_time=start + offset, end_time=end + offset, duration=duration,
                         # The homework scheduler closes every expired session. Only exams
                         # have a distinct final state after publishing the results.
                         status=4 if kind == "exam" else 3, create_time=created,
                         update_time=end + offset + timedelta(hours=1))
            responses = (paper.class_a, paper.class_b)[group]
            for seat, (student, codes) in enumerate(zip(roster, responses, strict=True), start=1):
                if codes is not None:
                    yield from submission(paper, question_base, session_id, class_id, student, seat, codes,
                                          start + offset, end + offset)


def build():
    return "\n".join(rows()) + "\n"


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--output", type=Path, default=Path(__file__).with_name("assessment.sql"))
    args = cli.parse_args()
    args.output.write_text(build(), encoding="utf-8", newline="\n")
