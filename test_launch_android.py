"""Build disposable QA application for 0.11.5 startup scope and incremental Zhihu queue.

On a fresh emulator, install qa-launch/Leaf.apk. For phase in 0..4, force-stop
studio.leaf.reader.launchqa, start studio.leaf.reader.Main with ACTION_MAIN
and --ei phase <n>, and wait for LeafLaunchTest: PASS phase=<n>.
Never use the user's installed application or a production signing key.
"""
from pathlib import Path
import shutil
import subprocess

dest = Path("qa-launch")
dest.mkdir(exist_ok=True)
for src in [*Path(".").glob("*.java"), Path("build.sh"), Path("res"), Path("assets"), Path("AndroidManifest.xml")]:
    if src.is_dir():
        shutil.copytree(src, dest / src.name, dirs_exist_ok=True)
    else:
        shutil.copy2(src, dest / src.name)
manifest = dest / "AndroidManifest.xml"
manifest.write_text(manifest.read_text().replace('package="studio.leaf.reader"', 'package="studio.leaf.reader.launchqa"')
    .replace('android:name=".Main"', 'android:name="studio.leaf.reader.Main"')
    .replace('android:label="拾页"', 'android:label="拾页启动及导入测试"'))
shutil.copy2("tests/LaunchDeviceTest.fixture", dest / "LaunchDeviceTest.java")
main = dest / "Main.java"
source = main.read_text()
assert source.count("home();autoBackup();") >= 1, "missing Activity setup"
main.write_text(source.replace("home();autoBackup();", "home();autoBackup();LaunchDeviceTest.run(this);", 1))
subprocess.run(["bash", "build.sh", "qa"], cwd=dest, check=True)
