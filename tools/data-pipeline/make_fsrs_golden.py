#!/usr/bin/env python3
"""Generate FSRS golden answers (200 cases) from the official py-fsrs package.

Usage (run with a Python environment that has `fsrs` installed):
    python -I make_fsrs_golden.py <out_json>

Pinned reference: py-fsrs 6.3.4 (FSRS-6 default parameters).
Scheduler config used for golden cases (aligned with app design: cross-day scheduling only,
deterministic answers):
    Scheduler(enable_fuzzing=False, learning_steps=(), relearning_steps=())
with default parameters, desired_retention=0.9, maximum_interval=36500.

App due-date rule (v2.2 §5.4): dueAt = startOfLocalDay(now + interval_days) in UTC+08:00.
The golden file stores both the official output and the app-mapped due_at_ms so the Kotlin
test can compare stability, difficulty, scheduled_days and dueAt.
"""
from __future__ import annotations

import datetime as dt
import importlib.metadata
import json
import random
import sys
from pathlib import Path

from fsrs import Card, Rating, Scheduler, State
from fsrs.scheduler import DEFAULT_PARAMETERS, FSRS_DEFAULT_DECAY

DAY_MS = 86_400_000
LOCAL_TZ = dt.timezone(dt.timedelta(hours=8), "Asia/Shanghai")
SEED = 20261220
CASE_COUNT = 200


def ms_to_utc(ms: int) -> dt.datetime:
    return dt.datetime.fromtimestamp(ms / 1000.0, tz=dt.timezone.utc)


def app_due_at_ms(now_ms: int, interval_days: int) -> int:
    local_now = dt.datetime.fromtimestamp(now_ms / 1000.0, tz=LOCAL_TZ)
    target_date = local_now.date() + dt.timedelta(days=interval_days)
    midnight = dt.datetime(target_date.year, target_date.month, target_date.day, tzinfo=LOCAL_TZ)
    return int(round(midnight.timestamp() * 1000))


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: make_fsrs_golden.py <out_json>", file=sys.stderr)
        return 2
    out_path = Path(sys.argv[1]).resolve()

    py_fsrs_version = importlib.metadata.version("fsrs")
    if py_fsrs_version != "6.3.4":
        print(f"ERROR: expected py-fsrs 6.3.4, got {py_fsrs_version}", file=sys.stderr)
        return 3

    scheduler = Scheduler(
        enable_fuzzing=False,
        learning_steps=(),
        relearning_steps=(),
    )
    assert list(scheduler.parameters) == list(DEFAULT_PARAMETERS)
    assert FSRS_DEFAULT_DECAY == DEFAULT_PARAMETERS[20]

    rng = random.Random(SEED)
    base_ms = int(dt.datetime(2026, 12, 20, 2, 0, tzinfo=dt.timezone.utc).timestamp() * 1000)
    elapsed_choices = [0.0, 0.25, 0.9, 1.0, 1.5, 2.0, 3.2, 4.0, 7.5, 12.0, 20.0, 45.0, 100.0]
    status_choices = ["REVIEW", "LEARNING", "RELEARNING"]

    cases = []
    for i in range(CASE_COUNT):
        word_id = i + 1
        rating_value = (i % 4) + 1
        rating = Rating(rating_value)
        now_ms = base_ms + rng.randrange(0, 240) * DAY_MS + rng.randrange(0, 86_400) * 1000
        now_dt = ms_to_utc(now_ms)

        if i % 2 == 0:
            # New word: official Card() starts in Learning with no stability/difficulty/last_review.
            card = Card(card_id=word_id, due=now_dt)
            updated, _log = scheduler.review_card(card, rating, review_datetime=now_dt)
            interval_days = (updated.due - now_dt).days
            assert updated.due - now_dt == dt.timedelta(days=interval_days)
            cases.append({
                "word_id": word_id,
                "kind": "first",
                "rating": rating_value,
                "now_ms": now_ms,
                "expected": {
                    "status": "RELEARNING" if rating == Rating.Again else "LEARNING",
                    "stability": updated.stability,
                    "difficulty": updated.difficulty,
                    "scheduled_days": float(interval_days),
                    "due_at_ms": app_due_at_ms(now_ms, interval_days),
                    "official_due_ms": int(updated.due.timestamp() * 1000),
                    "reps": 1,
                    "lapses": 1 if rating == Rating.Again else 0,
                },
            })
        else:
            elapsed_days = elapsed_choices[(i // 2) % len(elapsed_choices)]
            elapsed_ms = int(round(elapsed_days * DAY_MS))
            last_review_at = now_ms - elapsed_ms
            stability = round(rng.uniform(0.5, 150.0), 4)
            difficulty = round(rng.uniform(1.0, 10.0), 4)
            reps = rng.randint(1, 8)
            lapses = rng.randint(0, 5)
            status = status_choices[(i // 2 + rating_value) % len(status_choices)]
            # With learning/relearning steps disabled, official memory update + interval are
            # identical for Learning/Relearning/Review, so official card is built in Review state.
            card = Card(
                card_id=word_id,
                state=State.Review,
                step=None,
                stability=stability,
                difficulty=difficulty,
                due=ms_to_utc(last_review_at),
                last_review=ms_to_utc(last_review_at),
            )
            updated, _log = scheduler.review_card(card, rating, review_datetime=now_dt)
            interval_days = (updated.due - now_dt).days
            assert updated.due - now_dt == dt.timedelta(days=interval_days)
            cases.append({
                "word_id": word_id,
                "kind": "review",
                "rating": rating_value,
                "now_ms": now_ms,
                "input": {
                    "status": status,
                    "stability": stability,
                    "difficulty": difficulty,
                    "last_review_at": last_review_at,
                    "reps": reps,
                    "lapses": lapses,
                },
                "expected": {
                    "status": "RELEARNING" if rating == Rating.Again else "REVIEW",
                    "stability": updated.stability,
                    "difficulty": updated.difficulty,
                    "scheduled_days": float(interval_days),
                    "due_at_ms": app_due_at_ms(now_ms, interval_days),
                    "official_due_ms": int(updated.due.timestamp() * 1000),
                    "reps": reps + 1,
                    "lapses": lapses + (1 if rating == Rating.Again else 0),
                    "elapsed_days": elapsed_ms / DAY_MS,
                },
            })

    payload = {
        "py_fsrs_version": py_fsrs_version,
        "fsrs_algorithm": "FSRS-6",
        "generated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "seed": SEED,
        "case_count": len(cases),
        "timezone": "Asia/Shanghai (UTC+08:00); app dueAt = startOfLocalDay(now + interval_days)",
        "scheduler_config": {
            "desired_retention": scheduler.desired_retention,
            "learning_steps": [],
            "relearning_steps": [],
            "maximum_interval": scheduler.maximum_interval,
            "enable_fuzzing": scheduler.enable_fuzzing,
        },
        "parameters": [float(p) for p in scheduler.parameters],
        "cases": cases,
    }
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(payload, ensure_ascii=False, indent=1), encoding="utf-8")
    first_n = sum(1 for c in cases if c["kind"] == "first")
    print(f"wrote {len(cases)} cases ({first_n} first, {len(cases) - first_n} review) to {out_path}")
    print(f"py-fsrs {py_fsrs_version}, parameters={len(payload['parameters'])}, bytes={out_path.stat().st_size}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
