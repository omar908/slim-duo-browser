"""Check aapt output agrees with the source version before publishing."""
import re
import sys
from pathlib import Path
from release_metadata import version


def verify(badging, name, code):
    match = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.M)
    if not match or match.groups() != ("com.squirrelly.slimbrowser", str(code), name):
        raise ValueError("Built APK package/version does not match release configuration")


if __name__ == "__main__":
    verify(Path(sys.argv[1]).read_text(), *version(Path("version.properties")))
