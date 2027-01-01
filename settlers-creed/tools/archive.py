"""Pack the staged files and independently read the archive against BUILD.json."""
import hashlib
import json
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


def pack(folder, archive, manifest):
    with manifest.open(encoding="utf-8") as stream:
        files = {entry["path"]: entry for entry in json.load(stream)["files"]}
    with ZipFile(archive, "w") as zipped:
        for name in files:
            info = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            zipped.writestr(info, (folder / name).read_bytes(), compress_type=ZIP_DEFLATED)
    with ZipFile(archive) as zipped:
        if zipped.namelist() != list(files) or "index.html" not in zipped.namelist():
            raise ValueError("ZIP entries differ from the validated folder")
        for item in zipped.infolist():
            with zipped.open(item) as member:
                digest = hashlib.sha256()
                for block in iter(lambda: member.read(1 << 20), b""):
                    digest.update(block)
            if item.file_size != files[item.filename]["bytes"] or digest.hexdigest() != files[item.filename]["sha256"]:
                raise ValueError("ZIP checksum or size mismatch: " + item.filename)


if __name__ == "__main__":
    pack(*(Path(arg) for arg in sys.argv[1:]))
