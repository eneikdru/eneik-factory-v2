"""Deterministic weighted slot retrieval for the internal model memory budget.

The K=16 memory budget has to be filled with the most valuable knowledge every
time the same memory state and query are presented, so the selection path is a
pure function:

* candidates are ranked by descending ``effective_weight`` (quantised to nine
decimal places so binary floating point noise cannot reorder them);
* ties are broken by ascending ``slot_id``, which is a total order and makes
the result independent of input order and of hash seeding;
* only relevant slots (finite weight strictly above ``RELEVANCE_FLOOR``) may
fill the budget - an irrelevant slot is never substituted for a missing one;
* a slot whose content fails to load is dropped and its id is recorded, while
the remaining ranked slots still fill the budget (no silent shrinking).

No randomness, clocks, environment lookups or generated identifiers are used,
so identical memory state and query always produce identical slot sets.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Callable, Iterable, List, Optional, Tuple

K_BUDGET: int = 16
RELEVANCE_FLOOR: float = 0.0
_WEIGHT_PRECISION: int = 9


@dataclass(frozen=True)
class CandidateSlot:
    """A memory slot offered to the retrieval budget."""

    slot_id: str
    effective_weight: float
    content_loader: Optional[Callable[[], str]] = None
    content: Optional[str] = None


@dataclass(frozen=True)
class SelectedSlot:
    """A slot that survived ranking and content loading."""

    slot_id: str
    effective_weight: float
    content: Optional[str]


@dataclass(frozen=True)
class RetrievalOutcome:
    """Result of one retrieval pass, including deterministic diagnostics."""

    selected: Tuple[SelectedSlot, ...]
    failed_slot_ids: Tuple[str, ...]
    excluded_slot_ids: Tuple[str, ...]

    @property
    def slot_ids(self) -> Tuple[str, ...]:
        return tuple(slot.slot_id for slot in self.selected)

    @property
    def count(self) -> int:
        return len(self.selected)

    @property
    def weights(self) -> Tuple[float, ...]:
        return tuple(slot.effective_weight for slot in self.selected)


def _quantize(weight: float) -> float:
    """Collapse binary float noise so equal weights compare as equal."""

    return round(float(weight), _WEIGHT_PRECISION)


def _is_relevant(weight: float) -> bool:
    """A slot is relevant only for a finite, strictly positive weight."""

    return math.isfinite(weight) and weight > RELEVANCE_FLOOR


def _load_content(candidate: CandidateSlot) -> Optional[str]:
    """Materialise slot content, letting any loader error surface to caller."""

    if candidate.content_loader is not None:
        return candidate.content_loader()
    return candidate.content


def select_slots(
    candidates: Iterable[CandidateSlot],
    k: int = K_BUDGET,
) -> RetrievalOutcome:
    """Select at most ``k`` relevant slots in deterministic weight order.

    Ordering: descending quantised ``effective_weight``, then ascending
    ``slot_id``. Slots with non-finite or non-positive weights are excluded and
    reported. Loader failures are reported but never abort the pass; the next
    ranked candidates deterministically fill the freed budget.
    """

    if not isinstance(k, int) or isinstance(k, bool) or k <= 0:
        raise ValueError("k must be a positive integer")

    seen: set = set()
    ranked: List[Tuple[float, CandidateSlot]] = []
    excluded: List[str] = []

    for candidate in candidates:
        if not isinstance(candidate, CandidateSlot):
            raise TypeError("candidates must be CandidateSlot instances")
        slot_id = candidate.slot_id
        if not isinstance(slot_id, str) or not slot_id or slot_id != slot_id.strip():
            raise ValueError("slot_id must be a non-empty identifier without surrounding whitespace")
        if slot_id in seen:
            raise ValueError("duplicate slot_id: " + slot_id)
        seen.add(slot_id)
        try:
            weight = float(candidate.effective_weight)
        except (TypeError, ValueError):
            raise ValueError("effective_weight must be numeric for slot " + slot_id)
        if not _is_relevant(weight):
            excluded.append(slot_id)
            continue
        ranked.append((_quantize(weight), candidate))

    ranked.sort(key=lambda item: (-item[0], item[1].slot_id))

    selected: List[SelectedSlot] = []
    failed: List[str] = []
    for weight, candidate in ranked:
        if len(selected) >= k:
            break
        try:
            content = _load_content(candidate)
        except Exception:
            failed.append(candidate.slot_id)
            continue
        selected.append(
            SelectedSlot(
                slot_id=candidate.slot_id,
                effective_weight=weight,
                content=content,
            )
        )

    return RetrievalOutcome(
        selected=tuple(selected),
        failed_slot_ids=tuple(failed),
        excluded_slot_ids=tuple(sorted(excluded)),
    )


def _self_check() -> None:
    """Deterministic smoke check: python3 src/models/ml/InternalModel.py"""

    def _builder() -> str:
        return "slot body"

    def _boom() -> str:
        raise RuntimeError("content unavailable")

    many = [
        CandidateSlot(
            slot_id="SLOT-%03d" % index,
            effective_weight=float(index),
            content_loader=_builder,
        )
        for index in range(1, 41)
    ]
    forward = select_slots(many)
    backward = select_slots(list(reversed(many)))
    if forward.slot_ids != backward.slot_ids:
        raise AssertionError("selection depends on input order")
    if forward.count != K_BUDGET:
        raise AssertionError("budget not filled: %d" % forward.count)
    if forward.slot_ids[0] != "SLOT-040":
        raise AssertionError("highest weight is not first")
    if list(forward.weights) != sorted(forward.weights, reverse=True):
        raise AssertionError("weights are not descending")

    tied = [
        CandidateSlot(slot_id="SLOT-002", effective_weight=3.5, content_loader=_builder),
        CandidateSlot(slot_id="SLOT-001", effective_weight=3.5, content_loader=_builder),
    ]
    if select_slots(tied).slot_ids != ("SLOT-001", "SLOT-002"):
        raise AssertionError("tie-break is not deterministic by slot id")

    sparse = [
        CandidateSlot(slot_id="SLOT-%03d" % index, effective_weight=2.0, content_loader=_builder)
        for index in range(1, 8)
    ] + [
        CandidateSlot(slot_id="SLOT-%03d" % index, effective_weight=0.0, content_loader=_builder)
        for index in range(8, 13)
    ]
    sparse_outcome = select_slots(sparse)
    if sparse_outcome.count != 7:
        raise AssertionError("irrelevant slots were substituted: %d" % sparse_outcome.count)
    if len(sparse_outcome.excluded_slot_ids) != 5:
        raise AssertionError("excluded slots were not recorded")

    broken = [
        CandidateSlot(slot_id="SLOT-001", effective_weight=9.0, content_loader=_boom),
        CandidateSlot(slot_id="SLOT-002", effective_weight=8.0, content_loader=_builder),
        CandidateSlot(slot_id="SLOT-003", effective_weight=7.0, content_loader=_builder),
    ]
    broken_outcome = select_slots(broken)
    if broken_outcome.failed_slot_ids != ("SLOT-001",):
        raise AssertionError("failed slot id was not recorded")
    if broken_outcome.slot_ids != ("SLOT-002", "SLOT-003"):
        raise AssertionError("healthy slots were dropped alongside the failed one")

    print("self-check OK: budget=%d, %d slots verified" % (K_BUDGET, forward.count))


if __name__ == "__main__":
    _self_check()
