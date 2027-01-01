#!/usr/bin/env python3
"""Verifies the runtime library pins in src/main/resources/config.yml.

The plugin downloads its JDBC driver, the GeoIP stack and SnakeYAML at first start and loads several
of them as code, so the SHA-256 pinned in the configuration is the only thing standing between a
tampered mirror and code execution on the server. This script downloads every pinned artifact from
the URL the plugin itself would use and checks it:

  * the SHA-256 matches the pinned value (a mismatch fails the build),
  * the artifact still exists (a 404 fails the build),
  * every class a Java 8 JVM would load is Java 8 bytecode (class file major version <= 52), because
    the plugin runs on Java 8 servers even though it is built with JDK 17.

Pinned jars that are hardcoded in the source instead of config.yml (SnakeYAML, which has to be
available before the configuration can be read) are checked the same way.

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


# DriverLibrary entries in the sources: "url", "version", "sha256". SnakeYAML is loaded before the
# configuration file can be read, so its pin lives in code rather than in config.yml.
HARDCODED_PIN = re.compile(
    r'"(https://repo1\.maven\.org/\S+?\.jar)"\s*,\s*"([^"]+)"\s*,\s*"([0-9a-fA-F]{64})"'
)
HARDCODED_SOURCES = ["src/main/java/litebans/core/LiteBansCore.java"]

# The same "<url>:<version>:<sha256>" form as config.yml, but as a Java string literal: the defaults
# Config uses when sql.drivers / geoip.download.api is missing from the configuration.
SOURCE_PIN = re.compile(r'(https://[^"\s]+?\.jar):([^:"]+):([0-9a-fA-F]{64})"')
SOURCE_PIN_NO_VERSION = re.compile(r'(https://[^"\s]+?\.jar):([0-9a-fA-F]{64})"')
SOURCE_ENTRY_SOURCES = ["src/main/java/litebans/config/Config.java"]


def read_hardcoded_entries(paths):
    """Yields (url, version, checksum) for pins that are compiled into the plugin."""
    entries = []
    for path in paths:
        try:
            with open(path, encoding="utf-8") as handle:
                source = handle.read()
        except OSError:
            continue
        for match in HARDCODED_PIN.finditer(source):
            entries.append((match.group(1), match.group(2), match.group(3)))
    return entries


def read_source_entries(paths):
    """Yields (url, version, checksum) for pins written as Java string literals."""
    entries = []
    for path in paths:
        try:
            with open(path, encoding="utf-8") as handle:
                source = handle.read()
        except OSError:
            continue
        for match in SOURCE_PIN.finditer(source):
            version = match.group(2)
            entries.append((match.group(1).replace("{}", version), version, match.group(3)))
        for match in SOURCE_PIN_NO_VERSION.finditer(source):
            entries.append((match.group(1), None, match.group(2)))
    return entries


def download(url):
    request = urllib.request.Request(url, headers={"User-Agent": "OpenLiteBans-ci"})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def loaded_classes(data):
    """Yields (entry name, class file major version) for the classes a Java 8 JVM would load.

    Multi-release jars (H2, pgjdbc, Jackson and SnakeYAML all ship as one) keep the Java 9+ copies of
    their classes under META-INF/versions/, and a Java 8 runtime never looks there, so those entries
    say nothing about compatibility. A module-info.class is a Java 9 module descriptor: it is inert
    on Java 8 and is routinely compiled for a newer release even in libraries that support Java 8.
    """
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for entry in archive.infolist():
            name = entry.filename
            if not name.endswith(".class"):
                continue
            if name.startswith("META-INF/"):
                continue
            if name.rsplit("/", 1)[-1] == "module-info.class":
                continue
            with archive.open(entry) as handle:
                header = handle.read(8)
            if len(header) < 8:
                continue
            yield name, int.from_bytes(header[6:8], "big")


def java_level(data):
    """Returns (highest loaded class file major version, up to three offending entry names)."""
    highest = None
    offenders = []
    for name, major in loaded_classes(data):
        highest = major if highest is None else max(highest, major)
        if major > JAVA_8 and len(offenders) < 3:
            offenders.append("%s (version %s)" % (name, major))
    return highest, offenders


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
            major, offenders = java_level(data)
            print("%s java=%s sha256=%s offenders=%s"
                  % (url, major, hashlib.sha256(data).hexdigest(), offenders))
            print("::notice title=Candidate pin::%s sha256=%s java=%s"
                  % (url.rsplit("/", 1)[-1], hashlib.sha256(data).hexdigest(), major))
        return 0

    entries = read_entries(CONFIG_PATH)
    failures = []
    checked = {entry[0]: entry[2] for entry in entries}

    # The built-in defaults are only used when the configuration omits the key, which makes it easy
    # for them to drift away from config.yml without anyone noticing. Verify them too, and complain
    # when both spellings of the same URL disagree about the checksum.
    for entry in read_hardcoded_entries(HARDCODED_SOURCES) + read_source_entries(SOURCE_ENTRY_SOURCES):
        known = checked.get(entry[0])
        if known is None:
            checked[entry[0]] = entry[2]
            entries.append(entry)
        elif entry[2] is not None and known is not None and entry[2].lower() != known.lower():
            failures.append("%s: config.yml and the built-in defaults disagree (%s vs %s)"
                            % (entry[0].rsplit("/", 1)[-1], known.lower(), entry[2].lower()))
            print("::error title=Pin drift::%s is pinned twice with different checksums" % entry[0])

    if not entries:
        print("::error title=config.yml::no runtime library URLs found")
        return 1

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
        major, offenders = java_level(data)
        java = "java8" if major is not None and major <= JAVA_8 else "java%s" % (major - 44 if major else "?")

        if major is not None and major > JAVA_8:
            failures.append("%s: %s" % (name, ", ".join(offenders)))
            print("::error title=Java 8 compatibility::%s needs Java %s (%s); the plugin runs on Java 8"
                  % (name, major - 44, ", ".join(offenders)))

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
