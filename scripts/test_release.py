import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile
from release_metadata import validate_apk, validate_tag, version
from verify_release_identity import verify


class ReleaseTests(unittest.TestCase):
    def test_apk_identity_must_match_version_and_package(self):
        valid = "package: name='com.squirrelly.slimbrowser' versionCode='2' versionName='0.1.0' platformBuildVersionName='14'"
        verify(valid, "0.1.0", 2)
        for badging in (valid.replace("slimbrowser", "other"), valid.replace("versionCode='2'", "versionCode='1'"), valid.replace("0.1.0", "1.0"), ""):
            with self.assertRaises(ValueError):
                verify(badging, "0.1.0", 2)

    def test_version_and_tag(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "version.properties"
            path.write_text("versionName=0.1.0\nversionCode=2\n")
            self.assertEqual(("0.1.0", 2), version(path))
            validate_tag("v0.1.0", "0.1.0")
            for tag in ("v0.0.1", "0.1.0", "v0.1.0-rc.1", "../main"):
                with self.assertRaises(ValueError):
                    validate_tag(tag, "0.1.0")

    def test_invalid_versions_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "version.properties"
            for name, code in (("1.0", 2), ("00.1.0", 2), ("0.1.0", 0), ("0.1.0", 2100000001)):
                path.write_text(f"versionName={name}\nversionCode={code}\n")
                with self.assertRaises(ValueError):
                    version(path)

    def test_universal_apk_requires_all_native_abis(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "test.apk"
            files = ["AndroidManifest.xml", "classes.dex"] + [
                f"lib/{abi}/libvbrowser_filtering.so"
                for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")]
            with ZipFile(path, "w") as apk:
                for name in files[:-1]:
                    apk.writestr(name, b"fixture")
            with self.assertRaises(ValueError):
                validate_apk(path)
            with ZipFile(path, "a") as apk:
                apk.writestr(files[-1], b"fixture")
            validate_apk(path)


if __name__ == "__main__":
    unittest.main()
