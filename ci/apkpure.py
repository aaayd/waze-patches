"""Second source for original Waze packages when APKMirror blocks the CI runner.

APKPure's app API lists every upload with its version code, size and SHA-1. Its XAPK holds
the same Google Play splits under other names, so they are copied unmodified into the
.apkm layout the builder expects. build.py still verifies Waze's certificate on every split.
"""
import hashlib
import json
import re
import zipfile
from urllib.parse import urlparse

API = "https://api.pureapk.com/m/v3/cms/app_version?hl=en-US&package_name=com.waze"
PAGE = "https://apkpure.com/waze-navigation-live-traffic/com.waze"
CLIENT = {"x-cv": "3172501", "x-sv": "34", "x-gp": "1"}


def fields(data):
    """Decode one protobuf message into (field number, value) pairs."""
    result, position = [], 0

    def varint():
        nonlocal position
        value = shift = 0
        while True:
            if position >= len(data) or shift > 63:
                raise ValueError("APKPure version list format changed")
            byte = data[position]
            position += 1
            value |= (byte & 127) << shift
            shift += 7
            if byte < 128:
                return value

    while position < len(data):
        key = varint()
        number, wire = key >> 3, key & 7
        if wire == 0:
            value = varint()
        elif wire in (1, 2, 5):
            size = varint() if wire == 2 else {1: 8, 5: 4}[wire]
            value = data[position:position + size]
            position += size
            if len(value) != size:
                raise ValueError("APKPure version list format changed")
        else:
            raise ValueError("APKPure version list format changed")
        result.append((number, value))
    return result


def children(message, number):
    return [value for key, value in fields(message) if key == number]


def text(message, number):
    values = children(message, number)
    return values[0].decode("utf-8") if values and isinstance(values[0], bytes) else ""


def parse_versions(data):
    versions = []
    for body in children(data, 1):
        for listing in children(body, 7):
            for card in children(listing, 2):
                if text(card, 1) != "version_list":
                    continue
                for item in children(card, 3):
                    for app in children(item, 2):
                        for asset in children(app, 24):
                            entry = {"package": text(app, 4), "version_code": text(app, 5), "version": text(app, 6),
                                     "sha1": text(asset, 3), "size": children(asset, 4)[0], "type": text(asset, 8),
                                     "url": text(asset, 9)}
                            if (entry["package"] != "com.waze" or not entry["version_code"].isdigit()
                                    or not re.fullmatch(r"\d+(\.\d+){3}", entry["version"])
                                    or not re.fullmatch(r"[0-9a-f]{40}", entry["sha1"])):
                                raise ValueError("APKPure version list format changed")
                            entry["version_code"] = int(entry["version_code"])
                            versions.append(entry)
    return versions


def arm64_packages(session):
    """The API does not label architectures: remove whatever a 32-bit-only device is offered."""
    def listing(abi):
        response = session.get(API, headers={**CLIENT, "x-abis": abi}, timeout=60)
        response.raise_for_status()
        versions = parse_versions(response.content)
        if not versions:
            raise ValueError("APKPure returned no Waze versions")
        return versions

    legacy = {entry["sha1"] for entry in listing("armeabi-v7a")}
    return [entry for entry in listing("arm64-v8a") if entry["sha1"] not in legacy and entry["type"] == "XAPK"]


def newest(session):
    packages = arm64_packages(session)
    if not packages:
        raise ValueError("APKPure has no ARM64 Waze package")
    return max(packages, key=lambda entry: entry["version_code"])


def repack(source, destination, version_code):
    """Copy the untouched splits under their .apkm names."""
    with zipfile.ZipFile(source) as archive:
        manifest = json.loads(archive.read("manifest.json"))
        if manifest.get("package_name") != "com.waze" or str(manifest.get("version_code")) != str(version_code):
            raise ValueError("APKPure package identity differs from its listing")
        names = {}
        for split in manifest["split_apks"]:
            if split["id"] == "base":
                name = "base.apk"
            elif re.fullmatch(r"config\.[A-Za-z0-9_]+", split["id"]):
                name = f"split_{split['id']}.apk"
            else:
                raise ValueError(f"Unexpected APKPure split: {split['id']}")
            if name in names:
                raise ValueError(f"Duplicate APKPure split: {split['id']}")
            names[name] = split["file"]
        if not {"base.apk", "split_config.arm64_v8a.apk"} <= names.keys():
            raise ValueError("APKPure package is not an ARM64 split package")
        with zipfile.ZipFile(destination, "w", zipfile.ZIP_DEFLATED) as output:
            for name, original in names.items():
                output.writestr(name, archive.read(original))


def download(session, version, version_code, destination):
    match = next((entry for entry in arm64_packages(session)
                  if (entry["version"], entry["version_code"]) == (version, version_code)), None)
    if match is None:
        raise ValueError(f"APKPure does not offer ARM64 Waze {version} ({version_code})")
    if urlparse(match["url"]).scheme != "https" or urlparse(match["url"]).hostname != "download.pureapk.com":
        raise ValueError("Unexpected APKPure download host")
    destination.parent.mkdir(parents=True, exist_ok=True)
    package = destination.with_suffix(".xapk.partial")
    temporary = destination.with_suffix(".partial")
    digest = hashlib.sha1()
    response = session.get(match["url"], stream=True, timeout=300)
    try:
        response.raise_for_status()
        with package.open("wb") as output:
            for block in response.iter_content(1024 * 1024):
                digest.update(block)
                output.write(block)
        if package.stat().st_size != match["size"] or digest.hexdigest() != match["sha1"]:
            raise ValueError("APKPure download does not match its published checksum")
        repack(package, temporary, version_code)
        temporary.replace(destination)
    finally:
        response.close()
        package.unlink(missing_ok=True)
        temporary.unlink(missing_ok=True)
