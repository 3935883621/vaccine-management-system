"""Verify anonymous pulls and amd64/arm64 manifests without any registry login."""
import json
from pathlib import Path
import re
import urllib.error
import urllib.parse
import urllib.request


def main():
    compose = (Path(__file__).resolve().parents[1] / "compose.yaml").read_text(encoding="utf-8")
    images = re.findall(r"image: \$\{(?:BACKEND|FRONTEND)_IMAGE:-([^}]+)\}", compose)
    assert len(images) == 2
    reports = []
    for image in images:
        host, tagged = image.split("/", 1)
        repository, tag = tagged.rsplit(":", 1)
        assert host == "ghcr.io"
        query = urllib.parse.urlencode({"service": host, "scope": f"repository:{repository}:pull"})
        try:
            with urllib.request.urlopen(f"https://{host}/token?{query}", timeout=30) as response:
                token = json.load(response)["token"]
            request = urllib.request.Request(f"https://{host}/v2/{repository}/manifests/{tag}", headers={"Authorization": "Bearer " + token, "Accept": "application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.list.v2+json"})
            with urllib.request.urlopen(request, timeout=30) as response:
                manifest = json.load(response)
                digest = response.headers.get("Docker-Content-Digest")
        except urllib.error.HTTPError as error:
            raise RuntimeError(f"Anonymous image access failed for {image}: HTTP {error.code}. Set the two GHCR packages to Public and rerun verification.") from None
        architectures = {m.get("platform", {}).get("architecture") for m in manifest.get("manifests", [])}
        assert {"amd64", "arm64"}.issubset(architectures), image
        reports.append({"image": image, "anonymous_pull": True, "architectures": ["amd64", "arm64"], "digest": digest})
    print(json.dumps({"result": "PASS", "images": reports}))


if __name__ == "__main__":
    main()
