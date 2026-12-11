"""Run with python3 after installing the CLI's Maven dependencies locally."""

import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
import zipfile


def check_libraries(entries, classpath, separator):
    libraries = sorted(name for name in entries if name.startswith("libs/"))
    classpath_entries = classpath.decode().strip().replace("\\\\", "/").replace("\\", "/")
    assert libraries == sorted(classpath_entries.split(separator))
    assert libraries.count("libs/easyCmd.jar") == 1


def check_incremental_packaging(module):
    command = ["mvn", *sys.argv[1:], "package"]
    subprocess.run(command, cwd=module, check=True)

    target = module / "target"
    libraries = target / "dist" / "libs"
    stale_files = [
        libraries / "net.ssehub.easy.net.ssehub.easy.producer.core-OLD.jar",
        libraries / "org.example.removed-dependency-9.0.jar",
        libraries / "obsolete.properties",
    ]
    for path in stale_files:
        path.write_text("stale", encoding="utf-8")

    unrelated = target / "keep.txt"
    unrelated.touch()
    archives = [target / "easy-cmd.zip", target / "easy-cmd.tgz"]
    future = int(time.time()) + 3600
    for path in archives:
        os.utime(path, (future, future))

    subprocess.run(command, cwd=module, check=True)

    assert unrelated.exists()
    assert all(not path.exists() for path in stale_files)
    assert all(path.stat().st_mtime < future for path in archives)
    with zipfile.ZipFile(archives[0]) as archive:
        names = [entry.filename for entry in archive.infolist() if not entry.is_dir()]
        check_libraries(names, archive.read("classpath.win"), ";")
    with tarfile.open(archives[1]) as archive:
        names = [entry.name for entry in archive.getmembers() if entry.isfile()]
        with archive.extractfile("classpath.ux") as classpath:
            check_libraries(names, classpath.read(), ":")


if __name__ == "__main__":
    source = Path(__file__).resolve().parent.parent / "EASyCommandLine"
    with tempfile.TemporaryDirectory() as directory:
        module = Path(directory)
        shutil.copy2(source / "pom.xml", module)
        for folder in ("res", "src"):
            shutil.copytree(source / folder, module / folder)
        check_incremental_packaging(module)
