"""Private release assets and the APKPure fallback must stay exact and fail closed."""
import contextlib
import hashlib
import io
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import apkpure
import github_assets
import source
import upstream

URL = "https://github.com/owner/repo/releases/download/fixtures-v1/waze.apkm"


def varint(value):
    result = b""
    while value > 127:
        result += bytes([value & 127 | 128])
        value >>= 7
    return result + bytes([value])


def field(number, value):
    if isinstance(value, int):
        return varint(number << 3) + varint(value)
    value = value.encode() if isinstance(value, str) else value
    return varint(number << 3 | 2) + varint(len(value)) + value


def card(version, code, sha1, size=10, kind="XAPK", url="https://download.pureapk.com/b/XAPK/x", package="com.waze"):
    asset = field(3, sha1) + field(4, size) + field(8, kind) + field(9, url)
    app = field(4, package) + field(5, str(code)) + field(6, version) + field(24, asset)
    return field(2, field(1, "version_list") + field(3, field(2, app)))


def versions(*cards):
    return field(1, field(7, field(2, field(1, "advert")) + b"".join(cards)))


def xapk(code=1030763, architecture="config.arm64_v8a", package="com.waze", extra=()):
    stream = io.BytesIO()
    splits = [("base", "com.waze.apk"), (architecture, "arch.apk"), *extra]
    with zipfile.ZipFile(stream, "w") as archive:
        for identifier, name in splits:
            archive.writestr(name, b"PK original " + identifier.encode())
        archive.writestr("manifest.json", json.dumps({"package_name": package, "version_code": str(code),
                                                      "split_apks": [{"id": i, "file": n} for i, n in splits]}))
    return stream.getvalue()


class Response:
    def __init__(self, content, status=200):
        self.content, self.status_code, self.headers, self.text = content, status, {}, ""

    def raise_for_status(self):
        if self.status_code >= 400:
            raise upstream.requests.exceptions.HTTPError(f"HTTP Error {self.status_code}", 0, self)

    def iter_content(self, size):
        yield self.content

    def close(self):
        pass


class Session:
    """APKPure double: 32-bit devices are offered only the 32-bit uploads."""
    def __init__(self, arm64, legacy, package=b"", mirror=403):
        self.arm64, self.legacy, self.package, self.mirror, self.calls = arm64, legacy, package, mirror, []

    def get(self, url, headers=None, **_):
        self.calls.append(url)
        if url == apkpure.API:
            return Response(self.legacy if headers["x-abis"] == "armeabi-v7a" else self.arm64)
        if url.startswith("https://download.pureapk.com/"):
            return Response(self.package)
        return Response(b"", self.mirror)


class PrivateAssetTests(unittest.TestCase):
    environment = {"GH_TOKEN": "secret", "GITHUB_REPOSITORY": "Owner/Repo"}

    def test_own_asset_uses_the_api_and_never_forwards_the_token_on_redirect(self):
        listing = io.BytesIO(json.dumps({"assets": [{"name": "other", "id": 1}, {"name": "waze.apkm", "id": 7}]}).encode())
        with patch.dict("os.environ", self.environment), patch.object(github_assets, "urlopen", return_value=listing) as api:
            request = github_assets.asset_request(URL)
        self.assertTrue(api.call_args.args[0].full_url.endswith("/releases/tags/fixtures-v1"))
        self.assertTrue(request.full_url.endswith("/releases/assets/7"))
        self.assertEqual(request.unredirected_hdrs["Authorization"], "Bearer secret")
        self.assertNotIn("Authorization", request.headers)

    def test_token_is_not_used_for_other_repositories_or_hosts(self):
        with patch.dict("os.environ", self.environment), patch.object(github_assets, "urlopen") as api:
            for url in ("https://github.com/other/repo/releases/download/v1/a.jar",
                        "https://example.com/owner/repo/releases/download/v1/a.jar"):
                self.assertEqual(github_assets.asset_request(url), url)
        api.assert_not_called()

    def test_without_credentials_the_public_url_is_unchanged(self):
        with patch.dict("os.environ", {}, clear=True):
            self.assertEqual(github_assets.asset_request(URL), URL)

    def test_missing_asset_is_an_error(self):
        with patch.dict("os.environ", self.environment), \
                patch.object(github_assets, "urlopen", return_value=io.BytesIO(b'{"assets": []}')), \
                self.assertRaisesRegex(ValueError, "missing"):
            github_assets.asset_request(URL)


