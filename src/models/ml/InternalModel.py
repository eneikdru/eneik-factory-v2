"""K=16 weighted memory retrieval selection for the internal model boundary.

The internal model answers exactly one question for the memory layer: given a
pool of candidate memory slots, which at most ``K_BUDGET`` of them are worth
spending the context window on?

Selection rules (deterministic; no randomness, no wall clock, no generated ids):

1. A slot is eligible only if it is relevant for the current query.
2. Eligible slots are deduplicated by ``slot_id``; when the same id appears
   twice, the occurrence with the higher ``effective_weight`` wins (the first
   occurrence wins an exact tie).
3. Eligible slots are ordered by ``effective_weight`` descending.
4. Slots carrying an identical weight are ordered by ``slot_id`` ascending
   (plain string comparison). This tie-break never depends on input order,
   hash order or dict insertion order.
5. At most ``K_BUDGET`` (16) slots are returned. If fewer slots are eligible,
   fewer are returned; irrelevant slots are never substituted to pad the
   budget.
6. A slot whose content fails to materialise is not returned. Its id is
   recorded in ``RetrievalSelection.failed_slot_ids`` and every other slot is
   returned unchanged.

Epistemic status of the guarantees: VERIFIED for rules 1-5 (pure functions of
caller-supplied inputs). ASSUMED for the meaning of any individual payload -
the model orders and returns slots, it never inspects their semantics, and it
makes no claim about slots that fell outside the budget.
"""

from __future__ import annotations

from dataclasses import dataclass
from decimal import Decimal, InvalidOperation
from typing import Callable, Iterable, List, Optional, Protocol, Tuple

K_BUDGET: int = 16
DEFAULT_K: int = K_BUDGET

__all__ = [
    "K_BUDGET",
    "DEFAULT_K",
    "InternalModel",
    "RankedCandidate",
    "RetrievalCandidate",
    "RetrievalSelection",
    "RetrievedSlot",
    "SlotLoadFailure",
    "coerce_weight",
    "ranking_key",
]


class ContentLoader(Protocol):
    """Callable that materialises a slot payload, or raises on failure."""

    def __call__(self) -> object:
        """Return the slot content."""


def coerce_weight(value: object) -> Decimal:
    """Normalise ``value`` to a finite :class:`Decimal` weight.

    ``Decimal(str(value))`` is used deliberately: going through the decimal
    string representation avoids binary float surprises (for example two
    weights that compare equal as floats but differ after arithmetic) while
    still accepting plain ``int``/``float`` input from callers.
    """

    if isinstance(value, bool):
        raise TypeError("effective_weight must be numeric, not bool")
    if isinstance(value, Decimal):
        weight = value
    else:
        try:
            weight = Decimal(str(value))
        except (InvalidOperation, TypeError, ValueError) as exc:
            raise TypeError(
                f"effective_weight must be numeric, got {value!r}"
            ) from exc
    if not weight.is_finite():
        raise ValueError(f"effective_weight must be finite, got {value!r}")
    return weight


def ranking_key(slot_id: str, weight: Decimal) -> Tuple[Decimal, str]:
    """Return the sort key: weight descending, then slot id ascending."""

    return (-weight, str(slot_id))


@dataclass(frozen=True)
class RetrievalCandidate:
    """One memory slot offered to the retrieval budget.

    Either ``payload`` (already loaded content) or ``loader`` (a callable that
    materialises the content on demand) may be supplied. Supplying a loader is
    how a slot can fail individually without poisoning the whole selection.
    """

    slot_id: str
    effective_weight: object
    loader: Optional[ContentLoader] = None
    payload: object = None

    def materialise(self) -> object:
        """Return this slot's content, invoking the loader when present."""

        if self.loader is None:
            return self.payload
        return self.loader()


@dataclass(frozen=True)
class RankedCandidate:
    """A candidate together with its normalised weight and rank position."""

    slot_id: str
    effective_weight: Decimal
    candidate: RetrievalCandidate


@dataclass(frozen=True)
class RetrievedSlot:
    """A slot that survived ranking, budgeting and content materialisation."""

    slot_id: str
    effective_weight: Decimal
    content: object


@dataclass(frozen=True)
class SlotLoadFailure:
    """A slot that ranked into the budget window but failed to load."""

    slot_id: str
    error_type: str
    message: str


