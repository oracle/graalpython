#!/usr/bin/env python3
#
# Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# The Universal Permissive License (UPL), Version 1.0
#
# Subject to the condition set forth below, permission is hereby granted to any
# person obtaining a copy of this software, associated documentation and/or
# data (collectively the "Software"), free of charge and under any and all
# copyright rights in the Software, and any and all patent rights owned or
# freely licensable by each licensor hereunder covering either (i) the
# unmodified Software as contributed to or provided by such licensor, or (ii)
# the Larger Works (as defined below), to deal in both
#
# (a) the Software, and
#
# (b) any piece of software and/or hardware listed in the lrgrwrks.txt file if
# one is included with the Software each a "Larger Work" to which the Software
# is contributed by such licensors),
#
# without restriction, including without limitation the rights to copy, create
# derivative works of, display, perform, and distribute the Software and make,
# use, sell, offer for sale, import, export, have made, and have sold the
# Software and the Larger Work(s), and to sublicense the foregoing rights on
# either these or other terms.
#
# This license is subject to the following condition:
#
# The above copyright notice and either this complete permission notice or at a
# minimum a reference to the UPL must be included in all copies or substantial
# portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

"""
Reads the current description of a GitHub release from stdin and prints it with the matching CHANGELOG.md section added.

The added text is delimited by markers, so running this again replaces it instead of adding it twice.
"""

import argparse
import re
import sys
from pathlib import Path

BEGIN_MARKER = "<!-- changelog:begin -->"
END_MARKER = "<!-- changelog:end -->"
CHANGELOG_URL = "https://github.com/oracle/graalpython/blob/master/CHANGELOG.md"


def parse_sections(changelog: str) -> dict[str, str]:
    # re.split with one group yields [preamble, version, content, version, content, ...]
    parts = re.split(r"^## Version (.+?)[ \t]*$", changelog, flags=re.MULTILINE)
    return {version: content.strip() for version, content in zip(parts[1::2], parts[2::2])}


def find_section(sections: dict[str, str], version: str) -> tuple[str, str] | None:
    """
    Tries the exact version first, then drops trailing components down to major.minor: the changes of 25.6.5 are listed
    under 25.6. A sibling is never used: 25.0.3 must not get the notes of 25.0.0.
    """
    components = version.split(".")
    for length in range(len(components), 1, -1):
        candidate = ".".join(components[:length])
        if sections.get(candidate):
            return candidate, sections[candidate]
    return None


def render_notes(changelog: str, tag: str) -> str:
    section = find_section(parse_sections(changelog), re.sub(r"^(graal|vm)-", "", tag))
    if section is None:
        return f"See the [changelog]({CHANGELOG_URL}) for the changes between GraalPy versions."
    version, content = section
    return f"## Changes in version {version}\n\n{content}\n\nSee the [full changelog]({CHANGELOG_URL})."


def update_body(body: str, notes: str) -> str:
    body = re.sub(re.escape(BEGIN_MARKER) + ".*?" + re.escape(END_MARKER), "", body, flags=re.DOTALL).rstrip()
    block = f"{BEGIN_MARKER}\n{notes}\n{END_MARKER}\n"
    return f"{body}\n\n{block}" if body else block


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag", help="release tag, e.g. graal-25.6.5")
    parser.add_argument("--changelog", type=Path, default=Path("CHANGELOG.md"))
    args = parser.parse_args()
    notes = render_notes(args.changelog.read_text(encoding="utf-8"), args.tag)
    sys.stdout.write(update_body(sys.stdin.read(), notes))


if __name__ == "__main__":
    main()
