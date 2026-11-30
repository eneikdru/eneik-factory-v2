"""Registry shape tests: ENT-001..ENT-086 across SLOT-00..SLOT-12."""

from __future__ import annotations

import unittest

from tools.leakguard.registry import ENTITY_COUNT, SLOT_COUNT, AnonymisationRegistry


class RegistryShapeTests(unittest.TestCase):
    def test_constants_match_brief(self) -> None:
        self.assertEqual(ENTITY_COUNT, 86)
        self.assertEqual(SLOT_COUNT, 13)

    def test_full_registry_parses_without_malformed(self) -> None:
        pairs = []
        for index in range(1, ENTITY_COUNT + 1):
            entity = f"ENT-{index:03d}"
            slot = f"SLOT-{index % SLOT_COUNT:02d}"
            pairs.append((entity, slot, "0" * 64))
        registry = AnonymisationRegistry.from_pairs(pairs)
        self.assertEqual(registry.malformed, [])
        entities, slots = registry.coverage()
        self.assertEqual(entities, ENTITY_COUNT)
        self.assertEqual(slots, SLOT_COUNT)


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
