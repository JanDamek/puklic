#!/bin/sh
# prepare-cds-cache.sh <app-dir> <cache-root> <build-id>
#
# Copies the AppImage payload to <cache-root>/<build-id> and dumps the AppCDS archive there (PUKLIC-148), then
# marks the copy ready for AppRun. One preparer at a time (mkdir lock; a lock older than 10 minutes is stale),
# older builds in the cache are removed, a failed attempt leaves nothing behind.
set -u
SOURCE="${1}"
CACHE_ROOT="${2}"
BUILD_ID="${3}"
TARGET="${CACHE_ROOT}/${BUILD_ID}"
LOCK="${TARGET}.lock"
STALE_LOCK_MINUTES=10

mkdir -p "${CACHE_ROOT}" || exit 0
find "${LOCK}" -maxdepth 0 -mmin "+${STALE_LOCK_MINUTES}" -exec rmdir {} + 2>/dev/null
mkdir "${LOCK}" 2>/dev/null || exit 0
trap 'rmdir "${LOCK}"' EXIT

find "${CACHE_ROOT}" -mindepth 1 -maxdepth 1 ! -name "${BUILD_ID}*" -exec rm -rf {} +
rm -rf "${TARGET}"
cp -a "${SOURCE}/." "${TARGET}/" || { rm -rf "${TARGET}"; exit 0; }

APP_LIB="${TARGET}/lib/app"
JAVA_TOOL_OPTIONS="-Xshare:dump -XX:SharedClassListFile=${APP_LIB}/puklic.classlist -XX:SharedArchiveFile=${APP_LIB}/puklic.jsa" \
    "${TARGET}/bin/Puklic" >/dev/null 2>&1

if [ -f "${APP_LIB}/puklic.jsa" ]; then
    touch "${TARGET}/.cache-ready"
else
    rm -rf "${TARGET}"
fi
