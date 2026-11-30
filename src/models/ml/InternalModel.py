"""Internal memory model: deterministic K-budget slot selection by effective weight.

The retrieval budget (``DEFAULT_BUDGET`` = 16) is filled with the most valuable
slots, ordered by ``effective_weight`` descending. Ties are broken by slot id in
ascending lexicographic order, so the outcome is reproducible across processes,
storage engines and JSON round-trips without relying on insertion order.

Epistemic status of the guarantees in this module:

* VERIFIED - budget filling, descending order, tie order, sparse-input
  passthrough and the failed-slot fallback are executed by ``_self_check``.
* ASSUMED - slots whose weights are equal after quantisation are ordered by
  slot id only; that relative order carries no semantic meaning.

Deterministic fallback: when a slot body cannot be loaded, the slot is dropped
from the result, its id is reported through ``RetrievalResult.failed_slot_ids``
(and an optional callback), and the next ranked candidate takes its place, so a
single broken slot never shrinks the budget below what the candidate list allows.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Callable, Dict, Iterable, List, Optional, Tuple

DEFAULT_BUDGET = 16
TIE_BREAK_SLOT_ID_ASCENDING = "slot_id_ascending"

# Weights are compared through an exact integer key instead of raw float ordering.
# This keeps tie detection and ordering type-safe and stable regardless of how a
# weight was decoded (int, float or numeric string).
_WEIGHT_SCALE = 10 ** 9


def coerce_weight(value: object) -> float:
    """Coerces a decoded weight (int, float or numeric string) to a finite float."""
    if isinstance(value, bool):
        raise ValueError("effective_weight must be numeric, got a boolean")
    if isinstance(value, (int, float)):
        weight = float(value)
    elif isinstance(value, str):
        try:
            weight = float(value.strip())
        except ValueError as error:
            raise ValueError("effective_weight is not numeric: %r" % (value,)) from error
    else:
        raise ValueError("effective_weight must be numeric, got %r" % (type(value).__name__,))
    if not math.isfinite(weight):
        raise ValueError("effective_weight must be finite, got %r" % (weight,))
    return weight


def weight_key(effective_weight: float) -> int:
    """Returns the exact integer sort key for a weight (quantised at 10^-9)."""
    return int(round(coerce_weight(effective_weight) * _WEIGHT_SCALE))


@dataclass(frozen=True)
class SlotCandidate:
    """A rankable slot: its stable id and the effective weight it carries."""

    slot_id: str
    effective_weight: float

    def __post_init__(self) -> None:
        if not isinstance(self.slot_id, str) or not self.slot_id.strip():
            raise ValueError("slot_id must be a non-empty string")
        object.__setattr__(self, "effective_weight", coerce_weight(self.effective_weight))

    @property
    def sort_key(self) -> Tuple[int, str]:
        """Descending weight first, ascending slot id as the deterministic tie-break."""
        return (-weight_key(self.effective_weight), self.slot_id)


@dataclass(frozen=True)
class SelectedSlot:
    """A slot that made it into the budget, with its loaded content."""

    slot_id: str
    effective_weight: float
    content: object

    def as_dict(self) -> Dict[str, object]:
        return {
            "slot_id": self.slot_id,
            "effective_weight": float(self.effective_weight),
            "content": self.content,
        }


@dataclass(frozen=True)
class RetrievalResult:
    """Outcome of one retrieval run."""

    selected: Tuple[SelectedSlot, ...]
    failed_slot_ids: Tuple[str, ...]
    candidate_count: int

    @property
    def selected_slot_ids(self) -> Tuple[str, ...]:
        return tuple(slot.slot_id for slot in self.selected)

    def as_dict(self) -> Dict[str, object]:
        return {
            "selected": [slot.as_dict() for slot in self.selected],
            "failed_slot_ids": list(self.failed_slot_ids),
            "candidate_count": self.candidate_count,
        }


def rank_candidates(candidates: Iterable[SlotCandidate]) -> List[SlotCandidate]:
    """Orders candidates by the effective-weight rule and rejects ambiguous input."""
    ranked = list(candidates)
    seen = set()
    for candidate in ranked:
        if candidate.slot_id in seen:
            raise ValueError("duplicate slot_id in candidate set: %r" % (candidate.slot_id,))
        seen.add(candidate.slot_id)
    ranked.sort(key=lambda candidate: candidate.sort_key)
    return ranked


def select_slots(
    candidates: Iterable[SlotCandidate],
    budget: int = DEFAULT_BUDGET,
    content_loader: Optional[Callable[[str], object]] = None,
    on_failure: Optional[Callable[[str, BaseException], None]] = None,
) -> RetrievalResult:
    """Selects up to ``budget`` slots from ``candidates`` in authoritative order.

    ``content_loader`` is called per slot id. Any exception it raises is treated
    as a load failure for that slot only: the slot id is recorded and the next
    ranked candidate is tried instead, so unrelated slots are never withheld.
    """
    if budget < 0:
        raise ValueError("budget must not be negative, got %r" % (budget,))
    ranked = rank_candidates(candidates)
    selected: List[SelectedSlot] = []
    failed: List[str] = []
    for candidate in ranked:
        if len(selected) >= budget:
            break
        if content_loader is None:
            content: object = None
        else:
            try:
                content = content_loader(candidate.slot_id)
            except Exception as error:  # per-slot isolation is intentional
                failed.append(candidate.slot_id)
                if on_failure is not None:
                    on_failure(candidate.slot_id, error)
                continue
        selected.append(
            SelectedSlot(
                slot_id=candidate.slot_id,
                effective_weight=float(candidate.effective_weight),
                content=content,
            )
        )
    return RetrievalResult(
        selected=tuple(selected),
        failed_slot_ids=tuple(failed),
        candidate_count=len(ranked),
    )


class InternalModel:
    """Owns the retrieval budget and applies it to a candidate set."""

    def __init__(self, budget: int = DEFAULT_BUDGET, tie_break: str = TIE_BREAK_SLOT_ID_ASCENDING) -> None:
        if budget < 0:
            raise ValueError("budget must not be negative, got %r" % (budget,))
        if tie_break != TIE_BREAK_SLOT_ID_ASCENDING:
            raise ValueError("unsupported tie_break: %r" % (tie_break,))
        self._budget = budget
        self._tie_break = tie_break

    @property
    def budget(self) -> int:
        return self._budget

    @property
    def tie_break(self) -> str:
        return self._tie_break

    def retrieve(
        self,
        candidates: Iterable[SlotCandidate],
        content_loader: Optional[Callable[[str], object]] = None,
        on_failure: Optional[Callable[[str, BaseException], None]] = None,
    ) -> RetrievalResult:
        return select_slots(
            candidates,
            budget=self._budget,
            content_loader=content_loader,
            on_failure=on_failure,
        )


def _self_check() -> None:
    """Deterministic executable verification of the retrieval contract."""
    model = InternalModel()
    candidates = [SlotCandidate("SLOT-%02d" % index, index / 2.0) for index in range(40)]

    first = model.retrieve(candidates, content_loader=lambda slot_id: "body:" + slot_id)
    assert len(first.selected) == DEFAULT_BUDGET, "budget not filled from 40 candidates"
    assert first.failed_slot_ids == (), "no slot should fail without a broken loader"
    weights = [slot.effective_weight for slot in first.selected]
    assert weights == sorted(weights, reverse=True), "result is not descending by weight"

    reordered = model.retrieve(list(reversed(candidates)), content_loader=lambda slot_id: "body:" + slot_id)
    assert first.selected_slot_ids == reordered.selected_slot_ids, "selection is not input-order independent"

    tied = [SlotCandidate("SLOT-B", 5.0), SlotCandidate("SLOT-A", 5.0), SlotCandidate("SLOT-C", 5)]
    assert model.retrieve(tied).selected_slot_ids == ("SLOT-A", "SLOT-B", "SLOT-C"), "tie order is not slot-id ascending"

    sparse = model.retrieve(candidates[:7])
    assert len(sparse.selected) == 7, "sparse candidate set was padded or truncated"
    assert sparse.selected_slot_ids == ("SLOT-06", "SLOT-05", "SLOT-04", "SLOT-03", "SLOT-02", "SLOT-01", "SLOT-00")

    def failing_loader(slot_id: str) -> object:
        if slot_id == "SLOT-39":
            raise RuntimeError("unreadable slot body")
        return "body:" + slot_id

    failures: List[Tuple[str, str]] = []
    degraded = model.retrieve(
        candidates,
        content_loader=failing_loader,
        on_failure=lambda slot_id, error: failures.append((slot_id, type(error).__name__)),
    )
    assert degraded.failed_slot_ids == ("SLOT-39",), "failed slot id was not recorded"
    assert failures == [("SLOT-39", "RuntimeError")], "failure callback was not invoked once"
    assert len(degraded.selected) == DEFAULT_BUDGET, "budget was not refilled after a load failure"
    assert "SLOT-39" not in degraded.selected_slot_ids, "failed slot leaked into the result"

    print("InternalModel self-check: VERIFIED (budget=%d, tie_break=%s)" % (model.budget, model.tie_break))


if __name__ == "__main__":
    _self_check()