@dataclass(frozen=True)
class RetrievalSelection:
    """Outcome of one retrieval run.

    ``slots`` is ordered strongest first; ``failures`` preserves the same
    ranking order so the recorded ids are reproducible run to run.
    """

    slots: Tuple[RetrievedSlot, ...]
    failures: Tuple[SlotLoadFailure, ...]
    ranked_total: int
    requested_k: int

    @property
    def slot_ids(self) -> Tuple[str, ...]:
        """Ordered ids of the returned slots."""

        return tuple(slot.slot_id for slot in self.slots)

    @property
    def failed_slot_ids(self) -> Tuple[str, ...]:
        """Ordered ids of slots that ranked in but failed to load."""

        return tuple(failure.slot_id for failure in self.failures)

    @property
    def is_empty(self) -> bool:
        """True when no slot content was returned."""

        return not self.slots

    def __len__(self) -> int:
        return len(self.slots)


class InternalModel:
    """Weighted memory retrieval with a hard K=16 context budget."""

    def __init__(
        self,
        k: int = K_BUDGET,
        relevance: Optional[Callable[[RetrievalCandidate], bool]] = None,
        backfill_failures: bool = False,
    ) -> None:
        if isinstance(k, bool) or not isinstance(k, int):
            raise TypeError("k must be an int")
        if k < 1:
            raise ValueError("k must be at least 1")
        self._k = k
        self._relevance = relevance
        self._backfill_failures = bool(backfill_failures)

    @property
    def k(self) -> int:
        """The maximum number of slots returned by one retrieval run."""

        return self._k

    @property
    def backfill_failures(self) -> bool:
        """Whether lower-ranked slots may fill a slot lost to a load failure.

        Default is ``False``: the budget decision is made once, on rank, and a
        failing slot simply reduces the returned count. This keeps the
        returned set a pure function of the ranking, which is the strictest
        reading of reproducible retrieval.
        """

        return self._backfill_failures

    def _eligible(self, candidate: RetrievalCandidate) -> bool:
        if self._relevance is None:
            return True
        return bool(self._relevance(candidate))

    def rank(
        self, candidates: Optional[Iterable[RetrievalCandidate]] = None
    ) -> List[RankedCandidate]:
        """Return all eligible candidates in retrieval order (unbudgeted)."""

        best: dict = {}
        if candidates is not None:
            for candidate in candidates:
                slot_id = str(candidate.slot_id)
                if not self._eligible(candidate):
                    continue
                weight = coerce_weight(candidate.effective_weight)
                current = best.get(slot_id)
                if current is None or weight > current[0]:
                    best[slot_id] = (weight, candidate)

        ordered = sorted(
            best.items(), key=lambda item: ranking_key(item[0], item[1][0])
        )
        return [
            RankedCandidate(
                slot_id=slot_id, effective_weight=entry[0], candidate=entry[1]
            )
            for slot_id, entry in ordered
        ]

    def select(
        self, candidates: Optional[Iterable[RetrievalCandidate]] = None
    ) -> RetrievalSelection:
        """Rank candidates, apply the K budget and materialise slot content."""

        ranked = self.rank(candidates)
        window = ranked if self._backfill_failures else ranked[: self._k]

        selected: List[RetrievedSlot] = []
        failures: List[SlotLoadFailure] = []

        for entry in window:
            if len(selected) >= self._k:
                break
            try:
                content = entry.candidate.materialise()
            except Exception as exc:  # noqa: BLE001 - a bad slot is data, not control flow
                failures.append(
                    SlotLoadFailure(
                        slot_id=entry.slot_id,
                        error_type=type(exc).__name__,
                        message=str(exc),
                    )
                )
                continue
            selected.append(
                RetrievedSlot(
                    slot_id=entry.slot_id,
                    effective_weight=entry.effective_weight,
                    content=content,
                )
            )

        return RetrievalSelection(
            slots=tuple(selected),
            failures=tuple(failures),
            ranked_total=len(ranked),
            requested_k=self._k,
        )

    def select_slot_ids(
        self, candidates: Optional[Iterable[RetrievalCandidate]] = None
    ) -> Tuple[str, ...]:
        """Convenience wrapper returning only the ordered slot ids."""

        return self.select(candidates).slot_ids

    def __repr__(self) -> str:
        return (
            f"InternalModel(k={self._k}, "
            f"backfill_failures={self._backfill_failures})"
        )
