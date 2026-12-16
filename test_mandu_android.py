"""Test the document import, article linking and backup path in an isolated Android app."""
from pathlib import Path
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
manifest.write_text(manifest.read_text()
    .replace('package="studio.leaf.reader"', 'package="studio.leaf.reader.manduqa"')
    .replace('android:name=".Main"', 'android:name="studio.leaf.reader.Main"')
    .replace('<application ', '<application android:debuggable="true" '))
shutil.copyfile("tests/ManduDeviceTest.fixture", dest / "ManduDeviceTest.java")
main = dest / "Main.java"
main.write_text(main.read_text().replace("home();autoBackup();", "home();ManduDeviceTest.run(this);", 1))
subprocess.run(["bash", "build.sh", "qa"], cwd=dest, check=True)
