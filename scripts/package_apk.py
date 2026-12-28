import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo


def extract_classes(aar, output):
    with ZipFile(aar) as archive:
        output.write_bytes(archive.read("classes.jar"))


def add_member(archive, name, data, method):
    info = ZipInfo(name)
    info.compress_type = method
    if method == ZIP_STORED:
        # ZIP local header plus a valid padding extra field.
        prefix = archive.fp.tell() + 30 + len(name.encode("utf-8"))
        padding = (-prefix) % 4096
        if 0 < padding < 4:
            padding += 4096
        if padding:
            info.extra = b"\x35\xd9" + (padding - 4).to_bytes(2, "little") + b"\x00" * (padding - 4)
    archive.writestr(info, data)


def assemble(resources, dex, xposed, output):
    with ZipFile(resources) as source, ZipFile(output, "w") as target:
        for member in source.infolist():
            method = ZIP_STORED if member.filename == "resources.arsc" else member.compress_type
            add_member(target, member.filename, source.read(member), method)
        for name in ("java_init.list", "module.prop", "scope.list"):
            add_member(target, f"META-INF/xposed/{name}", (xposed / name).read_bytes(), ZIP_DEFLATED)
        dex_files = sorted(dex.glob("classes*.dex"))
        if not dex_files:
            raise ValueError("DEX compilation did not produce an APK payload")
        for path in dex_files:
            add_member(target, path.name, path.read_bytes(), ZIP_DEFLATED)


if __name__ == "__main__":
    command, *paths = sys.argv[1:]
    if command == "extract":
        extract_classes(*map(Path, paths))
    elif command == "assemble":
        assemble(*map(Path, paths))
    else:
        raise ValueError(f"Unknown packaging command: {command}")
