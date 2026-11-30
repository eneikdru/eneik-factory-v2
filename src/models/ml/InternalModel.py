'''Deterministic K=16 weighted retrieval selection for the internal memory model.

This module owns exactly one job: given the slot state of the internal memory
(Memorilla-style budget K=16) plus a query, return the most valuable slots in
descending effective_weight order with a deterministic tie-break, so the budget
is filled with the highest-value knowledge on every single run.

Model card (epistemic status of every claim below, BARCAN-TAG-04 discipline):

* VERIFIED - ordering by descending effective_weight with ascending slot_id as
  the tie-break, the hard K=16 cap, partial fills when fewer than K slots are
  relevant (no irrelevant substitution), and per-slot content-load failure
  isolation are exercised by the executable self-check in this file.
* INFERRED - the same rule extrapolates to candidate sets larger than the ones
  exercised locally, because the ordering key is a total order over the pair
  (effective_weight, slot_id) and slot ids are unique by validation.
* ASSUMED - behaviour on out-of-distribution input (NaN or infinite weights,
  duplicated or empty slot ids) is never ranked: such input is rejected with
  SlotSelectionError before any ranking happens, so no quality claim is made
  for it. OOD behaviour is therefore not VERIFIED by construction.

Determinism contract: no random source, no wall-clock read, no generated
identifier. Identical slot state plus identical query yields an identical
RetrievalResult: same slot ids, same order, same failed ids.

Deterministic fallback: a slot whose content cannot be loaded stays in the
selection (it earned its place by weight) with content=None and its slot id
recorded in failed_slot_ids; the remaining slots are always returned.
'''

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Any, Callable, Optional, Sequence, Tuple

DEFAULT_K = 16
'''Hard retrieval budget shared by every caller of this module.'''

RelevancePredicate = Callable[['MemorySlot', Any], bool]


class SlotSelectionError(ValueError):
    '''Raised when slot state cannot be ranked deterministically.'''


@dataclass(frozen=True)
class MemorySlot:
    '''One candidate memory slot as seen by the retrieval model.'''

    slot_id: str
    effective_weight: float
    relevant: bool = True
    content: Optional[str] = None
    loader: Optional[Callable[[], str]] = None

    def load_content(self) -> str:
        '''Return slot content, delegating to the loader when one is set.'''
        if self.loader is not None:
            return self.loader()
        if self.content is None:
            raise LookupError('slot %s has neither content nor loader' % self.slot_id)
        return self.content


@dataclass(frozen=True)
class SelectedSlot:
    '''A slot that earned a place inside the K budget.'''

    slot_id: str
    effective_weight: float
    content: Optional[str]
    content_loaded: bool


@dataclass(frozen=True)
class RetrievalResult:
    '''Deterministic outcome of one retrieval run.'''

    selected: Tuple[SelectedSlot, ...]
    failed_slot_ids: Tuple[str, ...]
    candidate_count: int
    relevant_count: int

    @property
    def slot_ids(self) -> Tuple[str, ...]:
        return tuple(slot.slot_id for slot in self.selected)

    @property
    def effective_weights(self) -> Tuple[float, ...]:
        return tuple(slot.effective_weight for slot in self.selected)

    def __len__(self) -> int:
        return len(self.selected)


def _validate(slots: Sequence[MemorySlot]) -> None:
    '''Fail fast on state that cannot be ordered reproducibly.'''
    seen = set()
    for slot in slots:
        slot_id = slot.slot_id
        if not isinstance(slot_id, str) or not slot_id.strip():
            raise SlotSelectionError('slot_id must be a non-empty string')
        if slot_id in seen:
            raise SlotSelectionError('duplicate slot_id: %s' % slot_id)
        seen.add(slot_id)
        weight = float(slot.effective_weight)
        if math.isnan(weight) or math.isinf(weight):
            raise SlotSelectionError('non-finite effective_weight for slot %s' % slot_id)


def _order_key(slot: MemorySlot) -> Tuple[float, str]:
    '''Total order: descending effective_weight, ascending slot_id tie-break.'''
    return (-float(slot.effective_weight), slot.slot_id)


