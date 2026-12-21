"""Build a distinct local Android test app, without any user data or production signing keys."""
from pathlib import Path
import os
import re
import shutil
import subprocess

dest=Path("qa-lan")
dest.mkdir(exist_ok=True)
for src in [*Path(".").glob("*.java"),Path("build.sh"),Path("res"),Path("assets"),Path("AndroidManifest.xml")]:
    if src.is_dir():
        shutil.copytree(src,dest/src.name,dirs_exist_ok=True)
    else:
        shutil.copy2(src,dest/src.name)
manifest=dest/"AndroidManifest.xml"
manifest.write_text(manifest.read_text()
    .replace('package="studio.leaf.reader"','package="studio.leaf.reader.lanqa"')
    .replace('android:name=".Main"','android:name="studio.leaf.reader.Main"')
    .replace('android:label="拾页"','android:label="拾页局域网测试"'))
shutil.copy2("tests/LanDeviceTest.fixture",dest/"LanDeviceTest.java")
main=dest/"Main.java"
main.write_text(main.read_text().replace("home();autoBackup();","home();LanDeviceTest.run(this);",1))
env=dict(os.environ)
if re.match(r"^[A-Za-z]:",env.get("ANDROID_HOME","")):
    env["ANDROID_HOME"]="/"+env["ANDROID_HOME"][0].lower()+env["ANDROID_HOME"][2:].replace("\\","/")
subprocess.run([os.environ.get("BASH","bash"),"build.sh","qa"],cwd=dest,check=True,env=env)
