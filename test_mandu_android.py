"""Test the document import, article linking and backup path in an isolated Android app.

Set BASH when Git Bash is not the first "bash" on PATH. Push tests/ManduDevice.fixture.md and .expected.json
into the app's files folder as fixture.md and expected.json, then launch the app and read the ManduDevice log.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess

dest = Path("qa-mandu")
dest.mkdir(exist_ok=True)
for source in [*Path(".").glob("*.java"), Path("AndroidManifest.xml"), Path("build.sh"), Path("assets"), Path("res")]:
    if source.is_dir():
        shutil.copytree(source, dest / source.name, dirs_exist_ok=True)
    else:
        shutil.copy2(source, dest / source.name)
manifest = dest / "AndroidManifest.xml"
manifest.write_text(manifest.read_text(encoding="utf-8")
    .replace('package="studio.leaf.reader"', 'package="studio.leaf.reader.manduqa"')
    .replace('android:name=".Main"', 'android:name="studio.leaf.reader.Main"')
    .replace('<application ', '<application android:debuggable="true" '), encoding="utf-8", newline="\n")
shutil.copyfile("tests/ManduDeviceTest.fixture", dest / "ManduDeviceTest.java")
main = dest / "Main.java"
main.write_text(main.read_text(encoding="utf-8").replace("home();autoBackup();", "home();ManduDeviceTest.run(this);", 1), encoding="utf-8", newline="\n")
env = dict(os.environ)
if re.match(r"^[A-Za-z]:", env.get("ANDROID_HOME", "")):
    # Git Bash splits PATH at the colon of a drive letter.
    env["ANDROID_HOME"] = "/" + env["ANDROID_HOME"][0].lower() + env["ANDROID_HOME"][2:].replace("\\", "/")
subprocess.run([os.environ.get("BASH", "bash"), "build.sh", "qa"], cwd=dest, check=True, env=env)