def _default_relevance(slot: MemorySlot, _query: Any) -> bool:
    return bool(slot.relevant)


def select_top_k(
    slots: Sequence[MemorySlot],
    *,
    k: int = DEFAULT_K,
    query: Any = None,
    relevance: Optional[RelevancePredicate] = None,
) -> RetrievalResult:
    '''Select at most k relevant slots in descending effective_weight order.

    The query never influences the ordering; it is passed only to the relevance
    predicate, so identical state plus identical query is fully reproducible.
    '''
    if isinstance(k, bool) or not isinstance(k, int) or k < 0:
        raise SlotSelectionError('k must be a non-negative integer')

    candidates = list(slots)
    _validate(candidates)

    predicate: RelevancePredicate = relevance if relevance is not None else _default_relevance
    relevant = [slot for slot in candidates if predicate(slot, query)]
    ordered = sorted(relevant, key=_order_key)

    selected = []
    failed = []
    for slot in ordered[:k]:
        try:
            content = slot.load_content()
        except Exception:  # noqa: BLE001 - failure isolation is the contract
            failed.append(slot.slot_id)
            content = None
        selected.append(
            SelectedSlot(
                slot_id=slot.slot_id,
                effective_weight=float(slot.effective_weight),
                content=content,
                content_loaded=content is not None,
            )
        )

    return RetrievalResult(
        selected=tuple(selected),
        failed_slot_ids=tuple(failed),
        candidate_count=len(candidates),
        relevant_count=len(relevant),
    )


def select_top_k_ids(
    slots: Sequence[MemorySlot],
    *,
    k: int = DEFAULT_K,
    query: Any = None,
    relevance: Optional[RelevancePredicate] = None,
) -> Tuple[str, ...]:
    '''Convenience wrapper returning only the ordered slot identifiers.'''
    return select_top_k(slots, k=k, query=query, relevance=relevance).slot_ids


def _self_check() -> None:
    '''Executable acceptance check. Deterministic, no external fixtures.'''
    wide = [MemorySlot(slot_id='SLOT-%02d' % i, effective_weight=float(i)) for i in range(40)]
    filled = select_top_k(wide)
    assert len(filled) == 16, 'K budget must cap the selection at 16'
    weights = filled.effective_weights
    assert list(weights) == sorted(weights, reverse=True), 'weights must descend'
    assert filled.slot_ids[0] == 'SLOT-39', 'highest weight must lead'

    tied = [MemorySlot(slot_id='SLOT-%02d' % i, effective_weight=1.0) for i in range(20)]
    first = select_top_k(tied)
    second = select_top_k(tied)
    assert first.slot_ids == second.slot_ids, 'repeat runs must be identical'
    assert first.slot_ids == tuple(sorted(slot.slot_id for slot in tied)[:16]), 'tie-break by slot_id'

    sparse = [
        MemorySlot(slot_id='SLOT-%02d' % i, effective_weight=float(i), relevant=i < 7)
        for i in range(40)
    ]
    partial = select_top_k(sparse)
    assert partial.slot_ids == tuple('SLOT-%02d' % i for i in range(6, -1, -1)), 'no irrelevant substitution'
    assert partial.relevant_count == 7, 'only relevant slots are counted'

    def unavailable() -> str:
        raise IOError('content unavailable')

    fragile = [MemorySlot(slot_id='SLOT-%02d' % i, effective_weight=float(i)) for i in range(20)]
    fragile.append(MemorySlot(slot_id='SLOT-BAD', effective_weight=5.0, loader=unavailable))
    resilient = select_top_k(fragile)
    assert resilient.failed_slot_ids == ('SLOT-BAD',), 'failed slot id must be recorded'
    assert len(resilient) == 16, 'other slots must still be returned'
    assert 'SLOT-BAD' in resilient.slot_ids, 'slot keeps its earned position'

    print('SELF-CHECK OK', resilient.slot_ids, resilient.failed_slot_ids)


if __name__ == '__main__':
    _self_check()
