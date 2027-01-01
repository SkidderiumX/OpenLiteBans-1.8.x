#!/usr/bin/env python3
"""Verifies the runtime library pins in src/main/resources/config.yml.

The plugin downloads its JDBC driver, the GeoIP stack and SnakeYAML at first start and loads several
of them as code, so the SHA-256 pinned in the configuration is the only thing standing between a
tampered mirror and code execution on the server. This script downloads every pinned artifact from
the URL the plugin itself would use and checks it:

  * the SHA-256 matches the pinned value (a mismatch fails the build),
  * the artifact still exists (a 404 fails the build),
  * every class in the jar is Java 8 bytecode (class file major version <= 52), because the plugin
    runs on Java 8 servers even though it is built with JDK 17.

Entries without a pinned checksum are reported as warnings: the plugin supports them, but the shipped
configuration should never contain one.
"""

import hashlib
import io
import re
import sys
import urllib.error
import urllib.request
import zipfile

CONFIG_PATH = "src/main/resources/config.yml"
JAR_URL = re.compile(r"(https://\S+?\.jar)")
PIN = re.compile(r"^[0-9a-fA-F]{64}$")
JAVA_8 = 52


def read_entries(path):
    """Yields (url, version, checksum) for every pinned jar in the configuration file."""
    entries = []
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            stripped = line.strip()
            if not stripped.startswith("- "):
                continue
            value = stripped[2:].strip().strip("'\"")
            match = JAR_URL.search(value)
            if not match:
                continue
            url = match.group(1)
            tokens = [token for token in value[match.end():].split(":") if token]
            version = None
            checksum = None
            if len(tokens) == 2:
                version, checksum = tokens
            elif len(tokens) == 1:
                if PIN.match(tokens[0]):
                    checksum = tokens[0]
                else:
                    version = tokens[0]
            entries.append((url.replace("{}", version or ""), version, checksum))
    return entries


def download(url):
    request = urllib.request.Request(url, headers={"User-Agent": "OpenLiteBans-ci"})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def java_version_of(data):
    """The highest class file major version in the jar, or None when it contains no classes."""
    highest = None
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for name in archive.namelist():
            if not name.endswith(".class"):
                continue
            header = archive.read(name)[:8]
            if len(header) < 8:
                continue
            major = int.from_bytes(header[6:8], "big")
            highest = major if highest is None else max(highest, major)
    return highest


def main(argv):
    if len(argv) > 1 and argv[0] == "--urls":
        # Discovery mode: print the pin (and the Java level) for the given artifact URLs. Used when
        # bumping a version: the output can be pasted into config.yml.
        for url in argv[1:]:
            try:
                data = download(url)
            except Exception as error:
                print("FAILED %s -> %s" % (url, error))
                continue
            major = java_version_of(data)
            print("%s java=%s sha256=%s" % (url, major, hashlib.sha256(data).hexdigest()))
            print("::notice title=Candidate pin::%s sha256=%s java=%s"
                  % (url.rsplit("/", 1)[-1], hashlib.sha256(data).hexdigest(), major))
        return 0

    entries = read_entries(CONFIG_PATH)
    if not entries:
        print("::error title=config.yml::no runtime library URLs found")
        return 1

    failures = []
    for url, version, checksum in entries:
        name = url.rsplit("/", 1)[-1]
        try:
            data = download(url)
        except urllib.error.HTTPError as error:
            failures.append("%s: HTTP %s for %s" % (name, error.code, url))
            print("::error title=Download failed::%s -> HTTP %s" % (name, error.code))
            continue
        except Exception as error:  # noqa: BLE001 - report everything that happens here
            failures.append("%s: %s" % (name, error))
            print("::error title=Download failed::%s -> %s" % (name, error))
            continue

        actual = hashlib.sha256(data).hexdigest()
        major = java_version_of(data)
        java = "java8" if major is not None and major <= JAVA_8 else "java%s" % (major - 44 if major else "?")

        if major is not None and major > JAVA_8:
            failures.append("%s: class file version %s is not Java 8" % (name, major))
            print("::error title=Java 8 compatibility::%s contains class files for Java %s, the plugin runs on Java 8"
                  % (name, major - 44))

        if checksum is None:
            print("::warning title=Unpinned library::%s has no SHA-256 pin (sha256=%s)" % (name, actual))
        elif checksum.lower() != actual:
            failures.append("%s: checksum mismatch" % name)
            print("::error title=Checksum mismatch::%s pinned=%s actual=%s" % (name, checksum.lower(), actual))
        else:
            print("::notice title=Pinned library ok::%s %s sha256=%s" % (name, java, actual))

    if failures:
        print("::error title=Pinned libraries::%d problem(s): %s" % (len(failures), "; ".join(failures)))
        return 1

    print("All %d pinned runtime libraries verified." % len(entries))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
