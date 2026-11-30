"""Memorilla K-slot weighted retrieval for internal model context assembly.

Ranks candidate memory slots by ``effective_weight`` (descending) and fills a
fixed budget of ``K_BUDGET`` (16) slots.  The ranking is a total order and is
deterministic: ties on weight are broken by ``slot_id`` ascending and, as the
last discriminator, by the candidate's declaration ordinal, so an identical
memory state always yields an identical slot set and tie order.

Deterministic fallback behaviour
--------------------------------
* Weights are compared at ``WEIGHT_PRECISION`` decimal places, so values that
differ only by floating point noise are treated as an exact tie and resolved
by ``slot_id`` instead of by binary representation.
* The budget is never padded.  If fewer than ``budget`` candidates are relevant
(``relevant`` false or ``effective_weight <= 0``) only the relevant ones are
returned; no irrelevant slot is substituted into the window.
* A slot whose content fails to load keeps the rank it earned, is reported in
``failed_slot_ids``, contributes no content, and never aborts retrieval for the
remaining slots.  No lower ranked slot is promoted into its position.

Verification: ``python src/models/ml/InternalModel.py`` (exit code 0 = pass).
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, Iterable, Mapping, Optional, Tuple

K_BUDGET = 16
WEIGHT_PRECISION = 9


@dataclass(frozen=True)
class MemorySlot:
    """One candidate memory slot offered to the retrieval budget."""

    slot_id: str
    effective_weight: float
    content: Optional[str] = None
    loader: Optional[Callable[[], str]] = None
    relevant: bool = True


@dataclass(frozen=True)
class RetrievalSelection:
    """Ordered result of one retrieval pass."""

    slot_ids: Tuple[str, ...]
    contents: Mapping[str, str]
    failed_slot_ids: Tuple[str, ...] = ()
    ranked_slot_ids: Tuple[str, ...] = ()

    @property
    def filled(self) -> int:
        """Number of slots that entered the budget."""
        return len(self.slot_ids)


class InternalModel:
    """Deterministic weighted top-K selector for the memory window."""

    def __init__(self, budget: int = K_BUDGET) -> None:
        if budget <= 0:
            raise ValueError("budget must be a positive integer")
        self._budget = int(budget)

    @property
    def budget(self) -> int:
        return self._budget

    @staticmethod
    def _rank_key(slot: MemorySlot, ordinal: int) -> Tuple[float, str, int]:
        weight = round(float(slot.effective_weight), WEIGHT_PRECISION)
        return (-weight, slot.slot_id, ordinal)

    def rank(self, candidates: Iterable[MemorySlot]) -> Tuple[MemorySlot, ...]:
        """Return every relevant candidate in deterministic rank order."""
        ordered = []
        for ordinal, slot in enumerate(candidates):
            if not slot.relevant:
                continue
            if round(float(slot.effective_weight), WEIGHT_PRECISION) <= 0.0:
                continue
            ordered.append((self._rank_key(slot, ordinal), slot))
        ordered.sort(key=lambda item: item[0])
        return tuple(slot for _, slot in ordered)

    @staticmethod
    def _load(slot: MemorySlot) -> Optional[str]:
        """Load slot content; return ``None`` when the slot cannot be served."""
        if slot.loader is not None:
            try:
                text = slot.loader()
            except Exception:  # a broken slot must not break retrieval
                return None
            if isinstance(text, str) and text.strip():
                return text
            return None
        if isinstance(slot.content, str) and slot.content.strip():
            return slot.content
        return None

    def select(
        self,
        candidates: Iterable[MemorySlot],
        query: Optional[str] = None,
    ) -> RetrievalSelection:
        """Fill the budget with the highest ranked relevant slots.

        ``query`` is accepted for call-site symmetry with the rest of the
        retrieval pipeline; relevance is decided by the caller and encoded in
        ``MemorySlot.relevant`` / ``effective_weight``, so the ranking itself
        depends on memory state only and stays reproducible.
        """
        del query  # relevance is pre-computed by the caller
        ranked = self.rank(candidates)
        chosen = ranked[: self._budget]
        contents = {}
        failed = []
        for slot in chosen:
            text = self._load(slot)
            if text is None:
                failed.append(slot.slot_id)
            else:
                contents[slot.slot_id] = text
        return RetrievalSelection(
            slot_ids=tuple(slot.slot_id for slot in chosen),
            contents=contents,
            failed_slot_ids=tuple(failed),
            ranked_slot_ids=tuple(slot.slot_id for slot in ranked),
        )

    @staticmethod
    def build_context(selection: RetrievalSelection, separator: str = "\n\n") -> str:
        """Join the loaded slot contents in rank order."""
        parts = [
            selection.contents[slot_id]
            for slot_id in selection.slot_ids
            if slot_id in selection.contents
        ]
        return separator.join(parts)


def _self_check() -> int:
    """Exercise the acceptance criteria without any external test harness."""
    # AC1 + AC2: 40 distinct weights -> exactly 16, descending, reproducible.
    slots = [
        MemorySlot(slot_id="ENT-%03d" % index, effective_weight=float(index))
        for index in range(1, 41)
    ]
    forward = InternalModel().select(slots)
    backward = InternalModel().select(list(reversed(slots)))
    assert forward.filled == K_BUDGET, forward.slot_ids
    assert forward.slot_ids == backward.slot_ids, (forward.slot_ids, backward.slot_ids)
    assert forward.slot_ids[0] == "ENT-040", forward.slot_ids[0]
    weights = {slot.slot_id: slot.effective_weight for slot in slots}
    for higher, lower in zip(forward.slot_ids, forward.slot_ids[1:]):
        assert weights[higher] >= weights[lower], (higher, lower)

    # AC2: equal weights resolve by slot_id, independent of input order.
    tied = [MemorySlot("SLOT-%02d" % index, 2.5) for index in range(20)]
    tied_forward = InternalModel().select(tied).slot_ids
    tied_backward = InternalModel().select(list(reversed(tied))).slot_ids
    assert tied_forward == tied_backward, (tied_forward, tied_backward)
    assert tied_forward == tuple(sorted(tied_forward)), tied_forward

    # AC3: only 7 relevant slots -> 7 returned, nothing substituted.
    sparse = [MemorySlot("ENT-%03d" % index, 3.0) for index in range(1, 8)]
    sparse += [MemorySlot("ENT-%03d" % index, 0.0) for index in range(50, 60)]
    sparse += [MemorySlot("ENT-%03d" % index, 4.0, relevant=False) for index in range(80, 85)]
    sparse_selection = InternalModel().select(sparse)
    assert sparse_selection.filled == 7, sparse_selection.slot_ids
    assert all(slot_id < "ENT-008" for slot_id in sparse_selection.slot_ids)

    # AC4: one unloadable slot does not suppress the others.
    def _broken() -> str:
        raise RuntimeError("slot storage unavailable")

    mixed = [
        MemorySlot("ENT-001", 5.0, loader=_broken),
        MemorySlot("ENT-002", 4.0, content="grounded memory"),
        MemorySlot("ENT-003", 3.0, content=""),
    ]
    mixed_selection = InternalModel().select(mixed)
    assert mixed_selection.slot_ids == ("ENT-001", "ENT-002", "ENT-003"), mixed_selection.slot_ids
    assert mixed_selection.failed_slot_ids == ("ENT-001", "ENT-003"), mixed_selection.failed_slot_ids
    assert mixed_selection.contents == {"ENT-002": "grounded memory"}, mixed_selection.contents
    assert InternalModel.build_context(mixed_selection) == "grounded memory"

    print(
        "internal_model self-check: PASS (budget=%d, selected=%d, failed=%d)"
        % (K_BUDGET, forward.filled, len(mixed_selection.failed_slot_ids))
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(_self_check())
