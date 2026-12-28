"""Read this repository's own release assets, including while the repository is private."""
import json
import os
import re
from urllib.parse import unquote
from urllib.request import Request, urlopen


def authorised(url, token, accept):
    request = Request(url, headers={"Accept": accept})
    # Asset downloads redirect to storage that rejects, and must never receive, the GitHub token.
    request.add_unredirected_header("Authorization", "Bearer " + token)
    return request


def asset_request(url):
    """Browser download URLs return 404 for private repositories, even with a token.

    Resolve this repository's assets through the API instead. Any other URL is returned
    unchanged, so the token is only ever sent for the repository it belongs to.
    """
    token = os.environ.get("GH_TOKEN")
    repository = os.environ.get("GITHUB_REPOSITORY")
    match = re.fullmatch(r"https://github\.com/([^/]+/[^/]+)/releases/download/([^/]+)/([^/]+)", url)
    if not token or not repository or not match or match[1].lower() != repository.lower():
        return url
    release = f"https://api.github.com/repos/{repository}/releases/tags/{match[2]}"
    with urlopen(authorised(release, token, "application/vnd.github+json"), timeout=30) as response:
        assets = json.load(response)["assets"]
    found = [asset for asset in assets if asset["name"] == unquote(match[3])]
    if len(found) != 1:
        raise ValueError(f"Release asset is missing: {url}")
    return authorised(f"https://api.github.com/repos/{repository}/releases/assets/{found[0]['id']}",
                      token, "application/octet-stream")
