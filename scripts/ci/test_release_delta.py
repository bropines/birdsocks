import unittest

from release_delta import dependencies, previous


class ReleaseDeltaTest(unittest.TestCase):
    def test_selects_earlier_stable_release_numerically(self):
        releases = [
            {"tag_name": tag, "prerelease": tag == "v0.12.0", "draft": tag == "v0.11.0"}
            for tag in ("v0.9.0", "v0.12.0", "v0.11.0", "v0.10.0", "v0.13.0",
                        "v0.13.0-rc1", "v1.0.0", "nightly")
        ]
        self.assertEqual(previous(releases, "v0.13.0")["tag_name"], "v0.10.0")
        self.assertIsNone(previous(releases, "v0.9.0"))

    def test_nested_android_components_and_go_versions(self):
        manifest = {"sections": [
            {"id": "android", "components": [
                {"name": "AndroidX", "version": "", "includes": ["activity 1.8.2"]}]},
            {"id": "go", "components": [
                {"name": "example.org/my-module", "version": "v1.0.2", "includes": []}]},
        ]}
        self.assertEqual(dependencies(manifest), {
            "android / AndroidX", "android / AndroidX / activity 1.8.2",
            "go / example.org/my-module v1.0.2",
        })


if __name__ == "__main__":
    unittest.main()
