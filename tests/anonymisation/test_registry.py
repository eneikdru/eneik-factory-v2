"""Unit tests for the deterministic entity/slot registry."""

import unittest

from anonymisation.registry import (
    ENTITY_COUNT,
    SLOT_COUNT,
    RegistryError,
    build_registry,
    entity_code,
    registry_by_code,
    slot_code,
)


class RegistryTest(unittest.TestCase):
    def test_entity_codes_cover_full_range(self):
        records = build_registry()
        self.assertEqual(len(records), ENTITY_COUNT)
        self.assertEqual(records[0].code, "ENT-001")
        self.assertEqual(records[-1].code, "ENT-086")

    def test_slot_codes_cover_full_range(self):
        self.assertEqual(slot_code(0), "SLOT-00")
        self.assertEqual(slot_code(SLOT_COUNT - 1), "SLOT-12")

    def test_entity_code_rejects_out_of_range(self):
        with self.assertRaises(RegistryError):
            entity_code(0)
        with self.assertRaises(RegistryError):
            entity_code(ENTITY_COUNT + 1)

    def test_slot_code_rejects_out_of_range(self):
        with self.assertRaises(RegistryError):
            slot_code(-1)
        with self.assertRaises(RegistryError):
            slot_code(SLOT_COUNT)

    def test_tier_weights_are_ordered(self):
        records = registry_by_code(build_registry())
        t3 = records["ENT-001"]
        t2 = records["ENT-021"]
        t1 = records["ENT-051"]
        self.assertEqual(t3.tier, "T3")
        self.assertEqual(t2.tier, "T2")
        self.assertEqual(t1.tier, "T1")
        self.assertGreater(t3.base_weight, t2.base_weight)
        self.assertGreater(t2.base_weight, t1.base_weight)
        self.assertLessEqual(t1.weight_ceiling, 1.5)

    def test_registry_is_deterministic(self):
        self.assertEqual(build_registry(), build_registry())


if __name__ == "__main__":
    unittest.main()