class ApkPureTests(unittest.TestCase):
    old, new, legacy = "a" * 40, "b" * 40, "c" * 40

    def test_newest_arm64_package_excludes_32_bit_uploads(self):
        thirty_two = card("5.31.0.0", 1030770, self.legacy)
        session = Session(versions(thirty_two, card("5.30.0.0", 1030761, self.old), card("5.30.5.0", 1030763, self.new)),
                          versions(thirty_two))
        latest = apkpure.newest(session)
        self.assertEqual((latest["version"], latest["version_code"], latest["sha1"]), ("5.30.5.0", 1030763, self.new))

    def test_changed_or_foreign_listing_is_rejected(self):
        for data in (b"<html>blocked</html>", b"", versions(), versions(card("5.30.5.0", 1, self.new, package="com.other")),
                     versions(card("latest", 1, self.new)), versions(card("5.30.5.0", 1, "nothash"))):
            with self.subTest(data=data[:20]), self.assertRaises(ValueError):
                apkpure.newest(Session(data, data))

    def fetch(self, package, sha1=None, version="5.30.5.0", url="https://download.pureapk.com/b/XAPK/x"):
        listing = versions(card("5.30.5.0", 1030763, sha1 or hashlib.sha1(package).hexdigest(), len(package), url=url))
        session = Session(listing, versions(card("5.30.5.0", 1030763, self.legacy)), package)
        with tempfile.TemporaryDirectory() as directory:
            destination = Path(directory) / "downloads" / "waze.apkm"
            try:
                apkpure.download(session, version, 1030763, destination)
                with zipfile.ZipFile(destination) as archive:
                    return {name: archive.read(name) for name in archive.namelist()}
            finally:
                left = [p.name for p in destination.parent.glob("*")] if destination.parent.exists() else []
                self.assertIn(left, ([], ["waze.apkm"]))

    def test_splits_are_copied_unmodified_under_apkm_names(self):
        files = self.fetch(xapk(extra=[("config.en", "config.en.apk")]))
        self.assertEqual(files, {"base.apk": b"PK original base", "split_config.arm64_v8a.apk": b"PK original config.arm64_v8a",
                                 "split_config.en.apk": b"PK original config.en"})

    def test_unverified_or_mismatched_packages_are_rejected(self):
        for label, arguments in {"checksum": {"package": xapk(), "sha1": self.new}, "identity": {"package": xapk(code=1)},
                                 "not an ARM64": {"package": xapk(architecture="config.armeabi_v7a")},
                                 "Unexpected APKPure split": {"package": xapk(extra=[("../evil", "e.apk")])},
                                 "does not offer": {"package": xapk(), "version": "5.30.6.0"},
                                 "download host": {"package": xapk(), "url": "https://example.com/x"}}.items():
            with self.subTest(label=label), self.assertRaisesRegex(ValueError, label):
                self.fetch(**arguments)


class FallbackTests(unittest.TestCase):
    def session(self, mirror=403, package=b""):
        entry = card("5.30.5.0", 1030763, hashlib.sha1(package).hexdigest(), len(package))
        return Session(versions(entry), versions(card("5.30.5.0", 1030763, "c" * 40)), package, mirror)

    def test_blocked_apkmirror_falls_back_after_bounded_retries(self):
        session = self.session()
        with patch.object(upstream.time, "sleep"), contextlib.redirect_stdout(io.StringIO()):
            metadata = upstream.discover_latest(session)
        self.assertEqual((metadata["version_code"], metadata["provider"], metadata["extension"]), (1030763, "apkpure", ".apkm"))
        self.assertEqual(session.calls.count(upstream.LISTING), len(upstream.RETRY_DELAYS) + 1)

    def test_unexpected_apkmirror_content_is_not_hidden_by_the_fallback(self):
        session = self.session(mirror=200)
        with self.assertRaisesRegex(ValueError, "listing format changed"):
            upstream.discover_latest(session)
        self.assertNotIn(apkpure.API, session.calls)

    def test_blocked_download_fetches_only_the_checked_version(self):
        package = xapk()
        for version, accepted in (("5.30.5.0", True), ("5.30.4.900", False)):
            metadata = {"version": version, "version_code": 1030763 if accepted else 1030762, "extension": ".apk",
                        "variant_url": upstream.LISTING}
            with self.subTest(version=version), tempfile.TemporaryDirectory() as directory, \
                    patch.object(upstream.time, "sleep"), contextlib.redirect_stdout(io.StringIO()):
                context = contextlib.nullcontext() if accepted else self.assertRaisesRegex(ValueError, "does not offer")
                with context:
                    path = upstream.download_latest(self.session(package=package), metadata, Path(directory) / "waze-5.30.5.0.apk")
                    self.assertEqual((path.name, metadata["extension"]), ("waze-5.30.5.0.apkm", ".apkm"))
                    self.assertTrue(path.is_file())


class OlderSeriesTests(unittest.TestCase):
    def test_source_metadata_of_an_older_patch_series_is_left_alone(self):
        for tag in ("waze-5.29.4.900-1030758-patches-1.20", "waze-5.24.5.0-1030732"):
            with patch.dict("os.environ", GITHUB_REPOSITORY="owner/repo", RELEASE_TAG=tag), \
                    patch.object(source, "api") as api, contextlib.redirect_stdout(io.StringIO()):
                source.main()
            api.assert_not_called()

    def test_current_series_is_still_checked(self):
        with patch.dict("os.environ", GITHUB_REPOSITORY="owner/repo", RELEASE_TAG=f"waze-5.30.5.0-1030763-patches-{source.BUNDLE_SERIES}"), \
                patch.object(source, "api", side_effect=RuntimeError("queried")), self.assertRaisesRegex(RuntimeError, "queried"):
            source.main()


if __name__ == "__main__":
    unittest.main()
