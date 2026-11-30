#!/usr/bin/env python3
"""Falsification suite for the ontology catalogue code validation.

The Java registry service is the production validator; this suite pins the
contract that the committed catalogue must satisfy and that malformed
catalogues are rejected. It is a pure-Python structural check so it can run
without a JVM, and it deliberately feeds malformed catalogues to prove the
validation rules are not vacuous (BARCAN-TAG-06, Popper D008).
"""

from __future__ import annotations

import json
import os
import unittest

_SCRIPTS_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_REPO_ROOT = os.path.dirname(_SCRIPTS_DIR)
_CATALOGUE = os.path.join(_REPO_ROOT, "docs", "factory-2.0", "ONTOLOGY_ENTITIES.json")

VALID_TIERS = {"T1", "T2", "T3"}


def validate_catalogue(payload) -> list:
    """Return a list of validation errors; empty means the catalogue is valid.

    Mirrors the rules the Java registry service enforces: the document must
    expose an ``entities`` list, every entity must carry a non-empty string
    ``code`` and a ``tier`` drawn from the known tier set, and codes must be
    unique.
    """

    errors = []
    if not isinstance(payload, dict):
        return ["catalogue must be a JSON object"]
    entities = payload.get("entities")
    if not isinstance(entities, list):
        return ["catalogue must expose an 'entities' list"]
    if not entities:
        errors.append("catalogue must contain at least one entity")
    seen = set()
    for index, entity in enumerate(entities):
        if not isinstance(entity, dict):
            errors.append("entity %d is not an object" % index)
            continue
        code = entity.get("code")
        if not isinstance(code, str) or not code.strip():
            errors.append("entity %d has no non-empty string code" % index)
        elif code in seen:
            errors.append("duplicate entity code %r" % code)
        else:
            seen.add(code)
        tier = entity.get("tier")
        if tier not in VALID_TIERS:
            errors.append("entity %d has unknown tier %r" % (index, tier))
    return errors


class CommittedCatalogueTest(unittest.TestCase):
    def test_committed_catalogue_is_valid(self):
        with open(_CATALOGUE, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        self.assertEqual(validate_catalogue(payload), [])

    def test_committed_catalogue_has_expected_tier_spread(self):
        with open(_CATALOGUE, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        tiers = {entity["tier"] for entity in payload["entities"]}
        self.assertEqual(tiers, VALID_TIERS)


class MalformedCatalogueFalsificationTest(unittest.TestCase):
    """Each case injects a defect the validator must catch."""

    def test_missing_entities_key_is_rejected(self):
        self.assertTrue(validate_catalogue({}))

    def test_entities_not_a_list_is_rejected(self):
        self.assertTrue(validate_catalogue({"entities": "TASK"}))

    def test_empty_entities_is_rejected(self):
        self.assertTrue(validate_catalogue({"entities": []}))

    def test_blank_code_is_rejected(self):
        payload = {"entities": [{"code": "   ", "tier": "T1"}]}
        self.assertTrue(validate_catalogue(payload))

    def test_unknown_tier_is_rejected(self):
        payload = {"entities": [{"code": "TASK", "tier": "T9"}]}
        self.assertTrue(validate_catalogue(payload))

    def test_duplicate_code_is_rejected(self):
        payload = {
            "entities": [
                {"code": "TASK", "tier": "T3"},
                {"code": "TASK", "tier": "T1"},
            ]
        }
        self.assertTrue(validate_catalogue(payload))

    def test_non_object_entity_is_rejected(self):
        self.assertTrue(validate_catalogue({"entities": ["TASK"]}))


if __name__ == "__main__":
    unittest.main()
