"""Deterministic K=16 weighted memory retrieval selection.

Selection policy
----------------
1. Candidates flagged ``relevant=False`` are dropped before ranking; they are
   never used to pad the budget ("no substitution" rule).
2. Remaining candidates are ranked by descending ``effective_weight`` and, on
   exact weight ties, by ascending ``slot_id``. Because ``slot_id`` is unique
   the ranking is a total order, so the same memory state always yields the
   same ordered result. Duplicate ``slot_id`` values collapse to the first
   entry of the ranked order.
3. The first ``budget`` (default ``CONTEXT_BUDGET == 16``) ranked candidates are
   returned, in ranked order.
4. Content is materialised only for selected candidates. If a slot's content
   cannot be loaded, that slot is dropped and its ``slot_id`` is recorded in
   ``SelectionResult.failed_slot_ids``; the other selected slots are returned
   unchanged and are not backfilled from lower-ranked candidates.

Deterministic fallback
----------------------
* Fewer relevant candidates than the budget -> every relevant candidate is
  returned (7 relevant slots produce 7 slots, never an irrelevant substitute).
* No relevant candidates -> an empty ``SelectionResult`` with empty
  ``failed_slot_ids`` and ``candidate_count == 0``.

No randomness, no clocks, no ambient state: identical inputs always produce an
identical result.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, Iterable, List, Optional, Tuple

CONTEXT_BUDGET = 16


class SlotContentError(RuntimeError):
    """Raised when a candidate slot's content cannot be materialised."""


def _order_key(slot: "MemorySlot") -> Tuple[float, str]:
    """Total order: descending weight, then ascending slot id."""
    return (-float(slot.effective_weight), slot.slot_id)


@dataclass(frozen=True)
class MemorySlot:
    """A single memory slot candidate for context assembly."""

    slot_id: str
    effective_weight: float
    content: Optional[str] = None
    loader: Optional[Callable[[], str]] = None
    relevant: bool = True

    def __post_init__(self) -> None:
        if not isinstance(self.slot_id, str) or not self.slot_id:
            raise ValueError("slot_id must be a non-empty string")
        weight = float(self.effective_weight)
        if weight < 0:
            raise ValueError(
                "slot {0}: effective_weight must be >= 0".format(self.slot_id)
            )
        object.__setattr__(self, "effective_weight", weight)

    def load_content(self) -> str:
        """Return the slot content or raise ``SlotContentError``."""
        if self.content is not None:
            return self.content
        if self.loader is None:
            raise SlotContentError(
                "slot {0}: no content source".format(self.slot_id)
            )
        value = self.loader()
        if not isinstance(value, str):
            raise SlotContentError(
                "slot {0}: loader returned {1}".format(
                    self.slot_id, type(value).__name__
                )
            )
        return value


@dataclass(frozen=True)
class SelectionResult:
    """Outcome of one retrieval pass."""

    slots: Tuple[MemorySlot, ...]
    failed_slot_ids: Tuple[str, ...]
    candidate_count: int
    budget: int

    @property
    def slot_ids(self) -> Tuple[str, ...]:
        return tuple(slot.slot_id for slot in self.slots)

    @property
    def is_empty(self) -> bool:
        return not self.slots


class InternalModel:
    """Weighted, deterministic K-slot context selector."""

    def __init__(self, budget: int = CONTEXT_BUDGET) -> None:
        budget = int(budget)
        if budget <= 0:
            raise ValueError("budget must be a positive integer")
        self._budget = budget

    @property
    def budget(self) -> int:
        return self._budget

    def rank(self, candidates: Iterable[MemorySlot]) -> Tuple[MemorySlot, ...]:
        """Relevant, de-duplicated candidates in deterministic rank order."""
        ranked = sorted(
            (candidate for candidate in candidates if candidate.relevant),
            key=_order_key,
        )
        seen = set()
        unique: List[MemorySlot] = []
        for slot in ranked:
            if slot.slot_id in seen:
                continue
            seen.add(slot.slot_id)
            unique.append(slot)
        return tuple(unique)

    def select(
        self,
        candidates: Iterable[MemorySlot],
        budget: Optional[int] = None,
    ) -> SelectionResult:
        """Return at most ``budget`` slots, ranked, with load failures reported."""
        limit = self._budget if budget is None else int(budget)
        if limit <= 0:
            raise ValueError("budget must be a positive integer")
        ranked = self.rank(candidates)
        selected: List[MemorySlot] = []
        failed: List[str] = []
        for slot in ranked[:limit]:
            try:
                slot.load_content()
            except Exception:  # a broken slot never hides the healthy ones
                failed.append(slot.slot_id)
                continue
            selected.append(slot)
        return SelectionResult(
            slots=tuple(selected),
            failed_slot_ids=tuple(failed),
            candidate_count=len(ranked),
            budget=limit,
        )


def _slot(
    slot_id: str,
    weight: float,
    relevant: bool = True,
    fail: bool = False,
) -> MemorySlot:
    if fail:

        def _boom() -> str:
            raise SlotContentError("cannot load {0}".format(slot_id))

        return MemorySlot(slot_id, weight, loader=_boom, relevant=relevant)
    return MemorySlot(slot_id, weight, content="body:{0}".format(slot_id), relevant=relevant)


def _self_check() -> None:
    model = InternalModel()
    assert model.budget == CONTEXT_BUDGET

    candidates = [_slot("SLOT-{0:02d}".format(i), 1.0 + i * 0.1) for i in range(40)]
    first = model.select(candidates)
    assert len(first.slots) == 16, len(first.slots)
    weights = [slot.effective_weight for slot in first.slots]
    assert weights == sorted(weights, reverse=True), weights
    assert first.slot_ids == (
        "SLOT-39", "SLOT-38", "SLOT-37", "SLOT-36", "SLOT-35", "SLOT-34",
        "SLOT-33", "SLOT-32", "SLOT-31", "SLOT-30", "SLOT-29", "SLOT-28",
        "SLOT-27", "SLOT-26", "SLOT-25", "SLOT-24",
    ), first.slot_ids
    assert first.failed_slot_ids == ()
    assert first.candidate_count == 40

    second = model.select(candidates)
    assert second.slot_ids == first.slot_ids
    assert second.failed_slot_ids == first.failed_slot_ids

    tied = [_slot("SLOT-B", 2.0), _slot("SLOT-A", 2.0), _slot("SLOT-C", 2.0)]
    assert model.select(tied).slot_ids == ("SLOT-A", "SLOT-B", "SLOT-C")

    sparse = [_slot("REL-{0}".format(i), 3.0 - i * 0.01) for i in range(7)]
    sparse += [_slot("IRR-{0}".format(i), 9.0, relevant=False) for i in range(20)]
    sparse_result = model.select(sparse)
    assert len(sparse_result.slots) == 7, len(sparse_result.slots)
    assert all(slot.slot_id.startswith("REL-") for slot in sparse_result.slots)
    assert sparse_result.candidate_count == 7

    broken = [
        _slot("SLOT-OK1", 5.0),
        _slot("SLOT-BAD", 4.0, fail=True),
        _slot("SLOT-OK2", 3.0),
    ]
    broken_result = model.select(broken)
    assert broken_result.slot_ids == ("SLOT-OK1", "SLOT-OK2"), broken_result.slot_ids
    assert broken_result.failed_slot_ids == ("SLOT-BAD",), broken_result.failed_slot_ids

    assert model.select([]).is_empty


if __name__ == "__main__":
    _self_check()
    print(
        "InternalModel self-check OK: budget={0}, policy=effective_weight_desc+slot_id_asc".format(
            CONTEXT_BUDGET
        )
    )
