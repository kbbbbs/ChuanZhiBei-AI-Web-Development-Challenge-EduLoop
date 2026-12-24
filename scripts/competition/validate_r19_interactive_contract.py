#!/usr/bin/env python3
"""Verify the checked-in R19 contract and synthetic examples without network access."""

import argparse
from copy import deepcopy
import json
from pathlib import Path

from jsonschema import Draft202012Validator
from referencing import Registry, Resource


RESOURCE_DIR = (
    Path(__file__).resolve().parents[2]
    / "ai-learning-backend/src/main/resources/learning-content/r19"
)


def read_json(path):
    def unique_object(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError(f"{path}: duplicate JSON key {key}")
            result[key] = value
        return result

    def reject_constant(token):
        raise ValueError(f"{path}: non-JSON number {token}")

    return json.loads(
        path.read_text(encoding="utf-8"),
        object_pairs_hook=unique_object,
        parse_constant=reject_constant,
    )


def replace_value(document, pointer, value):
    tokens = [part.replace("~1", "/").replace("~0", "~") for part in pointer.split("/")[1:]]
    container = document
    for token in tokens[:-1]:
        container = container[int(token)] if isinstance(container, list) else container[token]
    key = int(tokens[-1]) if isinstance(container, list) else tokens[-1]
    container[key] = value


def verify(root):
    schemas = {path.relative_to(root).as_posix(): read_json(path) for path in sorted(root.rglob("*.schema.json"))}
    for schema in schemas.values():
        Draft202012Validator.check_schema(schema)
    schema_ids = {schema["$id"] for schema in schemas.values()}
    if len(schema_ids) != len(schemas):
        raise ValueError("R19 schema IDs must be unique")
    registry = Registry().with_resources(
        (schema["$id"], Resource.from_contents(schema)) for schema in schemas.values()
    )
    validators = {
        path: Draft202012Validator(schema, registry=registry) for path, schema in schemas.items()
    }

    lessons = {}
    lesson_blocks = {}
    component_count = 0
    activity_count = 0
    graded_projection_rejections = 0
    for component in read_json(root / "catalog.json")["components"]:
        lesson = read_json(root / component["example"])
        validators["lesson.schema.json"].validate(lesson)
        if lesson["lessonId"] in lesson_blocks:
            raise ValueError(f"Duplicate sample lesson ID: {lesson['lessonId']}")
        lessons[Path(component["example"]).name] = lesson
        lesson_blocks[lesson["lessonId"]] = {block["id"]: block for block in lesson["blocks"]}
        if len(lesson_blocks[lesson["lessonId"]]) != len(lesson["blocks"]):
            raise ValueError(f"Duplicate block ID in {lesson['lessonId']}")
        sample_student = deepcopy(lesson)
        sample_student["lessonReleaseId"] = "preview-contract-check"
        for authored, projected in zip(lesson["blocks"], sample_student["blocks"], strict=True):
            if not all(origin["type"] == "teaching-example" for origin in authored["origins"]):
                raise ValueError("Offline sample projection only handles teaching examples")
            if authored["type"] != "activity":
                continue
            expected = (component["id"], component["version"], component["completionMode"])
            found = (authored["componentId"], authored["componentVersion"], authored["completion"]["mode"])
            if found != expected:
                raise ValueError(f"{component['example']}: mismatched component registration")
            validators[component["configSchema"]].validate(authored["config"])
            projected["config"].pop("grading", None)
            projected["fallback"] = "活动暂不可用。"
            activity_count += 1

        student_validator = validators["student-lesson.schema.json"]
        student_validator.validate(sample_student)
        for authored, projected in zip(lesson["blocks"], sample_student["blocks"], strict=True):
            if authored["type"] == "activity" and component["graded"]:
                projected["config"]["grading"] = deepcopy(authored["config"]["grading"])
                if student_validator.is_valid(sample_student):
                    raise ValueError("Student schema accepted grading fields")
                del projected["config"]["grading"]
                graded_projection_rejections += 1
        component_count += 1

    structural_rejections = 0
    semantic_fixture_count = 0
    for case in read_json(root / "examples/invalid-cases.json"):
        sample = deepcopy(lessons[case["lesson"]])
        replace_value(sample, case["pointer"], case["value"])
        structurally_valid = validators["lesson.schema.json"].is_valid(sample)
        if case["expected"] == "schema-reject" and not structurally_valid:
            structural_rejections += 1
        elif case["expected"] == "semantic-reject" and structurally_valid:
            semantic_fixture_count += 1
        else:
            raise ValueError(f"Unexpected structural verdict for {case['lesson']} {case['pointer']}")

    events = read_json(root / "examples/learning-events.json")
    receipts = read_json(root / "examples/learning-receipts.json")
    for event, receipt in zip(events, receipts, strict=True):
        validators["learning-event.schema.json"].validate(event)
        validators["learning-receipt.schema.json"].validate(receipt)
        block = lesson_blocks[event["lessonId"]][event["activityId"]]
        if (event["eventId"], event["type"]) != (receipt["eventId"], receipt["type"]):
            raise ValueError(f"Receipt identity differs from {event['eventId']}")
        if event["activityVersion"] != block["activityVersion"]:
            raise ValueError(f"Activity version differs in {event['eventId']}")

    return {
        "schemaCount": len(schemas),
        "components": component_count,
        "lessons": len(lessons),
        "activities": activity_count,
        "structuralRejections": structural_rejections,
        "semanticFixturesRequireRuntimeCheck": semantic_fixture_count,
        "protectedGradingProjections": graded_projection_rejections,
        "eventReceiptPairs": len(events),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--resources", type=Path, default=RESOURCE_DIR)
    args = parser.parse_args()
    print(json.dumps(verify(args.resources.resolve()), ensure_ascii=False))


if __name__ == "__main__":
    main()

