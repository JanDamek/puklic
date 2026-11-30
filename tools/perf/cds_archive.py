#!/usr/bin/env python3
"""Builds the application class-data-sharing (AppCDS) class list and archive of a Puklic Linux app image.

Training run: starts the image against the mock Discord server (first frame, session, and the
auto-test that loads channels) and records every loaded class with -XX:DumpLoadedClassList into
<app-dir>/lib/app/puklic.classlist. Unless --class-list-only is given, the static archive
<app-dir>/lib/app/puklic.jsa is then dumped with the image's own runtime (-Xshare:dump).

The archive records the absolute class path and the jar timestamps, so it is only valid at the
location where it was dumped: the .deb dumps it in its postinst from the shipped class list, the
perf harness dumps it in place. See docs/06_ops/perf-baseline.md (PUKLIC-145).

Usage: cds_archive.py --app-dir <.../app/Puklic> [--class-list-only]
Needs a display (DISPLAY, or eval tools/perf/setup-xvfb.sh) and python3 for the mock server.
"""
import argparse
import os
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import measure

CLASS_LIST_NAME = "puklic.classlist"
ARCHIVE_NAME = "puklic.jsa"
DUMP_TIMEOUT_S = 300


def record_class_list(app_dir, class_list):
    args = argparse.Namespace(app_dir=app_dir, jvm_flags=f"-XX:DumpLoadedClassList={class_list}", gif_every=0,
                              idle_seconds=0, settle_seconds=2)
    workdir = Path(tempfile.mkdtemp(prefix="puklic-cds-"))
    measure.AppRun(args, "active", workdir).run()


def dump_archive(app_dir, class_list, archive):
    options = f"-Xshare:dump -XX:SharedClassListFile={class_list} -XX:SharedArchiveFile={archive}"
    subprocess.run([str(Path(app_dir, "bin/Puklic"))], env=dict(os.environ, JAVA_TOOL_OPTIONS=options),
                   check=True, timeout=DUMP_TIMEOUT_S)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--app-dir", required=True, type=lambda p: str(Path(p).resolve()))
    parser.add_argument("--class-list-only", action="store_true")
    args = parser.parse_args()
    lib_app = Path(args.app_dir, "lib/app")
    (lib_app / ARCHIVE_NAME).unlink(missing_ok=True)
    class_list = lib_app / CLASS_LIST_NAME
    record_class_list(args.app_dir, class_list)
    print(f"AppCDS class list: {class_list} ({sum(1 for _ in class_list.open())} classes)")
    if args.class_list_only:
        return
    dump_archive(args.app_dir, class_list, lib_app / ARCHIVE_NAME)
    print(f"AppCDS archive: {lib_app / ARCHIVE_NAME} ({(lib_app / ARCHIVE_NAME).stat().st_size / 1048576:.1f} MB)")


if __name__ == "__main__":
    main()
