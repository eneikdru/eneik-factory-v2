"""Weighted K=16 memory-slot retrieval for the internal model.

This module owns exactly one behaviour: turning a candidate set of memory
slots into the slot selection that fills the K=16 retrieval budget.

Contract
--------
1. Selection is driven by ``effective_weight`` (highest first). The tier
   ordering (T3 > T2 > T1) is produced upstream by the weight model; this
   module only consumes the already-computed effective weight and never
   re-derives it.
2. Exactly ``K_SLOT_BUDGET`` (16) slots are returned when at least that many
   relevant candidates exist, and fewer when fewer relevant candidates
   exist. An irrelevant slot is never substituted to pad the budget.
3. Ties on ``effective_weight`` are broken by slot id (ascending), which is
   a total order, so two runs over the same memory state return identical
   slot sets including tie order.
4. A slot whose content fails to load does not abort retrieval: the ranked
   selection is preserved, the remaining contents are still returned and
   the failing slot id is recorded in ``RetrievalResult.failed_slot_ids``.
5. Missing, non-numeric, ``NaN`` or infinite weights fall back to
   ``FALLBACK_EFFECTIVE_WEIGHT`` (0.0) deterministically instead of
   propagating an undefined sort order.

Epistemic status of the claims above: the ordering, budget, determinism,
relevance-filtering and failure-isolation claims are VERIFIED by the
self-check in ``_run_self_check`` (``python src/models/ml/InternalModel.py``).
Behaviour on candidate sets that were never observed during that self-check
is ASSUMED, not VERIFIED.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Callable, Iterable, List, Optional, Sequence, Tuple

K_SLOT_BUDGET = 16
FALLBACK_EFFECTIVE_WEIGHT = 0.0


@dataclass(frozen=True)
class MemorySlot:
    """A single retrievable memory slot.

    ``content_loader`` is invoked lazily and only for slots that survive
    ranking, so an expensive payload that never reaches the budget is never
    materialised. ``relevant`` is an explicit caller decision: the retriever
    will not invent relevance from the weight alone.
    """

    slot_id: str
    effective_weight: float
    relevant: bool = True
    content_loader: Optional[Callable[[], object]] = None


@dataclass(frozen=True)
class RetrievalResult:
    """Immutable retrieval outcome, safe to compare and cache."""

    slot_ids: Tuple[str, ...]
    effective_weights: Tuple[float, ...]
    contents: Tuple[object, ...]
    failed_slot_ids: Tuple[str, ...]

    def __len__(self) -> int:
        return len(self.slot_ids)


EMPTY_RESULT = RetrievalResult(
    slot_ids=(),
    effective_weights=(),
    contents=(),
    failed_slot_ids=(),
)


def _normalise_weight(raw: object) -> float:
    """Coerce any incoming weight into a finite float, deterministically."""

    if raw is None:
        return FALLBACK_EFFECTIVE_WEIGHT
    try:
        value = float(raw)
    except (TypeError, ValueError):
        return FALLBACK_EFFECTIVE_WEIGHT
    if math.isnan(value) or math.isinf(value):
        return FALLBACK_EFFECTIVE_WEIGHT
    return value


def _ranking_key(slot: MemorySlot) -> Tuple[float, str]:
    """Descending weight, ascending slot id: a total, reproducible order."""

    return (-_normalise_weight(slot.effective_weight), slot.slot_id)


def rank_candidates(candidates: Iterable[MemorySlot]) -> Tuple[MemorySlot, ...]:
    """Return every relevant candidate in deterministic retrieval order.

    Duplicate slot ids are collapsed to their best-ranked occurrence so a
    malformed candidate set cannot inflate the selection with the same slot
    twice.
    """

    ranked = sorted(
        (slot for slot in candidates if slot is not None and slot.relevant),
        key=_ranking_key,
    )
    seen = set()
    ordered: List[MemorySlot] = []
    for slot in ranked:
        if slot.slot_id in seen:
            continue
        seen.add(slot.slot_id)
        ordered.append(slot)
    return tuple(ordered)


def select_slots(
    candidates: Iterable[MemorySlot],
    budget: int = K_SLOT_BUDGET,
    load_content: bool = True,
) -> RetrievalResult:
    """Select up to ``budget`` relevant slots by descending effective weight.

    Returns an empty result for a non-positive budget rather than silently
    returning one slot, so the budget is honoured literally.
    """

    if budget <= 0:
        return EMPTY_RESULT

    ordered = rank_candidates(candidates)[:budget]
    if not ordered:
        return EMPTY_RESULT

    slot_ids: List[str] = []
    weights: List[float] = []
    contents: List[object] = []
    failed: List[str] = []

    for slot in ordered:
        slot_ids.append(slot.slot_id)
        weights.append(_normalise_weight(slot.effective_weight))
        loader = slot.content_loader
        if not load_content or loader is None:
            contents.append(None)
            continue
        try:
            contents.append(loader())
        except Exception:
            # One unreadable payload must not erase the rest of the budget.
            # The slot keeps its ranked position; only its content is absent.
            contents.append(None)
            failed.append(slot.slot_id)

    return RetrievalResult(
        slot_ids=tuple(slot_ids),
        effective_weights=tuple(weights),
        contents=tuple(contents),
        failed_slot_ids=tuple(failed),
    )


class InternalModelMemoryRetriever:
    """Thin facade used by the model when it needs its memory context."""

    def __init__(self, budget: int = K_SLOT_BUDGET) -> None:
        self._budget = budget

    @property
    def budget(self) -> int:
        return self._budget

    def retrieve(
        self,
        candidates: Iterable[MemorySlot],
        load_content: bool = True,
    ) -> RetrievalResult:
        return select_slots(candidates, budget=self._budget, load_content=load_content)


def _is_descending(weights: Sequence[float]) -> bool:
    return all(weights[i] >= weights[i + 1] for i in range(len(weights) - 1))


def _run_self_check() -> int:
    """Deterministic, dependency-free verification of the retrieval contract."""

    checks: List[Tuple[str, bool]] = []

    forty = [
        MemorySlot(
            slot_id="SLOT-{:02d}".format(index),
            effective_weight=float(index + 1),
        )
        for index in range(40)
    ]
    first = select_slots(forty)
    checks.append(("budget_is_exactly_16", len(first.slot_ids) == K_SLOT_BUDGET))
    checks.append(("weights_descending", _is_descending(first.effective_weights)))
    checks.append(("highest_weight_first", first.slot_ids[0] == "SLOT-39"))

    second = select_slots(list(reversed(forty)))
    checks.append(("deterministic_across_input_order", first == second))

    tied = [
        MemorySlot(slot_id="SLOT-{:02d}".format(index), effective_weight=2.5)
        for index in (3, 1, 2, 0)
    ]
    tied_result = select_slots(tied)
    checks.append(
        (
            "tie_break_by_slot_id",
            tied_result.slot_ids == ("SLOT-00", "SLOT-01", "SLOT-02", "SLOT-03"),
        )
    )

    relevant = [
        MemorySlot(
            slot_id="SLOT-{:02d}".format(index),
            effective_weight=10.0 - index,
        )
        for index in range(7)
    ]
    irrelevant = [
        MemorySlot(
            slot_id="SLOT-{:02d}".format(20 + index),
            effective_weight=100.0 + index,
            relevant=False,
        )
        for index in range(5)
    ]
    narrow = select_slots(relevant + irrelevant)
    checks.append(("no_budget_padding", len(narrow.slot_ids) == 7))
    checks.append(
        (
            "irrelevant_never_substituted",
            set(narrow.slot_ids).isdisjoint(slot.slot_id for slot in irrelevant),
        )
    )

    def _unreadable_payload() -> object:
        raise RuntimeError("slot payload unavailable")

    mixed = [
        MemorySlot("SLOT-00", 5.0, True, lambda: {"body": "payload-00"}),
        MemorySlot("SLOT-01", 4.0, True, _unreadable_payload),
        MemorySlot("SLOT-02", 3.0, True, lambda: {"body": "payload-02"}),
    ]
    partial = select_slots(mixed)
    checks.append(
        (
            "ranking_survives_load_failure",
            partial.slot_ids == ("SLOT-00", "SLOT-01", "SLOT-02"),
        )
    )
    checks.append(("failed_slot_id_recorded", partial.failed_slot_ids == ("SLOT-01",)))
    checks.append(
        (
            "healthy_contents_preserved",
            partial.contents[0] == {"body": "payload-00"}
            and partial.contents[1] is None
            and partial.contents[2] == {"body": "payload-02"},
        )
    )
    checks.append(
        (
            "failure_retrieval_deterministic",
            partial == select_slots(list(reversed(mixed))),
        )
    )

    malformed = select_slots(
        [
            MemorySlot("SLOT-00", float("nan")),
            MemorySlot("SLOT-01", None),  # type: ignore[arg-type]
            MemorySlot("SLOT-02", 1.0),
        ]
    )
    checks.append(
        (
            "non_finite_weight_fallback",
            malformed.slot_ids == ("SLOT-00", "SLOT-01", "SLOT-02")
            and malformed.effective_weights == (0.0, 0.0, 1.0),
        )
    )
    checks.append(("zero_budget_is_empty", len(select_slots(forty, budget=0)) == 0))

    failures = [name for name, passed in checks if not passed]
    for name, passed in checks:
        print("{:<34} {}".format(name, "PASS" if passed else "FAIL"))
    if failures:
        print("SELF-CHECK FAILED: {}".format(", ".join(failures)))
        return 1
    print("SELF-CHECK PASSED ({} checks)".format(len(checks)))
    return 0


if __name__ == "__main__":
    raise SystemExit(_run_self_check())
