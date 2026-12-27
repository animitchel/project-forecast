import base64
import json
import unittest
from datetime import datetime, timedelta, timezone
from unittest.mock import patch

import review

NOW = datetime(2026, 12, 12, 12, tzinfo=timezone.utc)
RECIPE = f"FROM postgres:18.7-trixie@{review.INDEX}\nRUN fixture"
BASELINE = review.digest(b"fixture 1 advisory High")


def report(layers):
    config = {"architecture": "amd64", "os": "linux", "rootfs": {"diff_ids": layers},
              "history": [{"created_by": "RUN /bin/sh -c fixture # buildkit"}]}
    raw = json.dumps(config).encode()
    target = {"architecture": "amd64", "os": "linux", "imageID": "sha256:" + review.digest(raw),
              "config": base64.b64encode(raw).decode()}
    return {
        "descriptor": {"version": review.VERSION, "db": {"status": {
            "valid": True, "built": NOW.isoformat()}}},
        "source": {"target": target},
        "distro": {"name": "debian", "version": "13"},
        "matches": [{"artifact": {"name": "fixture", "version": "1"},
                     "vulnerability": {"id": "advisory", "severity": "High",
                                       "fix": {"state": "not-fixed"}}}],
    }


class ReviewTest(unittest.TestCase):
    def setUp(self):
        self.base = report(["base"])
        self.image = report(["base", "patch"])

    def check(self, recipe=RECIPE, now=NOW):
        with patch.dict(review.BASE, amd64=self.base["source"]["target"]["imageID"]):
            review.review(self.base, self.image, "amd64", self.image["source"]["target"]["imageID"],
                          recipe, now, BASELINE)

    def test_valid(self):
        self.check()

    def test_wrong_identity(self):
        self.image["source"]["target"]["imageID"] = "wrong"
        with self.assertRaisesRegex(ValueError, "identity"):
            self.check()

    def test_wrong_platform(self):
        self.image["source"]["target"]["architecture"] = "arm64"
        with self.assertRaisesRegex(ValueError, "platform"):
            self.check()

    def test_wrong_layers(self):
        self.image = report(["other", "patch"])
        with self.assertRaisesRegex(ValueError, "layers"):
            self.check()

    def test_recipe(self):
        with self.assertRaisesRegex(ValueError, "history"):
            self.check(recipe=RECIPE + " changed")

    def test_stale(self):
        with self.assertRaisesRegex(ValueError, "invalid"):
            self.check(now=NOW + timedelta(hours=49))

    def test_different_database(self):
        self.image["descriptor"]["db"]["status"]["built"] = (NOW - timedelta(hours=1)).isoformat()
        with self.assertRaisesRegex(ValueError, "database changed"):
            self.check()

    def test_new_match(self):
        self.image["matches"][0]["vulnerability"]["id"] = "new"
        with self.assertRaisesRegex(ValueError, "introduced"):
            self.check()

    def test_new_fix(self):
        self.image["matches"][0]["vulnerability"]["fix"]["state"] = "fixed"
        with self.assertRaisesRegex(ValueError, "fix reported"):
            self.check()

    def test_fix_version_without_fixed_state(self):
        self.image["matches"][0]["vulnerability"]["fix"]["versions"] = ["2"]
        with self.assertRaisesRegex(ValueError, "fix reported"):
            self.check()

    def test_priority_reduction_requires_review(self):
        self.image["matches"][0]["vulnerability"]["severity"] = "Medium"
        with self.assertRaisesRegex(ValueError, "inventory changed"):
            self.check()

    def test_same_count_priority_drift(self):
        self.image["matches"][0]["vulnerability"]["severity"] = "Critical"
        with self.assertRaisesRegex(ValueError, "inventory changed"):
            self.check()

    def test_empty_scan(self):
        self.image["matches"] = []
        with self.assertRaisesRegex(ValueError, "empty"):
            self.check()
