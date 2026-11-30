"""Deterministic K=16 weighted slot selection for the Memorilla memory context.

Purpose
-------
A single prompt may carry at most ``K_BUDGET`` (16) memory slots. Candidate
slots expose an ``effective_weight`` (T3 > T2 > T1). This module owns the one
selection rule used to fill that budget, so the most valuable knowledge is
chosen every time and the outcome is reproducible.

Selection contract
------------------
1. Candidates are ranked by ``effective_weight`` descending.
2. Ties are broken by ``slot_id`` ascending (byte-wise on the UTF-8 encoding),
   which is deterministic for identical memory state and query.
3. At most ``k`` slots are returned; when fewer candidates exist, fewer slots
   are returned. Irrelevant slots are never substituted to pad the budget.
4. A slot whose content fails to load does not abort the retrieval: the other
   selected slots are still returned and the failed slot id is recorded.
5. The selector is pure: no randomness, no clock, no I/O beyond the
   caller-supplied content loaders.

Epistemic status (BARCAN-TAG-04)
--------------------------------
Ordering guarantees above: VERIFIED by the self-check at the bottom of this
module. Behaviour for NaN/infinite or unparsable weights: ASSUMED-unsafe, so
such candidates are excluded and reported in ``skipped_slot_ids`` instead of
being silently coerced.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation
from typing import Callable, Dict, Iterable, List, Mapping, Optional, Tuple

LOGGER = logging.getLogger(__name__)

K_BUDGET: int = 16
"""Hard cap on the number of memory slots injected into one context window."""


class SlotLoadError(RuntimeError):
    """Raised by a slot loader when the stored content cannot be materialised."""


@dataclass(frozen=True)
class MemorySlot:
    """One retrievable unit of memory knowledge."""

    slot_id: str
    effective_weight: float
    loader: Optional[Callable[[], str]] = None


@dataclass(frozen=True)
class RetrievalSelection:
    """Immutable result of one retrieval pass."""

    slot_ids: Tuple[str, ...] = ()
    contents: Mapping[str, str] = field(default_factory=dict)
    failed_slot_ids: Tuple[str, ...] = ()
    skipped_slot_ids: Tuple[str, ...] = ()

    @property
    def size(self) -> int:
        return len(self.slot_ids)

    def has(self, slot_id: str) -> bool:
        return slot_id in self.slot_ids


def _to_decimal(weight: object) -> Decimal:
    """Convert a weight to an exact Decimal, rejecting booleans."""
    if isinstance(weight, bool):
        raise TypeError("boolean weight is not a valid effective_weight")
    if isinstance(weight, Decimal):
        return weight
    return Decimal(str(weight))


def _rank_candidates(
    candidates: Iterable[MemorySlot],
) -> Tuple[List[Tuple[Decimal, MemorySlot]], Tuple[str, ...]]:
    """Rank candidates by (-weight, slot_id) and drop unusable entries."""
    ranked: List[Tuple[Decimal, MemorySlot]] = []
    skipped: List[str] = []
    for slot in candidates:
        slot_id = getattr(slot, "slot_id", None)
        if not isinstance(slot_id, str) or not slot_id.strip():
            raise ValueError("memory slot requires a non-empty string slot_id")
        try:
            weight = _to_decimal(slot.effective_weight)
        except (InvalidOperation, TypeError, ValueError):
            LOGGER.warning("memory slot excluded, unparsable weight: id=%s", slot_id)
            skipped.append(slot_id)
            continue
        if not weight.is_finite():
            LOGGER.warning("memory slot excluded, non-finite weight: id=%s", slot_id)
            skipped.append(slot_id)
            continue
        ranked.append((weight, slot))

    ranked.sort(key=lambda item: (-item[0], item[1].slot_id.encode("utf-8")))

    ordered: List[Tuple[Decimal, MemorySlot]] = []
    seen = set()
    for weight, slot in ranked:
        if slot.slot_id in seen:
            LOGGER.warning("duplicate memory slot id collapsed: id=%s", slot.slot_id)
            continue
        seen.add(slot.slot_id)
        ordered.append((weight, slot))
    return ordered, tuple(skipped)


def _hydrate(
    selected: List[Tuple[Decimal, MemorySlot]],
) -> Tuple[Dict[str, str], Tuple[str, ...]]:
    """Load content for selected slots, isolating per-slot failures."""
    contents: Dict[str, str] = {}
    failed: List[str] = []
    for _, slot in selected:
        loader = slot.loader
        if loader is None:
            continue
        try:
            text = loader()
        except Exception as exc:  # contained on purpose: one bad slot must not abort the pass
            LOGGER.warning(
                "memory slot content unavailable: id=%s error=%s",
                slot.slot_id,
                type(exc).__name__,
            )
            failed.append(slot.slot_id)
            continue
        if text is None:
            LOGGER.warning("memory slot content unavailable: id=%s error=empty", slot.slot_id)
            failed.append(slot.slot_id)
            continue
        contents[slot.slot_id] = text if isinstance(text, str) else str(text)
    return contents, tuple(failed)


def select_context_slots(
    candidates: Iterable[MemorySlot],
    k: int = K_BUDGET,
    hydrate: bool = True,
) -> RetrievalSelection:
    """Select at most ``k`` candidates by weight and load their content."""
    if isinstance(k, bool) or not isinstance(k, int):
        raise TypeError("k must be an int, got %s" % type(k).__name__)
    if k < 0:
        raise ValueError("k must be >= 0")

    ranked, skipped = _rank_candidates(candidates)
    selected = ranked[: min(k, len(ranked))]
    slot_ids = tuple(slot.slot_id for _, slot in selected)

    contents: Dict[str, str] = {}
    failed: Tuple[str, ...] = ()
    if hydrate:
        contents, failed = _hydrate(selected)

    return RetrievalSelection(
        slot_ids=slot_ids,
        contents=contents,
        failed_slot_ids=failed,
        skipped_slot_ids=skipped,
    )


class InternalModel:
    """Owns candidate memory slots and serves deterministic K=16 retrievals.

    ``query`` is accepted for traceability only; ranking is driven purely by
    ``effective_weight`` because candidates arrive already relevance-filtered
    by the caller. An empty result set is a valid, documented fallback: the
    context is emitted without memory rather than padded with irrelevant slots.
    """

    def __init__(
        self,
        slots: Iterable[MemorySlot] = (),
        k: int = K_BUDGET,
        hydration_enabled: bool = True,
    ) -> None:
        self._slots: Tuple[MemorySlot, ...] = tuple(slots)
        self._k = k
        self._hydration_enabled = hydration_enabled

    @property
    def k(self) -> int:
        return self._k

    @property
    def slots(self) -> Tuple[MemorySlot, ...]:
        return self._slots

    def register(self, slot: MemorySlot) -> None:
        self._slots = self._slots + (slot,)

    def retrieve(
        self,
        query: str = "",
        k: Optional[int] = None,
        slots: Optional[Iterable[MemorySlot]] = None,
    ) -> RetrievalSelection:
        budget = self._k if k is None else k
        pool = self._slots if slots is None else tuple(slots)
        selection = select_context_slots(pool, k=budget, hydrate=self._hydration_enabled)
        LOGGER.debug(
            "memory retrieval query=%r budget=%d selected=%d failed=%d",
            query,
            budget,
            selection.size,
            len(selection.failed_slot_ids),
        )
        return selection

    def render_context(self, selection: RetrievalSelection) -> str:
        """Render selected content in selection order (stable across runs)."""
        blocks = []
        for slot_id in selection.slot_ids:
            text = selection.contents.get(slot_id)
            if text is None:
                continue
            blocks.append("[%s]\n%s" % (slot_id, text))
        return "\n\n".join(blocks)


def _self_check() -> int:
    """Deterministic smoke verification, runnable without pytest."""
    many = [MemorySlot("SLOT-%02d" % i, float((i * 7) % 11)) for i in range(40)]
    forward = select_context_slots(many)
    backward = select_context_slots(list(reversed(many)))
    assert forward.size == K_BUDGET, forward.size
    assert forward.slot_ids == backward.slot_ids, "selection must not depend on input order"
    weights = {slot.slot_id: slot.effective_weight for slot in many}
    assert all(
        weights[a] >= weights[b] for a, b in zip(forward.slot_ids, forward.slot_ids[1:])
    ), "selection must be effective_weight descending"

    few = [MemorySlot("SLOT-%02d" % i, 1.0 + i) for i in range(7)]
    assert select_context_slots(few).size == 7, "no padding with irrelevant slots"

    def _boom() -> str:
        raise SlotLoadError("unreadable")

    healthy = [
        MemorySlot("SLOT-%02d" % i, 5.0 - i, lambda i=i: "content-%d" % i)
        for i in range(20)
    ]
    healthy[0] = MemorySlot(healthy[0].slot_id, healthy[0].effective_weight, _boom)
    selection = select_context_slots(healthy)
    assert selection.failed_slot_ids == (healthy[0].slot_id,), selection.failed_slot_ids
    assert selection.size == K_BUDGET, selection.size
    assert len(selection.contents) == K_BUDGET - 1, len(selection.contents)

    print("InternalModel self-check OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(_self_check())
