import unittest

from fdroid_metadata import ABIS, CERT, metadata


class MetadataTest(unittest.TestCase):
    def test_draft_is_explicit_and_never_uses_head(self):
        text = metadata("0.7.0", 70000, None, "1.27.5", "v0.0.0-123-123abc", "28.2.13676358")
        self.assertIn("DRAFT ONLY", text)
        self.assertEqual(4, text.count("commit: RELEASE_COMMIT_REQUIRED"))
        self.assertIn("AllowedAPKSigningKeys: " + CERT, text)

    def test_one_split_per_offset(self):
        data = metadata("0.7.0", 70000, "a" * 40, "1.27.5", "v0.0.0-123-123abc", "28.2.13676358")
        for index, abi in enumerate(ABIS, 1):
            self.assertIn(f"versionCode: {70000 + index}\n", data)
            self.assertIn(f"app-{abi}-release-unsigned.apk", data)
            self.assertIn(f"BirdSocks-v%v-{abi}-release.apk", data)
            self.assertIn(f"TS_ABIS={abi} bash build.sh", data)
        self.assertIn("CurrentVersionCode: 70004", data)
        self.assertNotIn("RELEASE_COMMIT_REQUIRED", data)
        self.assertNotIn("universal", data)

    def test_no_beta_or_short_hash(self):
        for version, commit in (("0.7.0-beta", "a" * 40), ("0.7.0", "abcdef")):
            with self.assertRaises(ValueError):
                metadata(version, 70000, commit, "1.27.5", "v0.0.0", "28.2.13676358")
